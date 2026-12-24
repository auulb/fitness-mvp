import { readFileSync } from 'node:fs';
import crypto from 'node:crypto';
import { logger } from '../../logger';

/** 私钥/公钥 env 读取：支持 PEM 字符串（含 \n 转义）或 _PATH 文件路径。 */
export function readSecretFromEnv(
  env: NodeJS.ProcessEnv,
  valueKey: string,
  pathKey: string,
): string | undefined {
  const raw = env[valueKey]?.trim();
  if (raw) {
    return raw.includes('\\n') && !raw.includes('\n') ? raw.replace(/\\n/g, '\n') : raw;
  }
  const filePath = env[pathKey]?.trim();
  if (filePath) {
    const content = readFileSync(filePath, 'utf8').trim();
    return content || undefined;
  }
  return undefined;
}

/** 支付宝等平台控制台导出的公钥常为裸 base64（无 PEM 头尾），此处补齐标准 SPKI PEM。 */
export function normalizePublicKeyPem(raw: string): string {
  const trimmed = raw.trim();
  if (trimmed.includes('-----BEGIN')) return trimmed;
  const compact = trimmed.replace(/\s+/g, '');
  const lines = compact.match(/.{1,64}/g) ?? [];
  return `-----BEGIN PUBLIC KEY-----\n${lines.join('\n')}\n-----END PUBLIC KEY-----\n`;
}

export function normalizePrivateKeyPem(raw: string): string {
  const trimmed = raw.trim();
  if (trimmed.includes('-----BEGIN')) return trimmed;
  const compact = trimmed.replace(/\s+/g, '');
  const lines = compact.match(/.{1,64}/g) ?? [];
  return `-----BEGIN PRIVATE KEY-----\n${lines.join('\n')}\n-----END PRIVATE KEY-----\n`;
}

/** 从微信支付平台证书 PEM（X.509）提取公钥 PEM，便于平台证书模式配置。 */
export function extractPublicKeyFromCertPem(certPem: string): string {
  const cert = new crypto.X509Certificate(certPem);
  return cert.publicKey.export({ type: 'spki', format: 'pem' }).toString();
}

export interface PaymentAlertEvent {
  channel: 'WECHAT' | 'ALIPAY';
  reason: string;
  outTradeNo?: string;
  detail?: string;
}

export type PaymentAlertHook = (event: PaymentAlertEvent) => void | Promise<void>;

/** 支付异常告警通知器：打 ERROR 日志 + 调用注入 hook + 可选企微/自定义 webhook POST（失败静默不影响回调应答）。 */
export function createPaymentAlertNotifier(options: {
  fetchImpl?: typeof fetch;
  webhookUrl?: string;
  alertHook?: PaymentAlertHook;
}): (event: PaymentAlertEvent) => void {
  const doFetch = options.fetchImpl ?? ((input: Parameters<typeof fetch>[0], init?: Parameters<typeof fetch>[1]) => fetch(input, init));
  return (event) => {
    logger.error(
      { channel: event.channel, outTradeNo: event.outTradeNo, reason: event.reason, detail: event.detail },
      'payment_alert',
    );
    if (options.alertHook) {
      Promise.resolve()
        .then(() => options.alertHook!(event))
        .catch((err) => logger.error({ err }, 'payment_alert_hook_failed'));
    }
    if (options.webhookUrl) {
      // 企微机器人兼容 markdown/text；通用 JSON 同时包含 msgtype 与业务字段，接收方可自行解析
      void doFetch(options.webhookUrl, {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({
          msgtype: 'text',
          text: { content: `支付安全告警 [${event.channel}] ${event.reason} outTradeNo=${event.outTradeNo ?? '-'}` },
          ...event,
        }),
      }).catch((err) => logger.error({ err }, 'payment_alert_webhook_failed'));
    }
  };
}
