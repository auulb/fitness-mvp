import crypto from 'node:crypto';
import type { Clock } from './clock';
import type { CreateOrderResult, PaymentGateway, QueryOrderResult } from './gateway';
import type { BillingProduct } from './products';
import type { OrderRow } from './types';
import {
  createPaymentAlertNotifier,
  extractPublicKeyFromCertPem,
  normalizePrivateKeyPem,
  normalizePublicKeyPem,
  type PaymentAlertHook,
} from './payment-config';

export interface WechatGatewayConfig {
  appId: string;
  mchid: string;
  serialNo: string;
  /** 商户 API 证书私钥 PEM（PKCS#8） */
  privateKey: string;
  /** 微信支付平台公钥 PEM（WECHAT_PLATFORM_PUBLIC_KEY） */
  platformPublicKey?: string;
  /** 微信支付平台证书 PEM（可选替代 platformPublicKey，自动提取证书公钥） */
  platformCertPem?: string;
  /** 32 字节 APIv3 密钥 */
  apiV3Key: string;
  notifyUrl: string;
  baseUrl?: string;
  fetchImpl?: typeof fetch;
  clock?: Clock;
  alertWebhookUrl?: string;
  alertHook?: PaymentAlertHook;
}

export interface WechatCallbackHeaders {
  timestamp?: string;
  nonce?: string;
  signature?: string;
  serial?: string;
}

export interface WechatNotifyData {
  appid: string;
  mchid: string;
  outTradeNo: string;
  transactionId: string;
  tradeState: string;
  successTime?: string;
  amountFen: number;
}

export type WechatCallbackVerifyResult =
  | { ok: true; data: WechatNotifyData }
  | { ok: false; status: 400 | 401 | 404 | 500; message: string };

export interface WechatCallbackVerifier {
  verifyCallback(
    headers: WechatCallbackHeaders,
    rawBody: string,
    nowEpochMs?: number,
  ): WechatCallbackVerifyResult | Promise<WechatCallbackVerifyResult>;
}

export { extractPublicKeyFromCertPem } from './payment-config';

export class WechatPaymentGateway implements PaymentGateway, WechatCallbackVerifier {
  private readonly appId: string;
  private readonly mchid: string;
  private readonly serialNo: string;
  private readonly privateKey: crypto.KeyObject;
  private readonly platformPublicKey: crypto.KeyObject;
  private readonly apiV3KeyBuf: Buffer;
  private readonly notifyUrl: string;
  private readonly baseUrl: string;
  private readonly fetchImpl: typeof fetch;
  private readonly clock?: Clock;
  readonly alertHook?: PaymentAlertHook;

  constructor(config: WechatGatewayConfig, fetchImpl?: typeof fetch) {
    this.appId = config.appId;
    this.mchid = config.mchid;
    this.serialNo = config.serialNo;
    this.privateKey = crypto.createPrivateKey(normalizePrivateKeyPem(config.privateKey));
    const pubPem = config.platformPublicKey ?? (config.platformCertPem ? extractPublicKeyFromCertPem(config.platformCertPem) : undefined);
    if (!pubPem) throw new Error('微信网关缺少平台公钥或平台证书配置');
    this.platformPublicKey = crypto.createPublicKey(normalizePublicKeyPem(pubPem));
    this.apiV3KeyBuf = Buffer.from(config.apiV3Key, 'utf8');
    if (this.apiV3KeyBuf.length !== 32) {
      throw new Error('微信 APIv3 密钥必须为 32 字节');
    }
    this.notifyUrl = config.notifyUrl;
    this.baseUrl = (config.baseUrl ?? 'https://api.mch.weixin.qq.com').replace(/\/+$/, '');
    this.fetchImpl =
      fetchImpl ??
      config.fetchImpl ??
      ((input: Parameters<typeof fetch>[0], init?: Parameters<typeof fetch>[1]) => fetch(input, init));
    this.clock = config.clock;
    if (config.alertHook) this.alertHook = config.alertHook;
  }

  private nowMs(): number {
    return this.clock ? this.clock.nowEpochMs() : Date.now();
  }

  private signBase64(content: string): string {
    return crypto.sign('RSA-SHA256', Buffer.from(content, 'utf8'), this.privateKey).toString('base64');
  }

  private merchantAuthHeader(method: string, pathWithQuery: string, body: string): Record<string, string> {
    const timestamp = String(Math.floor(this.nowMs() / 1000));
    const nonceStr = crypto.randomBytes(16).toString('hex');
    const signature = this.signBase64(`${method}\n${pathWithQuery}\n${timestamp}\n${nonceStr}\n${body}\n`);
    const authorization =
      `WECHATPAY2-SHA256-RSA2048 mchid="${this.mchid}",nonce_str="${nonceStr}",` +
      `signature="${signature}",timestamp="${timestamp}",serial_no="${this.serialNo}"`;
    return {
      Authorization: authorization,
      'Content-Type': 'application/json',
      Accept: 'application/json',
      'Wechatpay-Nonce': nonceStr,
    };
  }

  private async requestJson(method: string, pathWithQuery: string, bodyObj?: Record<string, unknown>): Promise<{ status: number; data: Record<string, unknown> | null }> {
    const body = bodyObj ? JSON.stringify(bodyObj) : '';
    const res = await this.fetchImpl(`${this.baseUrl}${pathWithQuery}`, {
      method,
      headers: this.merchantAuthHeader(method, pathWithQuery, body),
      ...(bodyObj ? { body } : {}),
    });
    const text = await res.text();
    if (!res.ok) {
      throw new Error(`微信支付接口 HTTP ${res.status}: ${text.slice(0, 200)}`);
    }
    if (text) {
      const timestamp = res.headers.get('Wechatpay-Timestamp') ?? undefined;
      const nonce = res.headers.get('Wechatpay-Nonce') ?? undefined;
      const signature = res.headers.get('Wechatpay-Signature') ?? undefined;
      if (!this.verifyPlatformSignature({ timestamp, nonce, signature }, text)) {
        throw new Error('微信支付响应平台签名验签失败');
      }
    }
    return { status: res.status, data: text ? (JSON.parse(text) as Record<string, unknown>) : null };
  }

  async createOrder(order: OrderRow, product: BillingProduct): Promise<CreateOrderResult> {
    const { data } = await this.requestJson('POST', '/v3/pay/transactions/app', {
      appid: this.appId,
      mchid: this.mchid,
      description: `健身${product.tier === 'MAX' ? 'Max' : 'Pro'}${product.durationDays === 30 ? '月卡' : '年卡'}`,
      out_trade_no: order.out_trade_no,
      notify_url: this.notifyUrl,
      amount: { total: Number(order.amount_fen), currency: 'CNY' },
    });
    const prepayId = typeof data?.prepay_id === 'string' ? data.prepay_id : '';
    if (!prepayId) throw new Error('微信下单响应缺少 prepay_id');

    // 客户端二次签名：appId\ntimeStamp\nnonceStr\npackage\n（App 支付 package 固定 Sign=WXPay 时按 prepayId 规则见规格与交接契约）
    const timeStamp = String(Math.floor(this.nowMs() / 1000));
    const nonceStr = crypto.randomBytes(16).toString('hex');
    const packageValue = 'Sign=WXPay';
    const sign = this.signBase64(`${this.appId}\n${timeStamp}\n${nonceStr}\n${prepayId}\n`);
    return {
      payParams: {
        appId: this.appId,
        partnerId: this.mchid,
        prepayId,
        packageValue,
        nonceStr,
        timeStamp,
        sign,
      },
    };
  }

  async queryOrder(outTradeNo: string): Promise<QueryOrderResult> {
    const path = `/v3/pay/transactions/out-trade-no/${encodeURIComponent(outTradeNo)}?mchid=${encodeURIComponent(this.mchid)}`;
    const { data } = await this.requestJson('GET', path);
    const tradeState = data?.trade_state;
    if (tradeState === 'SUCCESS') {
      const amount = data?.amount as { total?: unknown } | undefined;
      const paidAmountFen = typeof amount?.total === 'number' ? amount.total : undefined;
      return {
        status: 'SUCCESS',
        transactionId: typeof data?.transaction_id === 'string' ? data.transaction_id : undefined,
        ...(paidAmountFen !== undefined ? { paidAmountFen } : {}),
      };
    }
    if (tradeState === 'CLOSED' || tradeState === 'PAYERROR' || tradeState === 'REVOKED') {
      return { status: 'CLOSED' };
    }
    // NOTPAY / USERPAYING 及其它非终态一律视为未支付，防止误关单
    return { status: 'NOTPAY' };
  }

  async closeOrder(outTradeNo: string): Promise<void> {
    const path = `/v3/pay/transactions/out-trade-no/${encodeURIComponent(outTradeNo)}/close`;
    await this.requestJson('POST', path, { mchid: this.mchid });
  }

  private verifyPlatformSignature(
    headers: WechatCallbackHeaders,
    rawBody: string,
    nowEpochMs?: number,
    enforceTimeWindow = false,
  ): boolean {
    const { timestamp, nonce, signature } = headers;
    if (!timestamp || !nonce || !signature) return false;
    const tsSeconds = Number(timestamp);
    if (!Number.isFinite(tsSeconds)) return false;
    if (enforceTimeWindow) {
      const nowMs = nowEpochMs ?? this.nowMs();
      if (Math.abs(nowMs - tsSeconds * 1000) > 5 * 60 * 1000) return false;
    }
    const signContent = `${timestamp}\n${nonce}\n${rawBody}\n`;
    try {
      return crypto.verify(
        'RSA-SHA256',
        Buffer.from(signContent, 'utf8'),
        this.platformPublicKey,
        Buffer.from(signature, 'base64'),
      );
    } catch {
      return false;
    }
  }

  /** 微信平台回调验签（±5min 时间窗）+ AES-256-GCM 解密 + appid/mchid 核对。 */
  verifyCallback(headers: WechatCallbackHeaders, rawBody: string, nowEpochMs?: number): WechatCallbackVerifyResult {
    const { timestamp, nonce } = headers;
    if (!timestamp || !nonce || !headers.signature) {
      return { ok: false, status: 401, message: '缺少 Wechatpay 验签请求头' };
    }
    if (!Number.isFinite(Number(timestamp))) {
      return { ok: false, status: 401, message: 'Wechatpay-Timestamp 非法' };
    }
    const nowMs = nowEpochMs ?? this.nowMs();
    if (Math.abs(nowMs - Number(timestamp) * 1000) > 5 * 60 * 1000) {
      return { ok: false, status: 401, message: '回调时间戳超出 ±5 分钟允许偏差' };
    }
    if (!this.verifyPlatformSignature(headers, rawBody, nowEpochMs, false)) {
      return { ok: false, status: 401, message: '微信平台签名验签失败' };
    }

    let outer: { resource?: { ciphertext?: string; nonce?: string; associated_data?: string } };
    try {
      outer = JSON.parse(rawBody) as typeof outer;
    } catch {
      return { ok: false, status: 400, message: '回调 JSON 解析失败' };
    }
    const resource = outer.resource;
    if (!resource?.ciphertext || !resource.nonce) {
      return { ok: false, status: 400, message: '回调缺少加密 resource' };
    }

    let plainText: string;
    try {
      const raw = Buffer.from(resource.ciphertext, 'base64');
      const authTag = raw.subarray(raw.length - 16);
      const cipherText = raw.subarray(0, raw.length - 16);
      const decipher = crypto.createDecipheriv('aes-256-gcm', this.apiV3KeyBuf, Buffer.from(resource.nonce, 'utf8'));
      decipher.setAuthTag(authTag);
      decipher.setAAD(Buffer.from(resource.associated_data ?? '', 'utf8'));
      plainText = Buffer.concat([decipher.update(cipherText), decipher.final()]).toString('utf8');
    } catch {
      return { ok: false, status: 400, message: 'APIv3 密钥解密失败或密文被篡改' };
    }

    let decoded: Record<string, unknown>;
    try {
      decoded = JSON.parse(plainText) as Record<string, unknown>;
    } catch {
      return { ok: false, status: 400, message: '解密明文非合法 JSON' };
    }

    if (decoded.appid !== this.appId || decoded.mchid !== this.mchid) {
      return { ok: false, status: 400, message: '回调 appid 或 mchid 与商户配置不一致' };
    }
    const amountObj = decoded.amount as { total?: unknown } | undefined;
    if (typeof amountObj?.total !== 'number' || !Number.isInteger(amountObj.total)) {
      return { ok: false, status: 400, message: '回调缺少有效支付金额' };
    }
    const outTradeNo = typeof decoded.out_trade_no === 'string' ? decoded.out_trade_no : '';
    if (!outTradeNo) {
      return { ok: false, status: 400, message: '回调缺少 out_trade_no' };
    }

    return {
      ok: true,
      data: {
        appid: this.appId,
        mchid: this.mchid,
        outTradeNo,
        transactionId: typeof decoded.transaction_id === 'string' ? decoded.transaction_id : '',
        tradeState: typeof decoded.trade_state === 'string' ? decoded.trade_state : '',
        ...(typeof decoded.success_time === 'string' ? { successTime: decoded.success_time } : {}),
        amountFen: amountObj.total,
      },
    };
  }
}
