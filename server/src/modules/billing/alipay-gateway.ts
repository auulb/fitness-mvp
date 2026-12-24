import crypto from 'node:crypto';
import type { Clock } from './clock';
import type { CreateOrderResult, PaymentGateway, QueryOrderResult } from './gateway';
import type { BillingProduct } from './products';
import type { OrderRow } from './types';
import {
  normalizePrivateKeyPem,
  normalizePublicKeyPem,
  type PaymentAlertHook,
} from './payment-config';

export interface AlipayGatewayConfig {
  appId: string;
  privateKey: string;
  alipayPublicKey: string;
  notifyUrl: string;
  sellerId?: string;
  gatewayUrl?: string;
  fetchImpl?: typeof fetch;
  clock?: Clock;
  verifyResponseSign?: boolean;
  alertWebhookUrl?: string;
  alertHook?: PaymentAlertHook;
}

export interface AlipayNotifyData {
  outTradeNo: string;
  tradeNo: string;
  tradeStatus: string;
  amountFen: number;
  appId: string;
  sellerId?: string;
}

export type AlipayCallbackVerifyResult =
  | { ok: true; data: AlipayNotifyData }
  | { ok: false; message: string };

export interface AlipayCallbackVerifier {
  verifyCallback(params: Record<string, string>): AlipayCallbackVerifyResult;
}

/** 字符串精确元转分：仅接受非负整数元或最多两位小数，拒绝 25.005、科学计数、负数、NaN。 */
export function parseYuanToFen(yuan: string): number | null {
  if (typeof yuan !== 'string') return null;
  const m = /^(\d+)(?:\.(\d{1,2}))?$/.exec(yuan.trim());
  if (!m) return null;
  const yuanPart = Number(m[1]);
  const frac = (m[2] ?? '').padEnd(2, '0');
  const fenPart = Number(frac || '0');
  const total = yuanPart * 100 + fenPart;
  if (!Number.isSafeInteger(total) || total <= 0) return null;
  return total;
}

/** 解析 application/x-www-form-urlencoded 原始报文，保留原始编码细节（+ 转空格、按首个 = 切分）。 */
export function parseAlipayFormBody(rawBody: string): Record<string, string> {
  const out: Record<string, string> = {};
  if (!rawBody) return out;
  for (const pair of rawBody.split('&')) {
    if (!pair) continue;
    const idx = pair.indexOf('=');
    const rawKey = idx >= 0 ? pair.slice(0, idx) : pair;
    const rawVal = idx >= 0 ? pair.slice(idx + 1) : '';
    try {
      const key = decodeURIComponent(rawKey.replace(/\+/g, ' '));
      const value = decodeURIComponent(rawVal.replace(/\+/g, ' '));
      out[key] = value;
    } catch {
      // 忽略非法编码片段，后续验签自然失败
    }
  }
  return out;
}

function formatAlipayTimestamp(epochMs: number): string {
  // 支付宝时间戳统一使用东八区北京时间
  const d = new Date(epochMs + 8 * 60 * 60 * 1000);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())} ${pad(d.getUTCHours())}:${pad(d.getUTCMinutes())}:${pad(d.getUTCSeconds())}`;
}

/** 支付宝签名内容：剔除 sign/sign_type 与空值参数后按 key ASCII 升序拼 k=v。 */
function buildSignContent(params: Record<string, string>, excludeSignType: boolean): string {
  return Object.keys(params)
    .filter((k) => params[k] !== undefined && params[k] !== '')
    .filter((k) => k !== 'sign' && (!excludeSignType ? true : k !== 'sign_type'))
    .sort()
    .map((k) => `${k}=${params[k]}`)
    .join('&');
}

function formUrlEncode(params: Record<string, string>): string {
  return Object.entries(params)
    .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`)
    .join('&');
}

export class AlipayPaymentGateway implements PaymentGateway, AlipayCallbackVerifier {
  private readonly appId: string;
  private readonly privateKey: crypto.KeyObject;
  private readonly alipayPublicKey: crypto.KeyObject;
  private readonly sellerId?: string;
  private readonly notifyUrl: string;
  private readonly gatewayUrl: string;
  private readonly fetchImpl: typeof fetch;
  private readonly clock?: Clock;
  private readonly verifyResponseSign: boolean;
  readonly alertHook?: PaymentAlertHook;

  constructor(config: AlipayGatewayConfig, fetchImpl?: typeof fetch) {
    this.appId = config.appId;
    this.privateKey = crypto.createPrivateKey(normalizePrivateKeyPem(config.privateKey));
    this.alipayPublicKey = crypto.createPublicKey(normalizePublicKeyPem(config.alipayPublicKey));
    this.notifyUrl = config.notifyUrl;
    if (config.sellerId) this.sellerId = config.sellerId;
    this.gatewayUrl = config.gatewayUrl ?? 'https://openapi.alipay.com/gateway.do';
    this.fetchImpl =
      fetchImpl ??
      config.fetchImpl ??
      ((input: Parameters<typeof fetch>[0], init?: Parameters<typeof fetch>[1]) => fetch(input, init));
    this.clock = config.clock;
    this.verifyResponseSign = config.verifyResponseSign ?? true;
    if (config.alertHook) this.alertHook = config.alertHook;
  }

  private nowMs(): number {
    return this.clock ? this.clock.nowEpochMs() : Date.now();
  }

  private signedParams(
    method: string,
    bizContent: Record<string, unknown>,
    withNotifyUrl: boolean,
  ): Record<string, string> {
    const base: Record<string, string> = {
      app_id: this.appId,
      method,
      format: 'JSON',
      charset: 'utf-8',
      sign_type: 'RSA2',
      timestamp: formatAlipayTimestamp(this.nowMs()),
      version: '1.0',
      biz_content: JSON.stringify(bizContent),
    };
    if (withNotifyUrl && this.notifyUrl) {
      base.notify_url = this.notifyUrl;
    }
    const content = buildSignContent(base, false);
    const sign = crypto.sign('RSA-SHA256', Buffer.from(content, 'utf8'), this.privateKey).toString('base64');
    return { ...base, sign };
  }

  async createOrder(order: OrderRow, product: BillingProduct): Promise<CreateOrderResult> {
    const params = this.signedParams(
      'alipay.trade.app.pay',
      {
        subject: `${product.tier === 'MAX' ? 'Max' : 'Pro'} ${product.durationDays === 30 ? '月卡' : '年卡'}`,
        out_trade_no: order.out_trade_no,
        total_amount: (Number(order.amount_fen) / 100).toFixed(2),
        product_code: 'QUICK_MSECURITY_PAY',
        timeout_express: '2h',
      },
      true,
    );
    return {
      payParams: {
        orderString: formUrlEncode(params),
      },
    };
  }

  /** 从网关原始响应文本中提取指定 key 的 JSON 子串（用于按支付宝规则验签未转义子串）。 */
  private extractRawJsonValue(rawText: string, key: string): string | null {
    const token = `"${key}"`;
    const keyIdx = rawText.indexOf(token);
    if (keyIdx < 0) return null;
    let i = keyIdx + token.length;
    while (i < rawText.length && /\s/.test(rawText[i]!)) i += 1;
    if (rawText[i] !== ':') return null;
    i += 1;
    while (i < rawText.length && /\s/.test(rawText[i]!)) i += 1;
    const start = i;
    if (rawText[i] !== '{') return null;
    let depth = 0;
    let inStr = false;
    let escaped = false;
    for (; i < rawText.length; i += 1) {
      const ch = rawText[i]!;
      if (inStr) {
        if (escaped) escaped = false;
        else if (ch === '\\') escaped = true;
        else if (ch === '"') inStr = false;
        continue;
      }
      if (ch === '"') inStr = true;
      else if (ch === '{') depth += 1;
      else if (ch === '}') {
        depth -= 1;
        if (depth === 0) return rawText.slice(start, i + 1);
      }
    }
    return null;
  }

  private async callGateway<T extends Record<string, unknown>>(
    method: string,
    bizContent: Record<string, unknown>,
    responseKey: string,
  ): Promise<T> {
    const params = this.signedParams(method, bizContent, false);
    const res = await this.fetchImpl(this.gatewayUrl, {
      method: 'POST',
      headers: { 'content-type': 'application/x-www-form-urlencoded; charset=utf-8' },
      body: formUrlEncode(params),
    });
    const rawText = await res.text();
    if (!res.ok) {
      throw new Error(`支付宝网关 HTTP ${res.status}: ${rawText.slice(0, 200)}`);
    }
    const outer = JSON.parse(rawText) as Record<string, unknown>;
    const sign = typeof outer.sign === 'string' ? outer.sign : undefined;
    if (this.verifyResponseSign || method === 'alipay.trade.query') {
      if (!sign) throw new Error('支付宝网关响应缺少 sign');
      const rawNode = this.extractRawJsonValue(rawText, responseKey);
      if (!rawNode || !crypto.verify('RSA-SHA256', Buffer.from(rawNode, 'utf8'), this.alipayPublicKey, Buffer.from(sign, 'base64'))) {
        throw new Error('支付宝网关响应验签失败');
      }
    }
    const node = outer[responseKey];
    const parsed = typeof node === 'string' ? (JSON.parse(node) as T) : (node as T | undefined);
    if (!parsed || typeof parsed !== 'object') {
      throw new Error(`支付宝网关响应缺少 ${responseKey}`);
    }
    if (parsed.code !== '10000') {
      const detail = String(parsed.sub_msg ?? parsed.msg ?? '未知错误');
      const err = new Error(`支付宝接口错误(${String(parsed.code)}): ${detail}`) as Error & { subCode?: string };
      err.subCode = typeof parsed.sub_code === 'string' ? parsed.sub_code : undefined;
      throw err;
    }
    return parsed;
  }

  async queryOrder(outTradeNo: string): Promise<QueryOrderResult> {
    const resp = await this.callGateway<{
      code: string;
      trade_status?: string;
      trade_no?: string;
      total_amount?: string;
    }>('alipay.trade.query', { out_trade_no: outTradeNo }, 'alipay_trade_query_response');

    if (resp.trade_status === 'TRADE_SUCCESS' || resp.trade_status === 'TRADE_FINISHED') {
      const paidAmountFen = resp.total_amount !== undefined ? parseYuanToFen(resp.total_amount) : null;
      return {
        status: 'SUCCESS',
        transactionId: resp.trade_no,
        ...(paidAmountFen !== null && paidAmountFen !== undefined ? { paidAmountFen } : {}),
      };
    }
    if (resp.trade_status === 'TRADE_CLOSED') {
      return { status: 'CLOSED' };
    }
    // WAIT_BUYER_PAY 及其他非终态一律映射 NOTPAY（绝不关单未知状态）
    return { status: 'NOTPAY' };
  }

  async closeOrder(outTradeNo: string): Promise<void> {
    await this.callGateway('alipay.trade.close', { out_trade_no: outTradeNo }, 'alipay_trade_close_response');
  }

  /** RSA2 回调验签 + app_id / seller_id / total_amount 格式校验（trade_status 与订单金额由回调路由核对）。 */
  verifyCallback(params: Record<string, string>): AlipayCallbackVerifyResult {
    const sign = params.sign;
    if (!sign) return { ok: false, message: '缺少 sign 参数' };
    // 验签排除 sign、sign_type 与解码后值为空字符串的参数（与支付宝官方验签规则一致）
    const content = Object.keys(params)
      .filter((k) => k !== 'sign' && k !== 'sign_type' && params[k] !== undefined && params[k] !== '')
      .sort()
      .map((k) => `${k}=${params[k]}`)
      .join('&');
    let verified = false;
    try {
      verified = crypto.verify(
        'RSA-SHA256',
        Buffer.from(content, 'utf8'),
        this.alipayPublicKey,
        Buffer.from(sign, 'base64'),
      );
    } catch {
      verified = false;
    }
    if (!verified) return { ok: false, message: 'RSA2 验签失败' };

    if (params.app_id !== this.appId) {
      return { ok: false, message: 'app_id 与当前应用不一致' };
    }
    if (!this.sellerId || params.seller_id !== this.sellerId) {
      return { ok: false, message: 'seller_id 与当前商户不一致或缺失' };
    }
    const outTradeNo = params.out_trade_no?.trim();
    if (!outTradeNo) return { ok: false, message: '缺少 out_trade_no' };
    const amountFen = parseYuanToFen(params.total_amount ?? '');
    if (amountFen === null) return { ok: false, message: 'total_amount 金额格式非法' };

    return {
      ok: true,
      data: {
        outTradeNo,
        tradeNo: params.trade_no ?? '',
        tradeStatus: params.trade_status ?? '',
        amountFen,
        appId: params.app_id,
        ...(params.seller_id !== undefined ? { sellerId: params.seller_id } : {}),
      },
    };
  }
}
