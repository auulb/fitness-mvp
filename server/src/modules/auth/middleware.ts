import type { MiddlewareHandler } from 'hono';
import { verify } from 'hono/jwt';
import type postgres from 'postgres';
import { DEFAULT_DEV_JWT_SECRET } from './tokens';

export interface AuthVariables {
  userId: number;
}

export interface AuthMiddlewareOptions {
  sql: postgres.Sql;
  jwtSecret?: string;
}

/**
 * Bearer JWT 鉴权中间件：验签 + exp + type=access，并确认 users 行仍存在。
 * 通过后当前登录用户 ID 通过 `c.get('userId')` 读取（类型见 AuthVariables）。
 */
export function createAuthMiddleware(
  options: AuthMiddlewareOptions,
): MiddlewareHandler<{ Variables: AuthVariables }> {
  const secret = options.jwtSecret ?? process.env.JWT_SECRET ?? DEFAULT_DEV_JWT_SECRET;

  return async (c, next) => {
    const header = c.req.header('authorization') ?? '';
    const match = /^Bearer\s+(.+)$/i.exec(header.trim());
    if (!match) {
      return c.json({ error: '未登录或登录已过期' }, 401);
    }
    try {
      const payload = await verify(match[1]!, secret, 'HS256');
      if (payload.type !== 'access' || !payload.sub) {
        return c.json({ error: '未登录或登录已过期' }, 401);
      }
      const userId = Number(payload.sub);
      if (!Number.isInteger(userId) || userId <= 0) {
        return c.json({ error: '未登录或登录已过期' }, 401);
      }
      const rows = await options.sql<{ id: string }[]>`
        SELECT id FROM users WHERE id = ${userId} AND deactivated_at IS NULL LIMIT 1
      `;
      if (rows.length === 0) {
        return c.json({ error: '账号不存在或已注销' }, 401);
      }
      c.set('userId', userId);
      await next();
    } catch {
      return c.json({ error: '未登录或登录已过期' }, 401);
    }
  };
}
