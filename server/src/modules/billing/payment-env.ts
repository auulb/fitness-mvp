import { AlipayPaymentGateway, type AlipayGatewayConfig } from './alipay-gateway';
import { WechatPaymentGateway, type WechatGatewayConfig } from './wechat-gateway';
import { extractPublicKeyFromCertPem, readSecretFromEnv } from './payment-config';
import type { PaymentGateway } from './gateway';
import type { PaymentChannel } from './types';
import type { Clock } from './clock';

/** 环境变量齐全时构造微信支付配置，否则返回 null（由调用方决定回退沙箱）。 */
export function loadWechatGatewayConfig(env: NodeJS.ProcessEnv = process.env, clock?: Clock): WechatGatewayConfig | null {
  const appId = env.WECHAT_APP_ID?.trim();
  const mchid = env.WECHAT_MCH_ID?.trim();
  const serialNo = env.WECHAT_MCH_SERIAL_NO?.trim();
  const privateKey = readSecretFromEnv(env, 'WECHAT_PRIVATE_KEY', 'WECHAT_PRIVATE_KEY_PATH');
  const apiV3Key = env.WECHAT_APIV3_KEY?.trim();
  const notifyUrl = env.WECHAT_NOTIFY_URL?.trim();
  const platformPublicKeyRaw = readSecretFromEnv(env, 'WECHAT_PLATFORM_PUBLIC_KEY', 'WECHAT_PLATFORM_PUBLIC_KEY_PATH');
  const platformCertPem = readSecretFromEnv(env, 'WECHAT_PLATFORM_CERT', 'WECHAT_PLATFORM_CERT_PATH');
  const platformPublicKey = platformPublicKeyRaw ?? (platformCertPem ? extractPublicKeyFromCertPem(platformCertPem) : undefined);
  if (!appId || !mchid || !serialNo || !privateKey || !apiV3Key || !notifyUrl || !platformPublicKey) return null;
  if (Buffer.byteLength(apiV3Key, 'utf8') !== 32) return null;
  return { appId, mchid, serialNo, privateKey, platformPublicKey, apiV3Key, notifyUrl, ...(clock ? { clock } : {}) };
}

/** 环境变量齐全时构造支付宝网关配置，否则返回 null。 */
export function loadAlipayGatewayConfig(env: NodeJS.ProcessEnv = process.env, clock?: Clock): AlipayGatewayConfig | null {
  const appId = env.ALIPAY_APP_ID?.trim();
  const privateKey = readSecretFromEnv(env, 'ALIPAY_PRIVATE_KEY', 'ALIPAY_PRIVATE_KEY_PATH');
  const alipayPublicKey = readSecretFromEnv(env, 'ALIPAY_PUBLIC_KEY', 'ALIPAY_PUBLIC_KEY_PATH');
  const notifyUrl = env.ALIPAY_NOTIFY_URL?.trim();
  const sellerId = env.ALIPAY_SELLER_ID?.trim();
  const gatewayUrl = env.ALIPAY_GATEWAY_URL?.trim() || undefined;
  if (!appId || !privateKey || !alipayPublicKey || !notifyUrl || !sellerId) return null;
  return {
    appId,
    privateKey,
    alipayPublicKey,
    notifyUrl,
    sellerId,
    ...(gatewayUrl ? { gatewayUrl } : {}),
    ...(clock ? { clock } : {}),
  };
}

/** 按 env 自动装配真实支付网关（私钥/公钥支持 PEM 字符串或 _PATH 文件路径）。 */
export function buildPaymentGatewaysFromEnv(options: {
  env?: NodeJS.ProcessEnv;
  clock?: Clock;
  fetchImpl?: typeof fetch;
} = {}): Partial<Record<PaymentChannel, PaymentGateway>> {
  const env = options.env ?? process.env;
  const alertWebhookUrl = env.PAYMENT_ALERT_WEBHOOK_URL?.trim() || undefined;
  const gateways: Partial<Record<PaymentChannel, PaymentGateway>> = {};

  const wxCfg = loadWechatGatewayConfig(env, options.clock);
  if (wxCfg) {
    gateways.WECHAT = new WechatPaymentGateway({
      ...wxCfg,
      ...(options.fetchImpl ? { fetchImpl: options.fetchImpl } : {}),
      ...(alertWebhookUrl ? { alertWebhookUrl } : {}),
    });
  }
  const aliCfg = loadAlipayGatewayConfig(env, options.clock);
  if (aliCfg) {
    gateways.ALIPAY = new AlipayPaymentGateway({
      ...aliCfg,
      ...(options.fetchImpl ? { fetchImpl: options.fetchImpl } : {}),
      ...(alertWebhookUrl ? { alertWebhookUrl } : {}),
    });
  }
  return gateways;
}
