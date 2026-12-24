import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import crypto from 'node:crypto';
import postgres from 'postgres';
import { runMigrations } from '../src/migrate';
import { ensureDatabaseExists } from './helpers/test-db';
import type { OrderRow } from '../src/modules/billing/types';
import {
  AlipayPaymentGateway,
  parseAlipayFormBody,
  parseYuanToFen,
} from '../src/modules/billing/alipay-gateway';
import { WechatPaymentGateway } from '../src/modules/billing/wechat-gateway';
import { extractPublicKeyFromCertPem } from '../src/modules/billing/payment-config';
import { createApp } from '../src/app';
import type { Clock } from '../src/modules/billing/clock';
import type { BillingProduct } from '../src/modules/billing/products';
import type { PaymentGateway, QueryOrderResult } from '../src/modules/billing/gateway';

const T06_DATABASE_URL = 'postgresql://postgres@127.0.0.1:55432/fitness_test_t06';
const sql = postgres(T06_DATABASE_URL, { max: 5, onnotice: () => {} });

const PRO_MONTH: BillingProduct = {
  productCode: 'PRO_MONTH',
  tier: 'PRO',
  durationDays: 30,
  amountFen: 2500,
};

function makeOrder(overrides: Partial<OrderRow> = {}): OrderRow {
  return {
    id: 1,
    out_trade_no: 'FM20261224120000ABCD',
    user_id: 1,
    plan_tier: 'PRO',
    duration_days: 30,
    amount_fen: 2500,
    channel: 'ALIPAY',
    status: 'PAYING',
    transaction_id: null,
    paid_at: null,
    fulfilled_at: null,
    closed_at: null,
    created_at: new Date(),
    updated_at: new Date(),
    ...overrides,
  };
}

// ---------- 独立官方算法参考实现（不调用网关内部签名函数） ----------

/** 支付宝 RSA2 签名串：排除 sign / sign_type，按 key ASCII 升序拼 k=v */
function referenceAlipaySignContent(params: Record<string, string>, isCallback = false): string {
  return Object.keys(params)
    .filter((k) => (isCallback ? k !== 'sign' && k !== 'sign_type' : k !== 'sign'))
    .sort()
    .map((k) => `${k}=${params[k]}`)
    .join('&');
}

function referenceRsaSignBase64(content: string, privateKey: string): string {
  return crypto.sign('RSA-SHA256', Buffer.from(content, 'utf8'), privateKey).toString('base64');
}

function referenceRsaVerify(content: string, signatureBase64: string, publicKey: string): boolean {
  return crypto.verify(
    'RSA-SHA256',
    Buffer.from(content, 'utf8'),
    publicKey,
    Buffer.from(signatureBase64, 'base64'),
  );
}

/** 解析支付宝 URL 编码 orderString 回参数对（解码值） */
function parseUrlEncodedParams(encoded: string): Record<string, string> {
  const out: Record<string, string> = {};
  for (const pair of encoded.split('&')) {
    const idx = pair.indexOf('=');
    if (idx < 0) continue;
    const k = decodeURIComponent(pair.slice(0, idx).replace(/\+/g, ' '));
    const v = decodeURIComponent(pair.slice(idx + 1).replace(/\+/g, ' '));
    out[k] = v;
  }
  return out;
}

const merchantKeys = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
const merchantPrivatePem = merchantKeys.privateKey.export({ type: 'pkcs8', format: 'pem' }).toString();
const merchantPublicPem = merchantKeys.publicKey.export({ type: 'spki', format: 'pem' }).toString();

describe('支付宝金额解析公开工具接缝', () => {
  it('parseYuanToFen 字符串精确元转分，拒绝三位小数/非数字/负数', () => {
    expect(parseYuanToFen('25.00')).toBe(2500);
    expect(parseYuanToFen('25')).toBe(2500);
    expect(parseYuanToFen('0.01')).toBe(1);
    expect(parseYuanToFen('158.5')).toBe(15850);
    expect(parseYuanToFen('25.005')).toBeNull();
    expect(parseYuanToFen('-1.00')).toBeNull();
    expect(parseYuanToFen('abc')).toBeNull();
    expect(parseYuanToFen('')).toBeNull();
  });
});

describe('AlipayPaymentGateway 下单/查单/关单公开接缝（mock fetchImpl）', () => {
  it('createOrder 返回 URL 编码 orderString，私钥 RSA2 签名与 biz_content 符合官方规范', async () => {
    const gateway = new AlipayPaymentGateway({
      appId: '2021000000000001',
      privateKey: merchantPrivatePem,
      alipayPublicKey: merchantPublicPem,
      sellerId: '2088000000000001',
      notifyUrl: 'https://pay.example.com/api/v1/callbacks/alipay',
      clock: { nowEpochMs: () => Date.UTC(2026, 11, 24, 4, 0, 0) },
    });
    const { payParams } = await gateway.createOrder(makeOrder(), PRO_MONTH);
    expect(typeof payParams.orderString).toBe('string');
    const orderString = payParams.orderString as string;
    // 客户端 SDK 需要 URL 编码后的参数（orderString 原始串不应含未编码的 JSON 花括号）
    expect(orderString).not.toContain('{');
    const params = parseUrlEncodedParams(orderString);
    expect(params.method).toBe('alipay.trade.app.pay');
    expect(params.app_id).toBe('2021000000000001');
    expect(params.sign_type).toBe('RSA2');
    expect(params.charset).toBe('utf-8');
    expect(params.format).toBe('JSON');
    expect(params.version).toBe('1.0');
    expect(params.notify_url).toBe('https://pay.example.com/api/v1/callbacks/alipay');
    expect(params.timestamp).toMatch(/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/);

    const biz = JSON.parse(params.biz_content!) as Record<string, unknown>;
    expect(biz.out_trade_no).toBe('FM20261224120000ABCD');
    expect(biz.total_amount).toBe('25.00');
    expect(biz.product_code).toBe('QUICK_MSECURITY_PAY');
    expect(biz.timeout_express).toBe('2h');

    expect(referenceRsaVerify(referenceAlipaySignContent(params), params.sign!, merchantPublicPem)).toBe(true);
  });

  it('queryOrder 请求带 RSA2 签名，正确映射 TRADE_SUCCESS / WAIT_BUYER_PAY / TRADE_CLOSED', async () => {
    const seen: { url: string; method?: string; body?: string }[] = [];
    let nextTradeStatus = 'TRADE_SUCCESS';
    const mockFetch: typeof fetch = async (input, init) => {
      const url = String(input);
      seen.push({ url, method: init?.method, body: init?.body as string });
      const respPayload = {
        code: '10000',
        msg: 'Success',
        out_trade_no: 'FM20261224120000ABCD',
        trade_no: '2026122422001100001',
        trade_status: nextTradeStatus,
        total_amount: '25.00',
      };
      const nodeText = JSON.stringify(respPayload);
      const sign = referenceRsaSignBase64(nodeText, merchantPrivatePem);
      return new Response(
        `{"alipay_trade_query_response":${nodeText},"sign":${JSON.stringify(sign)}}`,
        { status: 200, headers: { 'content-type': 'application/json' } },
      );
    };
    const gateway = new AlipayPaymentGateway({
      appId: '2021000000000001',
      privateKey: merchantPrivatePem,
      alipayPublicKey: merchantPublicPem,
      notifyUrl: 'https://pay.example.com/api/v1/callbacks/alipay',
      fetchImpl: mockFetch,
    });

    const r1 = await gateway.queryOrder('FM20261224120000ABCD');
    expect(r1).toEqual({ status: 'SUCCESS', transactionId: '2026122422001100001', paidAmountFen: 2500 });
    expect(seen[0]!.method).toBe('POST');
    expect(seen[0]!.url).toContain('openapi.alipay.com/gateway.do');
    const reqParams = parseUrlEncodedParams(seen[0]!.body!);
    expect(reqParams.method).toBe('alipay.trade.query');
    expect(referenceRsaVerify(referenceAlipaySignContent(reqParams), reqParams.sign!, merchantPublicPem)).toBe(true);

    nextTradeStatus = 'WAIT_BUYER_PAY';
    expect(await gateway.queryOrder('FM20261224120000ABCD')).toEqual({ status: 'NOTPAY' });
    nextTradeStatus = 'TRADE_CLOSED';
    expect(await gateway.queryOrder('FM20261224120000ABCD')).toEqual({ status: 'CLOSED' });
  });
});

// ==================== 集成接缝：回调验签、补偿、我的订单 ====================

const T0 = Date.parse('2026-12-24T12:00:00.000Z');
const HOUR_MS = 60 * 60 * 1000;

class FakeClock implements Clock {
  constructor(private ms: number) {}
  nowEpochMs(): number {
    return this.ms;
  }
  set(ms: number) {
    this.ms = ms;
  }
  advance(ms: number) {
    this.ms += ms;
  }
}

const clock = new FakeClock(T0);
let codeSeq = 0;

const platformKeys = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
const platformPrivatePem = platformKeys.privateKey.export({ type: 'pkcs8', format: 'pem' }).toString();
const platformPublicPem = platformKeys.publicKey.export({ type: 'spki', format: 'pem' }).toString();
const otherPlatformKeys = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
const otherPlatformPrivatePem = otherPlatformKeys.privateKey.export({ type: 'pkcs8', format: 'pem' }).toString();
const API_V3_KEY = '0123456789abcdef0123456789abcdef'; // 32 字节
const WX_MCH_ID = '1900000109';
const WX_APP_ID = 'wxd930ea5d5a258f4f';

const ALI_APP_ID = '2021000000000001';
const ALI_SELLER_ID = '2088000000000001';

function buildWechatNotify(
  plaintext: Record<string, unknown>,
  opts: { signKey?: string; timestampSec?: string } = {},
) {
  const resourceNonce = crypto.randomBytes(12).toString('hex');
  const associatedData = 'transaction';
  const cipher = crypto.createCipheriv('aes-256-gcm', Buffer.from(API_V3_KEY, 'utf8'), Buffer.from(resourceNonce, 'utf8'));
  cipher.setAAD(Buffer.from(associatedData, 'utf8'));
  const encrypted = Buffer.concat([cipher.update(JSON.stringify(plaintext), 'utf8'), cipher.final()]);
  const ciphertext = Buffer.concat([encrypted, cipher.getAuthTag()]).toString('base64');
  const body = JSON.stringify({
    id: crypto.randomUUID(),
    create_time: new Date(clock.nowEpochMs()).toISOString(),
    event_type: 'TRANSACTION.SUCCESS',
    resource_type: 'encrypt-resource',
    summary: '支付成功',
    resource: {
      original_type: 'transaction',
      algorithm: 'AEAD_AES_256_GCM',
      ciphertext,
      associated_data: associatedData,
      nonce: resourceNonce,
    },
  });
  const timestamp = opts.timestampSec ?? String(Math.floor(clock.nowEpochMs() / 1000));
  const nonce = 'cbnonce' + crypto.randomBytes(4).toString('hex');
  const signature = crypto
    .sign('RSA-SHA256', Buffer.from(`${timestamp}\n${nonce}\n${body}\n`, 'utf8'), opts.signKey ?? platformPrivatePem)
    .toString('base64');
  return {
    body,
    headers: {
      'content-type': 'application/json',
      'Wechatpay-Timestamp': timestamp,
      'Wechatpay-Nonce': nonce,
      'Wechatpay-Signature': signature,
      'Wechatpay-Serial': 'PLATFORM_CERT_SERIAL',
    } as Record<string, string>,
  };
}

function wechatSignedResponse(payload: Record<string, unknown>, status = 200): Response {
  const text = JSON.stringify(payload);
  const timestamp = String(Math.floor(clock.nowEpochMs() / 1000));
  const nonce = 'resnonce_' + crypto.randomBytes(4).toString('hex');
  const signature = referenceRsaSignBase64(`${timestamp}\n${nonce}\n${text}\n`, platformPrivatePem);
  return new Response(text, {
    status,
    headers: { 'Wechatpay-Timestamp': timestamp, 'Wechatpay-Nonce': nonce, 'Wechatpay-Signature': signature },
  });
}

function buildAlipayCallbackBody(params: Record<string, string>, privateKey = merchantPrivatePem): string {
  const sign = referenceRsaSignBase64(referenceAlipaySignContent(params, true), privateKey);
  const all = { ...params, sign_type: 'RSA2', sign };
  return Object.entries(all)
    .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`)
    .join('&');
}

function wxPlaintext(outTradeNo: string, amountFen: number, extra: Record<string, unknown> = {}) {
  return {
    appid: WX_APP_ID,
    mchid: WX_MCH_ID,
    out_trade_no: outTradeNo,
    transaction_id: '4200002000202612240000000001',
    trade_state: 'SUCCESS',
    trade_type: 'APP',
    success_time: new Date(clock.nowEpochMs()).toISOString(),
    amount: { total: amountFen, payer_total: amountFen, currency: 'CNY' },
    ...extra,
  };
}

describe('T06 真实支付回调、补偿与订单列表公开接缝', () => {
  let alerts: { channel: string; reason: string }[] = [];

  function makeWechatGateway(overrides: Partial<ConstructorParameters<typeof WechatPaymentGateway>[0]> = {}) {
    return new WechatPaymentGateway({
      appId: WX_APP_ID,
      mchid: WX_MCH_ID,
      serialNo: 'MERCHANT_SERIAL_HEX',
      privateKey: merchantPrivatePem,
      platformPublicKey: platformPublicPem,
      apiV3Key: API_V3_KEY,
      notifyUrl: 'https://pay.example.com/api/v1/callbacks/wechat-pay',
      clock,
      fetchImpl: async () => wechatSignedResponse({ prepay_id: 'wx201410272009395522657a690389285100' }),
      alertHook: (e) => {
        alerts.push({ channel: e.channel, reason: e.reason });
      },
      ...overrides,
    });
  }

  function makeAlipayGateway(overrides: Partial<ConstructorParameters<typeof AlipayPaymentGateway>[0]> = {}) {
    return new AlipayPaymentGateway({
      appId: ALI_APP_ID,
      privateKey: merchantPrivatePem,
      alipayPublicKey: merchantPublicPem,
      sellerId: ALI_SELLER_ID,
      notifyUrl: 'https://pay.example.com/api/v1/callbacks/alipay',
      clock,
      fetchImpl: async () => new Response(JSON.stringify({ alipay_trade_query_response: { code: '10000', trade_status: 'WAIT_BUYER_PAY' } }), { status: 200 }),
      alertHook: (e) => {
        alerts.push({ channel: e.channel, reason: e.reason });
      },
      ...overrides,
    });
  }

  function makeApp(overrides: Parameters<typeof createApp>[0] = {}) {
    return createApp({
      databaseUrl: T06_DATABASE_URL,
      clock,
      devAuthMock: true,
      jwtSecret: 't06-test-secret',
      enableSandboxPay: true,
      paymentGateways: {
        WECHAT: makeWechatGateway(),
        ALIPAY: makeAlipayGateway(),
      },
      ...overrides,
    });
  }

  type App = ReturnType<typeof createApp>;

  async function login(app: App): Promise<{ token: string; userId: number }> {
    codeSeq += 1;
    const res = await app.fetch(
      new Request('http://localhost/api/v1/auth/wechat', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ code: `t06_user_${codeSeq}` }),
      }),
    );
    expect(res.status).toBe(200);
    const body = (await res.json()) as { accessToken: string; user: { id: number } };
    return { token: body.accessToken, userId: body.user.id };
  }

  async function createOrder(app: App, token: string, channel: 'WECHAT' | 'ALIPAY' = 'WECHAT', productCode = 'PRO_MONTH') {
    const res = await app.fetch(
      new Request('http://localhost/api/v1/orders', {
        method: 'POST',
        headers: { 'content-type': 'application/json', authorization: `Bearer ${token}` },
        body: JSON.stringify({ productCode, channel }),
      }),
    );
    expect(res.status).toBe(201);
    return (await res.json()) as {
      outTradeNo: string;
      amountFen: number;
      status: string;
      payParams: Record<string, unknown>;
      sandboxEnabled: boolean;
    };
  }

  async function getOrder(app: App, token: string, outTradeNo: string) {
    const res = await app.fetch(
      new Request(`http://localhost/api/v1/orders/${outTradeNo}`, {
        headers: { authorization: `Bearer ${token}` },
      }),
    );
    return (await res.json()) as { status: string };
  }

  async function getEntitlement(app: App, token: string) {
    const res = await app.fetch(
      new Request('http://localhost/api/v1/me/entitlement', {
        headers: { authorization: `Bearer ${token}` },
      }),
    );
    return (await res.json()) as { tier: string; validUntil: string | null };
  }

  beforeAll(async () => {
    await ensureDatabaseExists(T06_DATABASE_URL);
    await runMigrations({ databaseUrl: T06_DATABASE_URL });
  });

  beforeEach(async () => {
    alerts = [];
    clock.set(T0);
    await sql`TRUNCATE orders, sandbox_provider_payments, workout_records, sms_codes, user_entitlements, users RESTART IDENTITY CASCADE`;
  });

  afterAll(async () => {
    await sql.end({ timeout: 5 });
  });

  it('微信网关 createOrder 带商户 V3 签名头并返回二次签名 payParams，查单/关单符合 V3 规范', async () => {
    const captured: { url: string; method: string; headers: Record<string, string>; body: string }[] = [];
    const mockFetch: typeof fetch = async (input, init) => {
      const h: Record<string, string> = {};
      new Headers(init?.headers).forEach((v, k) => { h[k.toLowerCase()] = v; });
      captured.push({ url: String(input), method: init?.method ?? 'GET', headers: h, body: String(init?.body ?? '') });
      const isQuery = init?.method === 'GET';
      const isClose = init?.method === 'POST' && String(input).endsWith('/close');
      if (isClose) return new Response(null, { status: 204 });
      if (isQuery) {
        return wechatSignedResponse({ trade_state: 'SUCCESS', transaction_id: 'wx_tx_999', amount: { total: 2500 } });
      }
      return wechatSignedResponse({ prepay_id: 'prepay_abc123' });
    };
    const gw = makeWechatGateway({ fetchImpl: mockFetch });
    const { payParams } = await gw.createOrder(makeOrder({ channel: 'WECHAT' }), PRO_MONTH);

    expect(payParams).toMatchObject({
      appId: WX_APP_ID,
      partnerId: WX_MCH_ID,
      prepayId: 'prepay_abc123',
      packageValue: 'Sign=WXPay',
    });
    const first = captured[0]!;
    expect(first.url).toBe('https://api.mch.weixin.qq.com/v3/pay/transactions/app');
    const parsedBody = JSON.parse(first.body) as Record<string, unknown>;
    expect(parsedBody.appid).toBe(WX_APP_ID);
    expect(parsedBody.mchid).toBe(WX_MCH_ID);
    expect(parsedBody.out_trade_no).toBe('FM20261224120000ABCD');
    expect((parsedBody.amount as Record<string, unknown>).total).toBe(2500);

    // 独立验证商户 V3 Authorization 头签名：METHOD\nURL_PATH\nTIMESTAMP\nNONCE\nBODY\n
    const auth = first.headers.authorization ?? '';
    expect(auth.startsWith('WECHATPAY2-SHA256-RSA2048 ')).toBe(true);
    const fields = Object.fromEntries(
      Array.from(auth.slice('WECHATPAY2-SHA256-RSA2048 '.length).matchAll(/(\w+)="([^"]*)"/g)).map((m) => [m[1]!, m[2]!]),
    );
    expect(fields.mchid).toBe(WX_MCH_ID);
    expect(fields.serial_no).toBe('MERCHANT_SERIAL_HEX');
    const verifyUrl = new URL(first.url);
    const expectedMerchantContent = `POST\n${verifyUrl.pathname}\n${fields.timestamp}\n${fields.nonce_str}\n${first.body}\n`;
    expect(referenceRsaVerify(expectedMerchantContent, fields.signature!, merchantPublicPem)).toBe(true);

    // 独立验证客户端二次签名 appId\ntimeStamp\nnonceStr\nprepayId\n
    const clientMsg = `${payParams.appId}\n${payParams.timeStamp}\n${payParams.nonceStr}\n${payParams.prepayId}\n`;
    expect(referenceRsaVerify(clientMsg, payParams.sign as string, merchantPublicPem)).toBe(true);

    const q = await gw.queryOrder('FM20261224120000ABCD');
    expect(q).toEqual({ status: 'SUCCESS', transactionId: 'wx_tx_999', paidAmountFen: 2500 });
    expect(captured[1]!.method).toBe('GET');
    expect(captured[1]!.url).toContain('/v3/pay/transactions/out-trade-no/FM20261224120000ABCD?mchid=' + WX_MCH_ID);

    await gw.closeOrder('FM20261224120000ABCD');
    expect(captured[2]!.method).toBe('POST');
    expect(captured[2]!.url).toContain('/close');
    expect(JSON.parse(captured[2]!.body)).toEqual({ mchid: WX_MCH_ID });
  });

  it('微信查单状态映射：NOTPAY/USERPAYING→NOTPAY，CLOSED/PAYERROR→CLOSED', async () => {
    for (const [tradeState, expected] of [
      ['NOTPAY', 'NOTPAY'],
      ['USERPAYING', 'NOTPAY'],
      ['CLOSED', 'CLOSED'],
      ['PAYERROR', 'CLOSED'],
    ] as const) {
      const gw = makeWechatGateway({
        fetchImpl: async () => wechatSignedResponse({ trade_state: tradeState }),
      });
      expect(await gw.queryOrder('FM123')).toEqual({ status: expected });
    }
  });

  it('微信回调：正确平台签名 + AES-GCM 解密 + 金额核对通过发货，重复回调幂等，5s 内返回 SUCCESS', async () => {
    const app = makeApp();
    const { token } = await login(app);
    const order = await createOrder(app, token, 'WECHAT');
    expect(order.sandboxEnabled).toBe(false);
    expect(order.payParams.prepayId).toBeTruthy();

    const notify = buildWechatNotify(wxPlaintext(order.outTradeNo, 2500));
    const t0 = Date.now();
    const cb = await app.fetch(new Request('http://localhost/api/v1/callbacks/wechat-pay', {
      method: 'POST', headers: notify.headers, body: notify.body,
    }));
    expect(Date.now() - t0).toBeLessThan(5000);
    expect(cb.status).toBe(200);
    expect(await cb.json()).toEqual({ code: 'SUCCESS' });
    expect((await getOrder(app, token, order.outTradeNo)).status).toBe('FULFILLED');
    const ent1 = await getEntitlement(app, token);
    expect(ent1.tier).toBe('PRO');

    // 重放同一回调：不叠加时长
    clock.advance(60_000);
    const cb2 = await app.fetch(new Request('http://localhost/api/v1/callbacks/wechat-pay', {
      method: 'POST', headers: notify.headers, body: notify.body,
    }));
    expect(cb2.status).toBe(200);
    expect((await getEntitlement(app, token)).validUntil).toBe(ent1.validUntil);
    expect(alerts.length).toBe(0);
  });

  it('微信回调拒绝：篡改金额少 1 分、out_trade_no 不存在、错误私钥签名、超 5 分钟时间戳均不发货并触发告警', async () => {
    const app = makeApp();
    const { token } = await login(app);
    const order = await createOrder(app, token, 'WECHAT');

    const send = async (n: ReturnType<typeof buildWechatNotify>) =>
      app.fetch(new Request('http://localhost/api/v1/callbacks/wechat-pay', {
        method: 'POST', headers: n.headers, body: n.body,
      }));

    // 1. 平台私钥签名有效，但密文金额少 1 分（2499 vs 2500）
    const badAmount = buildWechatNotify(wxPlaintext(order.outTradeNo, 2499));
    const r1 = await send(badAmount);
    expect(r1.status).not.toBe(200);
    expect((await r1.json() as { code: string }).code).toBe('FAIL');

    // 2. 改 out_trade_no（不存在的商户单号）
    const badTradeNo = buildWechatNotify(wxPlaintext('FM_NOT_EXIST_001', 2500));
    const r2 = await send(badTradeNo);
    expect(r2.status).not.toBe(200);
    expect((await r2.json() as { code: string }).code).toBe('FAIL');

    // 3. 用非平台私钥签名（攻击者伪造报文）
    const wrongSigner = buildWechatNotify(wxPlaintext(order.outTradeNo, 2500), { signKey: otherPlatformPrivatePem });
    const r3 = await send(wrongSigner);
    expect(r3.status).toBe(401);

    // 4. 篡改密文一个字节（密文本身被改动后原签名失效）
    const parsed = JSON.parse(badAmount.body) as { resource: { ciphertext: string } };
    const rawCipher = Buffer.from(parsed.resource.ciphertext, 'base64');
    rawCipher[0] = rawCipher[0]! ^ 0x01;
    parsed.resource.ciphertext = rawCipher.toString('base64');
    const tamperedBody = JSON.stringify(parsed);
    const ts = String(Math.floor(clock.nowEpochMs() / 1000));
    const nonce = 'tampernonce';
    const tamperedSign = referenceRsaSignBase64(`${ts}\n${nonce}\n${tamperedBody}\n`, platformPrivatePem);
    const r4 = await send({ body: tamperedBody, headers: { ...badAmount.headers, 'Wechatpay-Timestamp': ts, 'Wechatpay-Nonce': nonce, 'Wechatpay-Signature': tamperedSign } });
    expect(r4.status).not.toBe(200);

    // 5. 过期时间戳（10 分钟前）
    const oldTs = String(Math.floor(clock.nowEpochMs() / 1000) - 600);
    const expired = buildWechatNotify(wxPlaintext(order.outTradeNo, 2500), { timestampSec: oldTs });
    const r5 = await send(expired);
    expect(r5.status).toBe(401);

    expect((await getOrder(app, token, order.outTradeNo)).status).toBe('PAYING');
    expect((await getEntitlement(app, token)).tier).toBe('FREE');
    expect(alerts.length).toBeGreaterThanOrEqual(4);

    // 6. 传 platformCertPem 提取公钥的工具可用性
    expect(typeof extractPublicKeyFromCertPem).toBe('function');
  });

  it('支付宝回调：RSA2 验签通过 + TRADE_SUCCESS 返回纯文本 success 并发货；TRADE_FINISHED 同样发货', async () => {
    const app = makeApp();
    const { token } = await login(app);
    const order = await createOrder(app, token, 'ALIPAY');
    expect(typeof order.payParams.orderString).toBe('string');

    const body = buildAlipayCallbackBody({
      app_id: ALI_APP_ID,
      seller_id: ALI_SELLER_ID,
      out_trade_no: order.outTradeNo,
      trade_no: '2026122422001111110001',
      trade_status: 'TRADE_SUCCESS',
      total_amount: '25.00',
      notify_id: 'notify-001',
      memo: 'hello world+pay&ok', // 含空格、+、& 等特殊字符验证原始报文解析
    });
    const res = await app.fetch(new Request('http://localhost/api/v1/callbacks/alipay', {
      method: 'POST',
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body,
    }));
    expect(res.status).toBe(200);
    expect(res.headers.get('content-type')).toContain('text/plain');
    expect(await res.text()).toBe('success');
    expect((await getOrder(app, token, order.outTradeNo)).status).toBe('FULFILLED');
    expect((await getEntitlement(app, token)).tier).toBe('PRO');

    // TRADE_FINISHED
    const u2 = await login(app);
    const o2 = await createOrder(app, u2.token, 'ALIPAY', 'MAX_MONTH');
    const body2 = buildAlipayCallbackBody({
      app_id: ALI_APP_ID,
      seller_id: ALI_SELLER_ID,
      out_trade_no: o2.outTradeNo,
      trade_no: '2026122422001111110002',
      trade_status: 'TRADE_FINISHED',
      total_amount: '49.00',
    });
    const res2 = await app.fetch(new Request('http://localhost/api/v1/callbacks/alipay', {
      method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded' }, body: body2,
    }));
    expect(await res2.text()).toBe('success');
    expect((await getOrder(app, u2.token, o2.outTradeNo)).status).toBe('FULFILLED');
  });

  it('支付宝回调拒绝：WAIT_BUYER_PAY、金额篡改（重签名或验签篡改）、25.005 三位小数、错误 seller_id/app_id 均返回 failure 不发货', async () => {
    const app = makeApp();
    const { token } = await login(app);
    const order = await createOrder(app, token, 'ALIPAY');

    const send = async (body: string) =>
      app.fetch(new Request('http://localhost/api/v1/callbacks/alipay', {
        method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded' }, body,
      }));

    const base = {
      app_id: ALI_APP_ID,
      seller_id: ALI_SELLER_ID,
      out_trade_no: order.outTradeNo,
      trade_no: '2026122422001222220001',
    };

    // WAIT_BUYER_PAY（合法签名）
    const wait = await send(buildAlipayCallbackBody({ ...base, trade_status: 'WAIT_BUYER_PAY', total_amount: '25.00' }));
    expect(await wait.text()).toBe('failure');

    // 金额少 0.01 元（合法重签名但金额不等于订单 25.00）
    const less = await send(buildAlipayCallbackBody({ ...base, trade_status: 'TRADE_SUCCESS', total_amount: '24.99' }));
    expect(await less.text()).toBe('failure');

    // 篡改金额不重新签名（破坏 RSA2 签名）
    const validBody = buildAlipayCallbackBody({ ...base, trade_status: 'TRADE_SUCCESS', total_amount: '25.00' });
    const tampered = validBody.replace('total_amount=25.00', 'total_amount=24.99').replace('total_amount=25.00', 'total_amount=24.99');
    // orderString/form 值是 encodeURIComponent 编码的，数字不变；直接替换字符串模拟报文篡改
    const tampered2 = tampered.includes('24.99') ? tampered : validBody.replace('25.00', '24.99');
    const badSignRes = await send(tampered2);
    expect(await badSignRes.text()).toBe('failure');

    // 三位小数 25.005（即使签名合法也拒绝）
    const frac = await send(buildAlipayCallbackBody({ ...base, trade_status: 'TRADE_SUCCESS', total_amount: '25.005' }));
    expect(await frac.text()).toBe('failure');

    // 错误 seller_id
    const seller = await send(buildAlipayCallbackBody({ ...base, seller_id: '2088999999999999', trade_status: 'TRADE_SUCCESS', total_amount: '25.00' }));
    expect(await seller.text()).toBe('failure');

    // 错误 app_id
    const appId = await send(buildAlipayCallbackBody({ ...base, app_id: '2021999999999999', trade_status: 'TRADE_SUCCESS', total_amount: '25.00' }));
    expect(await appId.text()).toBe('failure');

    expect((await getOrder(app, token, order.outTradeNo)).status).toBe('PAYING');
    expect((await getEntitlement(app, token)).tier).toBe('FREE');

    // parseAlipayFormBody 工具本身解析 + 与编码
    expect(parseAlipayFormBody('a=hello+world&b=x%26y%3Dz&sign=s%2B1') ).toEqual({ a: 'hello world', b: 'x&y=z', sign: 's+1' });
  });

  it('补偿接缝：provider 查单 SUCCESS 本地 PAYING → /sync 变 FULFILLED 且只发一次；终态不再查单', async () => {
    let queryCalls = 0;
    const fakeGateway: PaymentGateway = {
      async createOrder(order) {
        return { payParams: { orderString: `fake_order_string=${order.out_trade_no}`, fake: '1' } };
      },
      async queryOrder(): Promise<QueryOrderResult> {
        queryCalls += 1;
        return { status: 'SUCCESS', transactionId: 'provider_tx_comp_1', paidAmountFen: 2500 };
      },
      async closeOrder() {
        throw new Error('不应关单已支付订单');
      },
    };
    const app = makeApp({ paymentGateways: { ALIPAY: fakeGateway } });
    const { token } = await login(app);
    const order = await createOrder(app, token, 'ALIPAY');
    expect((await getOrder(app, token, order.outTradeNo)).status).toBe('PAYING');

    const syncRes = await app.fetch(new Request(`http://localhost/api/v1/orders/${order.outTradeNo}/sync`, {
      method: 'POST', headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' }, body: '{}',
    }));
    expect(syncRes.status).toBe(200);
    const synced = (await syncRes.json()) as { status: string; entitlement: { tier: string; validUntil: string } };
    expect(synced.status).toBe('FULFILLED');
    expect(synced.entitlement.tier).toBe('PRO');
    expect(new Date(synced.entitlement.validUntil).getTime() - T0).toBe(30 * 24 * 60 * 60 * 1000);

    clock.advance(24 * 60 * 60 * 1000);
    const again = (await (await app.fetch(new Request(`http://localhost/api/v1/orders/${order.outTradeNo}/sync`, {
      method: 'POST', headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' }, body: '{}',
    }))).json()) as { status: string; entitlement: { validUntil: string } };
    expect(again.entitlement.validUntil).toBe(synced.entitlement.validUntil);
    expect(queryCalls).toBe(1);
  });

  it('超时关单接缝：NOTPAY 超 2h 在对账与 /sync 中先 queryOrder 再 closeOrder 并置 CLOSED；不足 2h 不关单', async () => {
    const events: string[] = [];
    const makeGw = (): PaymentGateway => ({
      async createOrder() { return { payParams: { prepayId: 'p' } }; },
      async queryOrder(outTradeNo) {
        events.push(`query:${outTradeNo}`);
        return { status: 'NOTPAY' };
      },
      async closeOrder(outTradeNo) {
        events.push(`close:${outTradeNo}`);
      },
    });
    const app = makeApp({ paymentGateways: { WECHAT: makeGw() } });
    const { token } = await login(app);

    // 不足 2h 的单不关闭
    const fresh = await createOrder(app, token, 'WECHAT');
    const r0 = await app.fetch(new Request(`http://localhost/api/v1/orders/${fresh.outTradeNo}/sync`, {
      method: 'POST', headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' }, body: '{}',
    }));
    expect((await r0.json() as { status: string }).status).toBe('PAYING');
    expect(events).toEqual([`query:${fresh.outTradeNo}`]);

    // 推进 3h：sync 触发先查后关
    clock.advance(3 * HOUR_MS);
    events.length = 0;
    const r1 = await app.fetch(new Request(`http://localhost/api/v1/orders/${fresh.outTradeNo}/sync`, {
      method: 'POST', headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' }, body: '{}',
    }));
    expect((await r1.json() as { status: string }).status).toBe('CLOSED');
    expect(events).toEqual([`query:${fresh.outTradeNo}`, `close:${fresh.outTradeNo}`]);

    // 再下一笔新单推进 3h，通过 reconcileStuckPayingOrders 每日对账关单
    const fresh2 = await createOrder(app, token, 'WECHAT');
    clock.advance(3 * HOUR_MS);
    events.length = 0;
    // 直接通过公开服务接口验证（app 内 OrderService 通过 reconcile 暴露 timer 已测，这里测独立 OrderService 同样逻辑）
    const { OrderService } = await import('../src/modules/billing/service');
    const svc = new OrderService({
      sql, clock, paymentGateways: { WECHAT: makeGw() }, sandboxEnabled: false,
    });
    const processed = await svc.reconcileStuckPayingOrders();
    expect(processed).toBe(1);
    expect(events).toEqual([`query:${fresh2.outTradeNo}`, `close:${fresh2.outTradeNo}`]);
    expect((await getOrder(app, token, fresh2.outTradeNo)).status).toBe('CLOSED');
  });

  it('GET /api/v1/me/orders 需 JWT，按创建时间倒序返回本人 OrderDto 列表；未配置真实回调密钥时回调路由安全拒绝', async () => {
    const app = makeApp();
    expect((await app.fetch(new Request('http://localhost/api/v1/me/orders'))).status).toBe(401);

    const u1 = await login(app);
    const u2 = await login(app);
    const o1 = await createOrder(app, u1.token, 'WECHAT');
    clock.advance(1000);
    const o2 = await createOrder(app, u2.token, 'ALIPAY');
    expect(o1.outTradeNo).not.toBe(o2.outTradeNo);

    const res = await app.fetch(new Request('http://localhost/api/v1/me/orders', {
      headers: { authorization: `Bearer ${u1.token}` },
    }));
    expect(res.status).toBe(200);
    const body = (await res.json()) as { orders: Record<string, unknown>[] };
    expect(body.orders.length).toBe(1);
    expect(body.orders[0]).toMatchObject({
      outTradeNo: o1.outTradeNo,
      productCode: 'PRO_MONTH',
      status: 'PAYING',
      channel: 'WECHAT',
      amountFen: 2500,
    });
    expect(typeof body.orders[0]!.createdAt).toBe('string');

    // 未注入真实网关/验签器时：两条公开回调路由不挂载（404），绝不裸奔
    const bareApp = createApp({ databaseUrl: T06_DATABASE_URL, clock, enableSandboxPay: false });
    expect((await bareApp.fetch(new Request('http://localhost/api/v1/callbacks/wechat-pay', { method: 'POST', body: '{}' }))).status).toBe(404);
    expect((await bareApp.fetch(new Request('http://localhost/api/v1/callbacks/alipay', { method: 'POST', body: '' }))).status).toBe(404);
  });

  it('env 自动装配接缝：paymentEnv 提供完整微信/支付宝密钥（支持 _PATH 私钥文件）即挂载真实回调并走真实网关，无需注入对象', async () => {
    const { mkdtempSync, writeFileSync, rmSync } = await import('node:fs');
    const { tmpdir } = await import('node:os');
    const { join } = await import('node:path');
    const dir = mkdtempSync(join(tmpdir(), 't06-keys-'));
    try {
      const keyPath = join(dir, 'apiclient_key.pem');
      writeFileSync(keyPath, merchantPrivatePem, 'utf8');
      const paymentEnv: NodeJS.ProcessEnv = {
        WECHAT_APP_ID: WX_APP_ID,
        WECHAT_MCH_ID: WX_MCH_ID,
        WECHAT_MCH_SERIAL_NO: 'SERIAL_1',
        WECHAT_PRIVATE_KEY_PATH: keyPath,
        WECHAT_APIV3_KEY: API_V3_KEY,
        WECHAT_PLATFORM_PUBLIC_KEY: platformPublicPem,
        WECHAT_NOTIFY_URL: 'https://pay.example.com/api/v1/callbacks/wechat-pay',
        ALIPAY_APP_ID: ALI_APP_ID,
        ALIPAY_PRIVATE_KEY: merchantPrivatePem,
        ALIPAY_PUBLIC_KEY: merchantPublicPem,
        ALIPAY_SELLER_ID: ALI_SELLER_ID,
        ALIPAY_NOTIFY_URL: 'https://pay.example.com/api/v1/callbacks/alipay',
      };
      // 不注入 paymentGateways：createApp 自动从 env 构造网关并挂载公开回调
      const app = createApp({
        databaseUrl: T06_DATABASE_URL,
        clock,
        devAuthMock: true,
        jwtSecret: 't06-test-secret',
        enableSandboxPay: false, // 生产模式关闭沙箱，同时验证真实回调仍正常挂载
        paymentEnv,
      });
      const { token } = await login(app);
      const order = await createOrder(app, token, 'ALIPAY', 'PRO_YEAR');
      expect(typeof order.payParams.orderString).toBe('string');

      const body = buildAlipayCallbackBody({
        app_id: ALI_APP_ID,
        seller_id: ALI_SELLER_ID,
        out_trade_no: order.outTradeNo,
        trade_no: '2026122499998888',
        trade_status: 'TRADE_SUCCESS',
        total_amount: '158.00',
      });
      const res = await app.fetch(new Request('http://localhost/api/v1/callbacks/alipay', {
        method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded' }, body,
      }));
      expect(res.status).toBe(200);
      expect(await res.text()).toBe('success');
      expect((await getOrder(app, token, order.outTradeNo)).status).toBe('FULFILLED');
    } finally {
      rmSync(dir, { recursive: true, force: true });
    }
  });

  it('支付宝 closeOrder 通过 mock fetchImpl 提交 RSA2 签名表单，非 10000 响应抛错不误关本地单', async () => {
    let lastBody = '';
    let shouldFail = false;
    const mockFetch: typeof fetch = async (_input, init) => {
      lastBody = String(init?.body ?? '');
      const payload = shouldFail
        ? { code: '40004', msg: 'Business Failed', sub_code: 'ACQ.TRADE_STATUS_ERROR', sub_msg: '交易状态非法' }
        : { code: '10000', msg: 'Success' };
      const nodeText = JSON.stringify(payload);
      const sign = referenceRsaSignBase64(nodeText, merchantPrivatePem);
      return new Response(`{"alipay_trade_close_response":${nodeText},"sign":${JSON.stringify(sign)}}`, { status: 200 });
    };
    const gw = makeAlipayGateway({ fetchImpl: mockFetch });
    await gw.closeOrder('FM_CLOSE_001');
    const params = parseUrlEncodedParams(lastBody);
    expect(params.method).toBe('alipay.trade.close');
    expect(JSON.parse(params.biz_content!).out_trade_no).toBe('FM_CLOSE_001');
    expect(referenceRsaVerify(referenceAlipaySignContent(params), params.sign!, merchantPublicPem)).toBe(true);

    shouldFail = true;
    await expect(gw.closeOrder('FM_CLOSE_001')).rejects.toThrow();
  });
});
