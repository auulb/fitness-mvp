import { DEFAULT_DEV_JWT_SECRET } from './modules/auth/tokens';

/**
 * 生产安全启动校验（fail-fast）：弱密钥、沙箱支付、dev mock 登录、dev 明文验证码一律拒绝启动。
 * 仅校验 NODE_ENV=production；非生产环境直接放行。
 */
export function assertProductionSecurity(env: NodeJS.ProcessEnv = process.env): void {
  if (env.NODE_ENV !== 'production') return;

  const jwt = env.JWT_SECRET?.trim() ?? '';
  const weakSecrets = new Set([
    DEFAULT_DEV_JWT_SECRET,
    'local-dev-only-jwt-secret-change-in-prod',
  ]);
  if (jwt.length < 32 || weakSecrets.has(jwt)) {
    throw new Error('生产安全校验失败：JWT_SECRET 必须配置强随机密钥（长度 ≥ 32 且非默认弱口令）');
  }
  if (env.ENABLE_SANDBOX_PAY === 'true') {
    throw new Error('生产安全校验失败：生产环境禁止开启 ENABLE_SANDBOX_PAY');
  }
  if (env.DEV_AUTH_MOCK === 'true') {
    throw new Error('生产安全校验失败：生产环境禁止开启 DEV_AUTH_MOCK');
  }
  if (env.SMS_EXPOSE_CODE_IN_DEV === 'true') {
    throw new Error('生产安全校验失败：生产环境禁止开启 SMS_EXPOSE_CODE_IN_DEV');
  }
}
