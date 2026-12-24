import { sign } from 'hono/jwt';

export const ACCESS_TOKEN_TTL_SECONDS = 7 * 24 * 60 * 60; // 7 天
export const REFRESH_TOKEN_TTL_SECONDS = 30 * 24 * 60 * 60; // 30 天
export const DEFAULT_DEV_JWT_SECRET = 'fitness-dev-jwt-secret-change-me';

export interface TokenPair {
  accessToken: string;
  refreshToken: string;
}

/** 非空密钥解析：避免 JWT_SECRET="" 空串绕过 ?? 默认值；production 下无有效密钥直接抛错。 */
export function resolveJwtSecret(explicit?: string, env: NodeJS.ProcessEnv = process.env): string {
  const explicitTrimmed = explicit?.trim() ?? '';
  if (explicitTrimmed.length > 0) return explicit!;
  const envSecret = env.JWT_SECRET?.trim() ?? '';
  if (envSecret.length > 0) return env.JWT_SECRET!;
  if (env.NODE_ENV === 'production') {
    throw new Error('生产环境缺少非空 JWT_SECRET，拒绝签发/校验 Token');
  }
  return DEFAULT_DEV_JWT_SECRET;
}

export async function issueTokenPair(
  jwtSecret: string,
  userId: number,
  nowMs: number,
): Promise<TokenPair> {
  // hono/jwt 的 verify 会以真实时钟校验 iat 不得超前，故不写 iat，exp 取注入时钟与真实时钟较大者起算
  const nowSec = Math.max(Math.floor(nowMs / 1000), Math.floor(Date.now() / 1000));
  const [accessToken, refreshToken] = await Promise.all([
    sign(
      { sub: String(userId), type: 'access', exp: nowSec + ACCESS_TOKEN_TTL_SECONDS },
      jwtSecret,
      'HS256',
    ),
    sign(
      { sub: String(userId), type: 'refresh', exp: nowSec + REFRESH_TOKEN_TTL_SECONDS },
      jwtSecret,
      'HS256',
    ),
  ]);
  return { accessToken, refreshToken };
}
