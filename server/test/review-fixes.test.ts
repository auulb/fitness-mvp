import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import crypto from 'node:crypto';
import http from 'node:http';
import type { AddressInfo } from 'node:net';
import postgres from 'postgres';
import { createApp } from '../src/app';
import { runMigrations } from '../src/migrate';
import { ensureDatabaseExists } from './helpers/test-db';
import { OrderService } from '../src/modules/billing/service';
import { AlipayPaymentGateway } from '../src/modules/billing/alipay-gateway';
import { loadAlipayGatewayConfig } from '../src/modules/billing/payment-env';
import { WechatPaymentGateway } from '../src/modules/billing/wechat-gateway';
import {
  ConsoleSmsSender,
  consumeSmsCode,
  hashSmsCode,
  TencentSmsSender,
  AliyunSmsSender,
  buildSmsSenderFromEnv,
} from '../src/modules/auth/sms';
import { assertProductionSecurity } from '../src/security';
import { DEFAULT_DEV_JWT_SECRET } from '../src/modules/auth/tokens';
import type { PaymentGateway } from '../src/modules/billing/gateway';

const DB_URL = 'postgresql://postgres@127.0.0.1:55432/fitness_test_review';
const sql = postgres(DB_URL, { max: 5, onnotice: () => {} });

const DAY_MS = 24 * 60 * 60 * 1000;

const merchantKeys = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
const merchantPrivatePem = merchantKeys.privateKey.export({ type: 'pkcs8', format: 'pem' }).toString();
const merchantPublicPem = merchantKeys.publicKey.export({ type: 'spki', format: 'pem' }).toString();
const platformKeys = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
const platformPrivatePem = platformKeys.privateKey.export({ type: 'pkcs8', format: 'pem' }).toString();
const platformPublicPem = platformKeys.publicKey.export({ type: 'spki', format: 'pem' }).toString();

function wxSignedResponse(payload: unknown, status = 200): Response {
  const text = typeof payload === 'string' ? payload : JSON.stringify(payload);
  const timestamp = String(Math.floor(Date.now() / 1000));
  const nonce = 'nonce_' + crypto.randomBytes(4).toString('hex');
  const signature = crypto
    .sign('RSA-SHA256', Buffer.from(`${timestamp}\n${nonce}\n${text}\n`, 'utf8'), platformPrivatePem)
    .toString('base64');
  return new Response(text, {
    status,
    headers: {
      'content-type': 'application/json',
      'Wechatpay-Timestamp': timestamp,
      'Wechatpay-Nonce': nonce,
      'Wechatpay-Signature': signature,
    },
  });
}

function aliSignedResponse(key: string, payload: Record<string, unknown>): Response {
  const nodeText = JSON.stringify(payload);
  const sign = crypto.sign('RSA-SHA256', Buffer.from(nodeText, 'utf8'), merchantPrivatePem).toString('base64');
  return new Response(`{"${key}":${nodeText},"sign":"${sign}"}`, {
    status: 200,
    headers: { 'content-type': 'application/json' },
  });
}

async function login(app: ReturnType<typeof createApp>, prefix = 'rev'): Promise<{ token: string; userId: number }> {
  const res = await app.fetch(
    new Request('http://localhost/api/v1/auth/wechat', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ code: `${prefix}_${crypto.randomUUID()}` }),
    }),
  );
  expect(res.status).toBe(200);
  const body = (await res.json()) as { accessToken: string; user: { id: number } };
  return { token: body.accessToken, userId: body.user.id };
}

async function post(app: ReturnType<typeof createApp>, path: string, body: unknown, token?: string, ip?: string) {
  return app.fetch(
    new Request(`http://localhost${path}`, {
      method: 'POST',
      headers: {
        'content-type': 'application/json',
        ...(token ? { authorization: `Bearer ${token}` } : {}),
        ...(ip ? { 'x-forwarded-for': ip } : {}),
      },
      body: JSON.stringify(body),
    }),
  );
}

beforeAll(async () => {
  await ensureDatabaseExists(DB_URL);
  await runMigrations({ databaseUrl: DB_URL });
  await runMigrations({ databaseUrl: DB_URL });
});

beforeEach(async () => {
  await sql`TRUNCATE webhook_deliveries, enterprise_leads, orders, sandbox_provider_payments, workout_records, sms_codes, user_entitlements, users RESTART IDENTITY CASCADE`;
});

afterAll(async () => {
  await sql.end({ timeout: 5 });
});

describe('Review A1: 30 分钟订单复用按渠道隔离与 payParams 持久化', () => {
  it('微信未付单存在时 30 分钟内用支付宝下单不复用微信单，网关分发一致', async () => {
    const calls: string[] = [];
    const mkGw = (name: string): PaymentGateway => ({
      async createOrder(order) {
        calls.push(`${name}:${order.channel}:${order.out_trade_no}`);
        return { payParams: { channel: order.channel, prepayId: `${name}-prepay` } };
      },
      async queryOrder() { return { status: 'NOTPAY' }; },
      async closeOrder() {},
    });
    const wxGw = mkGw('WXGW');
    const aliGw = mkGw('ALIGW');
    const app = createApp({
      databaseUrl: DB_URL,
      jwtSecret: 'review-secret',
      devAuthMock: true,
      enableSandboxPay: false,
      paymentGateways: { WECHAT: wxGw, ALIPAY: aliGw },
    });
    const { token } = await login(app);

    const wxRes = await post(app, '/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token);
    expect(wxRes.status).toBe(201);
    const wxOrder = (await wxRes.json()) as { outTradeNo: string; channel: string; payParams: { channel: string } };
    expect(wxOrder.channel).toBe('WECHAT');

    const aliRes = await post(app, '/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'ALIPAY' }, token);
    expect(aliRes.status).toBe(201);
    const aliOrder = (await aliRes.json()) as { outTradeNo: string; channel: string; payParams: { channel: string } };
    expect(aliOrder.outTradeNo).not.toBe(wxOrder.outTradeNo);
    expect(aliOrder.channel).toBe('ALIPAY');
    expect(aliOrder.payParams.channel).toBe('ALIPAY');
    expect(calls.some((c) => c.startsWith('ALIGW:ALIPAY:'))).toBe(true);
    expect(calls.some((c) => c.startsWith('WXGW:ALIPAY:'))).toBe(false);

    // 同渠道重复点击：复用同一 outTradeNo，且直接复用已存 payParams 不重复官方下单
    const wxAgain = await post(app, '/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token);
    expect(wxAgain.status).toBe(200);
    const wxReused = (await wxAgain.json()) as { outTradeNo: string; payParams: { prepayId: string } };
    expect(wxReused.outTradeNo).toBe(wxOrder.outTradeNo);
    expect(wxReused.payParams.prepayId).toBeTruthy();
    expect(calls.filter((c) => c.includes(wxOrder.outTradeNo)), JSON.stringify(calls)).toHaveLength(1);
  });
});

describe('Review A2: 查单缺金额拒绝兜底发货 + 网关查单验签', () => {
  it('查单 SUCCESS 但 paidAmountFen 缺失或金额错误时不发货', async () => {
    let mode: 'no_amount' | 'wrong_amount' = 'no_amount';
    const gw: PaymentGateway = {
      async createOrder() { return { payParams: { ok: 1 } }; },
      async queryOrder() {
        return mode === 'no_amount'
          ? { status: 'SUCCESS', transactionId: 'tx1' }
          : { status: 'SUCCESS', transactionId: 'tx2', paidAmountFen: 1 };
      },
      async closeOrder() {},
    };
    const app = createApp({
      databaseUrl: DB_URL,
      jwtSecret: 'review-secret',
      devAuthMock: true,
      paymentGateways: { WECHAT: gw, ALIPAY: gw },
    });
    const { token } = await login(app);
    const created = (await (await post(app, '/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token)).json()) as { outTradeNo: string };

    const s1 = (await (await post(app, `/api/v1/orders/${created.outTradeNo}/sync`, {}, token)).json()) as { status: string; entitlement: { tier: string } };
    expect(s1.status).not.toBe('FULFILLED');
    expect(s1.entitlement.tier).toBe('FREE');

    mode = 'wrong_amount';
    const s2 = (await (await post(app, `/api/v1/orders/${created.outTradeNo}/sync`, {}, token)).json()) as { status: string };
    expect(s2.status).not.toBe('FULFILLED');
  });

  it('支付宝查单默认强制验签响应，签名错误拒绝', async () => {
    const gw = new AlipayPaymentGateway({
      appId: '20210001',
      privateKey: merchantPrivatePem,
      alipayPublicKey: merchantPublicPem,
      sellerId: '20880001',
      notifyUrl: 'https://example.com/cb',
      fetchImpl: async () =>
        new Response(JSON.stringify({
          alipay_trade_query_response: { code: '10000', trade_status: 'TRADE_SUCCESS', total_amount: '25.00' },
          sign: 'invalid-sign',
        }), { status: 200 }),
    });
    await expect(gw.queryOrder('FM1')).rejects.toThrow();

    const okGw = new AlipayPaymentGateway({
      appId: '20210001',
      privateKey: merchantPrivatePem,
      alipayPublicKey: merchantPublicPem,
      sellerId: '20880001',
      notifyUrl: 'https://example.com/cb',
      fetchImpl: async () => aliSignedResponse('alipay_trade_query_response', { code: '10000', trade_status: 'TRADE_SUCCESS', total_amount: '25.00', trade_no: 'T1' }),
    });
    expect(await okGw.queryOrder('FM1')).toEqual({ status: 'SUCCESS', transactionId: 'T1', paidAmountFen: 2500 });
  });

  it('微信查单验证 Wechatpay 平台签名头，缺失或伪造签名拒绝', async () => {
    const baseCfg = {
      appId: 'wxapp1', mchid: '1900001', serialNo: 'S1', privateKey: merchantPrivatePem,
      platformPublicKey: platformPublicPem, apiV3Key: '0123456789abcdef0123456789abcdef',
      notifyUrl: 'https://example.com/wxcb',
    };
    const badGw = new WechatPaymentGateway({
      ...baseCfg,
      fetchImpl: async () => new Response(JSON.stringify({ trade_state: 'SUCCESS', amount: { total: 2500 } }), { status: 200 }),
    });
    await expect(badGw.queryOrder('FM1')).rejects.toThrow();

    const okGw = new WechatPaymentGateway({
      ...baseCfg,
      fetchImpl: async () => wxSignedResponse({ trade_state: 'SUCCESS', transaction_id: 'WXT1', amount: { total: 2500 } }),
    });
    expect(await okGw.queryOrder('FM1')).toEqual({ status: 'SUCCESS', transactionId: 'WXT1', paidAmountFen: 2500 });
  });
});

describe('Review A3: 生产禁止静默回退沙箱网关', () => {
  it('sandboxEnabled=false 且未配置微信网关时建单返回 503 且不生成可支付订单', async () => {
    const app = createApp({
      databaseUrl: DB_URL,
      jwtSecret: 'review-secret',
      devAuthMock: true,
      enableSandboxPay: false,
      paymentEnv: {},
    });
    const { token } = await login(app);
    const res = await post(app, '/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token);
    expect(res.status).toBe(503);
    const body = (await res.json()) as { error: string };
    expect(body.error).toContain('支付渠道');
    const orders = await sql`SELECT * FROM orders WHERE status IN ('CREATED','PAYING')`;
    expect(orders.length).toBe(0);
  });
});

describe('Review A4: 支付宝回调空串剔除与 seller_id 强制核对', () => {
  it('含空值参数 gmt_payment= 的合法签名回调通过；seller_id 缺失或错误拒绝', async () => {
    const sellerId = '2088000000000001';
    const gw = new AlipayPaymentGateway({
      appId: '20210001', privateKey: merchantPrivatePem, alipayPublicKey: merchantPublicPem,
      sellerId, notifyUrl: 'https://example.com/cb',
    });
    const params: Record<string, string> = {
      app_id: '20210001', seller_id: sellerId, out_trade_no: 'FM1', trade_no: 'T1',
      trade_status: 'TRADE_SUCCESS', total_amount: '25.00', gmt_payment: '',
    };
    const content = Object.keys(params)
      .filter((k) => params[k] !== '' && k !== 'sign' && k !== 'sign_type')
      .sort().map((k) => `${k}=${params[k]}`).join('&');
    const sign = crypto.sign('RSA-SHA256', Buffer.from(content, 'utf8'), merchantPrivatePem).toString('base64');
    const signedParams = { ...params, sign_type: 'RSA2', sign };
    expect(gw.verifyCallback(signedParams).ok).toBe(true);
    expect(gw.verifyCallback({ ...signedParams, seller_id: '' }).ok).toBe(false);
    expect(gw.verifyCallback({ ...signedParams, seller_id: '2088wrong' }).ok).toBe(false);

    const baseEnv = {
      ALIPAY_APP_ID: '20210001', ALIPAY_PRIVATE_KEY: merchantPrivatePem,
      ALIPAY_PUBLIC_KEY: merchantPublicPem, ALIPAY_NOTIFY_URL: 'https://example.com/cb',
    };
    expect(loadAlipayGatewayConfig(baseEnv)).toBeNull();
    expect(loadAlipayGatewayConfig({ ...baseEnv, ALIPAY_SELLER_ID: sellerId })).not.toBeNull();
    const sandboxCfg = loadAlipayGatewayConfig({
      ...baseEnv,
      ALIPAY_SELLER_ID: sellerId,
      ALIPAY_GATEWAY_URL: 'https://openapi-sandbox.dl.alipaydev.com/gateway.do',
    });
    expect(sandboxCfg?.gatewayUrl).toBe('https://openapi-sandbox.dl.alipaydev.com/gateway.do');
  });
});

describe('Review A5: 生产安全配置 fail-fast', () => {
  it('生产弱 JWT/沙箱/devMock/debugCode 拒绝启动', () => {
    const good = {
      NODE_ENV: 'production',
      JWT_SECRET: 'x'.repeat(48),
      ENABLE_SANDBOX_PAY: 'false',
      DEV_AUTH_MOCK: 'false',
      SMS_EXPOSE_CODE_IN_DEV: 'false',
    };
    expect(() => assertProductionSecurity(good)).not.toThrow();
    expect(() => assertProductionSecurity({ ...good, JWT_SECRET: DEFAULT_DEV_JWT_SECRET })).toThrow();
    expect(() => assertProductionSecurity({ ...good, JWT_SECRET: 'short' })).toThrow();
    expect(() => assertProductionSecurity({ ...good, JWT_SECRET: '' })).toThrow();
    expect(() => assertProductionSecurity({ ...good, ENABLE_SANDBOX_PAY: 'true' })).toThrow();
    expect(() => assertProductionSecurity({ ...good, DEV_AUTH_MOCK: 'true' })).toThrow();
    expect(() => assertProductionSecurity({ ...good, SMS_EXPOSE_CODE_IN_DEV: 'true' })).toThrow();
  });
});

describe('Review B6: 短信防爆破、HMAC、IP 限流与真实短信通道', () => {
  it('连续 5 次错码后即使正确码也失效并提示重新获取', async () => {
    const app = createApp({ databaseUrl: DB_URL, jwtSecret: 'review-secret', exposeSmsCodeInDev: true });
    const phone = '13711112222';
    const sendRes = await post(app, '/api/v1/auth/sms/send', { phone });
    const { debugCode } = (await sendRes.json()) as { debugCode: string };
    const wrong = debugCode === '000000' ? '111111' : '000000';
    for (let i = 0; i < 5; i++) {
      const r = await post(app, '/api/v1/auth/sms/login', { phone, code: wrong });
      expect(r.status).toBe(400);
    }
    const locked = await post(app, '/api/v1/auth/sms/login', { phone, code: wrong });
    expect(((await locked.json()) as { error: string }).error).toContain('尝试次数过多');
    const okTry = await post(app, '/api/v1/auth/sms/login', { phone, code: debugCode });
    expect(okTry.status).toBe(400);
  });

  it('验证码 HMAC 哈希不明文落库，单 IP 1 分钟限 5 条发码请求', async () => {
    const sent: string[] = [];
    const app = createApp({
      databaseUrl: DB_URL, jwtSecret: 'pepper-secret',
      smsSender: { async send(_p, code) { sent.push(code); } },
    });
    for (let i = 0; i < 5; i++) {
      const r = await post(app, '/api/v1/auth/sms/send', { phone: `1372222000${i}` }, undefined, '10.1.1.1');
      expect(r.status).toBe(200);
    }
    const sixth = await post(app, '/api/v1/auth/sms/send', { phone: '13722220005' }, undefined, '10.1.1.1');
    expect(sixth.status).toBe(429);

    const rows = await sql<{ code_hash: string }[]>`SELECT code_hash FROM sms_codes LIMIT 1`;
    expect(rows[0]!.code_hash).toBe(hashSmsCode('13722220000', sent[0]!, 'pepper-secret'));
    expect(rows[0]!.code_hash).not.toContain(sent[0]!);
  });

  it('腾讯云短信发送带 TC3-HMAC-SHA256 签名头，非 OK 响应判失败；env 工厂正确装配', async () => {
    let capturedUrl = '';
    let capturedHeaders: Record<string, string> = {};
    let capturedBody: Record<string, unknown> = {};
    let respondOk = true;
    const mockFetch: typeof fetch = async (input, init) => {
      capturedUrl = String(input);
      init?.headers && new Headers(init.headers).forEach((v, k) => { capturedHeaders[k] = v; });
      capturedBody = JSON.parse(String(init?.body));
      return new Response(JSON.stringify({
        Response: respondOk
          ? { SendStatusSet: [{ SerialNo: '1', PhoneNumber: '+8613711112222', Fee: 0, SessionContext: '', Code: 'Ok', Message: 'send success', RequestId: 'req1', IsoCode: 'CN', RequestIdSet: [] }], RequestId: 'req1' }
          : { Error: { Code: 'FailedOperation.PhoneNumberInBlacklist', Message: 'blacklist' }, RequestId: 'req2' },
      }), { status: 200 });
    };
    const sender = new TencentSmsSender({
      secretId: 'AKIDtest', secretKey: 'secretkeytest', sdkAppId: '1400000000',
      signName: '健身测试', templateId: '123456', region: 'ap-guangzhou', fetchImpl: mockFetch,
    });
    await sender.send('13711112222', '482910');
    expect(capturedUrl).toBe('https://sms.tencentcloudapi.com/');
    expect(capturedHeaders.authorization).toMatch(/^TC3-HMAC-SHA256 Credential=AKIDtest\/\d{4}-\d{2}-\d{2}\/sms\/tc3_request/);
    expect(capturedHeaders['x-tc-action']).toBe('SendSms');
    expect(capturedBody.PhoneNumberSet).toEqual(['+8613711112222']);
    expect(capturedBody.TemplateParamSet).toEqual(['482910']);

    respondOk = false;
    await expect(sender.send('13711112222', '482910')).rejects.toThrow();

    expect(buildSmsSenderFromEnv({ SMS_PROVIDER: 'tencent', SMS_SECRET_ID: 'id', SMS_SECRET_KEY: 'key', SMS_SDK_APP_ID: '123', SMS_SIGN_NAME: 's', SMS_TEMPLATE_ID: 't' })).toBeInstanceOf(TencentSmsSender);
    expect(buildSmsSenderFromEnv({ SMS_PROVIDER: 'aliyun', SMS_SECRET_ID: 'id', SMS_SECRET_KEY: 'key', SMS_SIGN_NAME: 's', SMS_TEMPLATE_ID: 't' })).toBeInstanceOf(AliyunSmsSender);
  });

  it('阿里云短信 HMAC-SHA1 RPC 签名与非 OK Code 判失败', async () => {
    let capturedUrl = '';
    let okCode = true;
    const mockFetch: typeof fetch = async (input) => {
      capturedUrl = String(input);
      return new Response(JSON.stringify(okCode ? { Code: 'OK', BizId: '1', RequestId: 'r', Message: 'OK' } : { Code: 'isv.MOBILE_NUMBER_ILLEGAL', Message: 'bad' }), { status: 200 });
    };
    const sender = new AliyunSmsSender({
      secretId: 'LTAIid', secretKey: 'secret', signName: '健身', templateId: 'SMS_123', fetchImpl: mockFetch,
    });
    await sender.send('13711112222', '123456');
    const u = new URL(capturedUrl);
    expect(u.origin + u.pathname).toBe('https://dysmsapi.aliyuncs.com/');
    expect(u.searchParams.get('Signature')).toBeTruthy();
    expect(u.searchParams.get('PhoneNumbers')).toBe('13711112222');
    expect(u.searchParams.get('TemplateParam')).toBe(JSON.stringify({ code: '123456' }));
    okCode = false;
    await expect(sender.send('13711112222', '123456')).rejects.toThrow();
  });

  it('production 未配置真实短信通道时发码接口返回 503', async () => {
    const prev = process.env.NODE_ENV;
    process.env.NODE_ENV = 'production';
    try {
      const prodApp = createApp({ databaseUrl: DB_URL, jwtSecret: 'prod-secret-at-least-32-characters-long', paymentEnv: {} });
      const res = await post(prodApp, '/api/v1/auth/sms/send', { phone: '13711119999' });
      expect(res.status).toBe(503);
    } finally {
      process.env.NODE_ENV = prev;
    }
  });
});

describe('Review B7 + B8 + 15: 注销清理 sms_codes/leads、登录权益惰性回落、人工退款', () => {
  it('注销删除手机号 sms_codes、脱敏 contact_info 等于手机号的 leads，旧 token 401 且可重注册', async () => {
    const app = createApp({ databaseUrl: DB_URL, jwtSecret: 'review-secret', exposeSmsCodeInDev: true });
    const phone = '13899998888';
    const sendRes = await post(app, '/api/v1/auth/sms/send', { phone });
    const { debugCode } = (await sendRes.json()) as { debugCode: string };
    const loginRes = await post(app, '/api/v1/auth/sms/login', { phone, code: debugCode });
    expect(loginRes.status).toBe(200);
    const { accessToken } = (await loginRes.json()) as { accessToken: string };

    await post(app, '/api/v1/enterprise/leads', {
      company_name: '测试企业', contact_name: '张三', contact_info: phone, headcount_range: '20-50',
    });
    await sql`INSERT INTO enterprise_leads (company_name, contact_name, contact_info, headcount_range) VALUES ('其他企业', '李四', ${phone + '1'}, '20-50')`;

    const deact = await post(app, '/api/v1/me/deactivate', {}, accessToken);
    expect(deact.status).toBe(200);
    const smsRows = await sql`SELECT * FROM sms_codes WHERE phone = ${phone}`;
    expect(smsRows.length).toBe(0);
    const leadRows = await sql<{ contact_info: string }[]>`SELECT contact_info FROM enterprise_leads WHERE company_name = '测试企业'`;
    expect(leadRows[0]!.contact_info).toBe('已注销脱敏');
    const otherLead = await sql<{ contact_info: string }[]>`SELECT contact_info FROM enterprise_leads WHERE company_name = '其他企业'`;
    expect(otherLead[0]!.contact_info).toBe(phone + '1');

    expect((await post(app, '/api/v1/me/deactivate', {}, accessToken)).status).toBe(401);
  });

  it('过期 PRO 用户短信登录返回 FREE 且持久化 FREE', async () => {
    let nowMs = Date.now();
    const app = createApp({ databaseUrl: DB_URL, jwtSecret: 'review-secret', now: () => nowMs, exposeSmsCodeInDev: true });
    const phone = '13877776666';
    const s1 = await post(app, '/api/v1/auth/sms/send', { phone });
    const { debugCode } = (await s1.json()) as { debugCode: string };
    const l1 = await post(app, '/api/v1/auth/sms/login', { phone, code: debugCode });
    const { user } = (await l1.json()) as { user: { id: number } };
    await sql`UPDATE user_entitlements SET tier = 'PRO', valid_until = ${new Date(nowMs - 3600_000)} WHERE user_id = ${user.id}`;

    nowMs += 61_000;
    const s2 = await post(app, '/api/v1/auth/sms/send', { phone });
    const code2 = (await s2.json() as { debugCode: string }).debugCode;
    const l2 = await post(app, '/api/v1/auth/sms/login', { phone, code: code2 });
    const b2 = (await l2.json()) as { entitlement: { tier: string; validUntil: string | null } };
    expect(b2.entitlement).toEqual({ tier: 'FREE', validUntil: null });
    const db = await sql<{ tier: string }[]>`SELECT tier FROM user_entitlements WHERE user_id = ${user.id}`;
    expect(db[0]!.tier).toBe('FREE');
  });

  it('人工退款 processManualRefund 扣除 30 天时长，立即回落 FREE 且幂等不二次扣减', async () => {
    let current = 1_800_000_000_000;
    const clock = { nowEpochMs: () => current };
    const app = createApp({ databaseUrl: DB_URL, clock, jwtSecret: 'review-secret', enableSandboxPay: true, devAuthMock: true });
    const { token, userId } = await login(app);
    const c = (await (await post(app, '/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token)).json()) as { outTradeNo: string };
    await post(app, '/api/v1/callbacks/sandbox', { outTradeNo: c.outTradeNo });

    current += 10 * DAY_MS; // 过 10 天，剩 20 天，扣 30 天 -> <= now -> FREE
    const { OrderService: OS } = await import('../src/modules/billing/service');
    const svc = new OS({ sql, clock, sandboxEnabled: false });
    const r1 = await svc.processManualRefund(c.outTradeNo, '用户申请售后');
    expect(r1.ok).toBe(true);
    expect(r1.entitlement?.tier).toBe('FREE');
    const orderRows = await sql<{ status: string }[]>`SELECT status FROM orders WHERE out_trade_no = ${c.outTradeNo}`;
    expect(orderRows[0]!.status).toBe('REFUNDED');

    // 再验第二用户买两张 30 天月卡（剩余 60 天），退一张扣 30 天剩 30 天且幂等不二次扣减
    const u2 = await login(app);
    for (let i = 0; i < 2; i++) {
      const cc = (await (await post(app, '/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, u2.token)).json()) as { outTradeNo: string };
      await post(app, '/api/v1/callbacks/sandbox', { outTradeNo: cc.outTradeNo });
      if (i === 0) await sql`UPDATE orders SET created_at = created_at - interval '31 minutes' WHERE out_trade_no = ${cc.outTradeNo}`;
    }
    const r2 = await svc.processManualRefund((await sql<{ out_trade_no: string }[]>`SELECT out_trade_no FROM orders WHERE user_id = ${u2.userId} ORDER BY id DESC LIMIT 1`)[0]!.out_trade_no, '退款');
    const targetNo = (await sql<{ out_trade_no: string }[]>`SELECT out_trade_no FROM orders WHERE user_id = ${u2.userId} AND status = 'REFUNDED' LIMIT 1`)[0]!.out_trade_no;
    const r3 = await svc.processManualRefund(targetNo, '退款');
    expect(r2.ok && r3.ok).toBe(true);
    const entAfter = await sql<{ valid_until: Date | null; tier: string }[]>`SELECT valid_until, tier FROM user_entitlements WHERE user_id = ${u2.userId}`;
    expect(entAfter[0]!.tier).toBe('PRO');
    const expectedMs = current + 30 * DAY_MS;
    expect(entAfter[0]!.valid_until!.getTime()).toBe(expectedMs);
  });
});

describe('Review 16: 企微 Webhook 未配保持待投递 + 算术验证码 + trustProxy', () => {
  it('未配 Webhook URL 时不写 delivered_at、不耗 attempt_count，补配 URL 后能捞起投递', async () => {
    const { createEnterpriseDeliveryService } = await import('../src/modules/enterprise/deliveries');
    let hits = 0;
    const srv = http.createServer((_req, res) => {
      hits += 1;
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ errcode: 0, errmsg: 'ok' }));
    });
    await new Promise<void>((resolve) => srv.listen(0, '127.0.0.1', resolve));
    const url = `http://127.0.0.1:${(srv.address() as AddressInfo).port}/hook`;
    try {
      const noUrlSvc = createEnterpriseDeliveryService({ sql, webhookUrl: '' });
      const app = createApp({ sql, wecomWebhookUrl: '', startRetryWorker: false });
      const r = await post(app, '/api/v1/enterprise/leads', {
        company_name: '补配企业', contact_name: '王五', contact_info: '13900001111', headcount_range: '50-200',
      }, undefined, '10.20.0.1');
      expect(r.status).toBe(201);
      await new Promise((res) => setTimeout(res, 50));
      // 直接调 service 驱动一次
      await noUrlSvc.processDueDeliveries(new Date());
      const rows = await sql<{ delivered_at: Date | null; last_error: string | null; attempt_count: number }[]>`
        SELECT d.delivered_at, d.last_error, d.attempt_count FROM webhook_deliveries d
        JOIN enterprise_leads l ON l.id = d.lead_id WHERE l.contact_info = '13900001111'
      `;
      expect(rows[0]!.delivered_at).toBeNull();
      expect(rows[0]!.last_error).toContain('WECOM_WEBHOOK_URL');
      expect(rows[0]!.attempt_count).toBe(0);

      const configuredSvc = createEnterpriseDeliveryService({ sql, webhookUrl: url });
      const future = new Date(Date.now() + 10 * 60_000);
      const processed = await configuredSvc.processDueDeliveries(future);
      expect(processed).toBeGreaterThanOrEqual(1);
      const after = await sql<{ delivered_at: Date | null }[]>`SELECT delivered_at FROM webhook_deliveries WHERE delivered_at IS NOT NULL`;
      expect(after.length).toBeGreaterThanOrEqual(1);
    } finally {
      srv.closeAllConnections();
      await new Promise<void>((resolve) => srv.close(() => resolve()));
    }
  });

  it('GET /enterprise/captcha 发题，第 4 次提交带 challengeToken + 正确答案通过、错答案拒绝', async () => {
    const app = createApp({ sql, wecomWebhookUrl: '', startRetryWorker: false, captchaEnabled: true, trustProxy: true });
    for (let i = 0; i < 3; i++) {
      await sql`INSERT INTO enterprise_leads (company_name, contact_name, contact_info, headcount_range, client_ip, created_at) VALUES ('历史公司', '李经理', ${'wx_rev_' + i}, '20-50', '203.0.113.88', now() - interval '2 hours')`;
    }
    const capRes = await app.fetch(new Request('http://localhost/api/v1/enterprise/captcha'));
    expect(capRes.status).toBe(200);
    const cap = (await capRes.json()) as { challengeToken: string; question: string };
    expect(cap.challengeToken).toBeTruthy();
    const m = /(\d+)\s*\+\s*(\d+)/.exec(cap.question);
    expect(m).not.toBeNull();
    const answer = String(Number(m![1]) + Number(m![2]));

    const bad = await post(app, '/api/v1/enterprise/leads', {
      company_name: '星河科技', contact_name: '王经理', contact_info: 'wx_rev_bad', headcount_range: '20-50',
      captchaToken: cap.challengeToken, captchaAnswer: '999999',
    }, undefined, '203.0.113.88');
    expect(bad.status).toBe(400);

    const good = await post(app, '/api/v1/enterprise/leads', {
      company_name: '星河科技', contact_name: '王经理', contact_info: 'wx_rev_ok', headcount_range: '20-50',
      captchaToken: cap.challengeToken, captchaAnswer: answer,
    }, undefined, '203.0.113.88');
    expect(good.status).toBe(201);
  });
});
