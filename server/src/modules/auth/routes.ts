import { Hono } from 'hono';
import type postgres from 'postgres';
import type { SmsSender } from './sms';
import { ConsoleSmsSender, issueSmsCode, consumeSmsCode, PHONE_RE } from './sms';
import type { WechatAuthClient } from './wechat';
import { WechatExchangeError } from './wechat';
import { issueTokenPair, DEFAULT_DEV_JWT_SECRET } from './tokens';
import {
  findOrCreateSmsUser,
  findOrCreateWechatUser,
  toAuthUserDto,
  type UserRow,
} from './service';
import { logger } from '../../logger';

export interface AuthRouteOptions {
  sql: postgres.Sql;
  smsSender?: SmsSender;
  wechatClient?: WechatAuthClient | null;
  now?: () => number;
  jwtSecret?: string;
  /** 非生产返回 debugCode 便于联调/测试；默认 NODE_ENV !== 'production' 或 SMS_EXPOSE_CODE_IN_DEV=true */
  exposeSmsCodeInDev?: boolean;
}

export function createAuthRoutes(options: AuthRouteOptions): Hono {
  const routes = new Hono();
  const sql = options.sql;
  const now = options.now ?? (() => Date.now());
  const smsSender = options.smsSender ?? new ConsoleSmsSender();
  const jwtSecret = options.jwtSecret ?? process.env.JWT_SECRET ?? DEFAULT_DEV_JWT_SECRET;
  const exposeDebugCode =
    options.exposeSmsCodeInDev ??
    (process.env.SMS_EXPOSE_CODE_IN_DEV === 'true' ||
      process.env.NODE_ENV !== 'production');

  routes.post('/sms/send', async (c) => {
    const raw = (await c.req.json().catch(() => null)) as { phone?: unknown } | null;
    const phone = typeof raw?.phone === 'string' ? raw.phone.trim() : '';
    const result = await issueSmsCode(sql, phone, now(), smsSender);
    if (result.kind === 'invalid_phone') {
      return c.json({ error: '请输入有效的 11 位大陆手机号', field: 'phone' }, 400);
    }
    if (result.kind === 'rate_limited') {
      const message =
        result.reason === 'interval'
          ? '发送太频繁，请稍后再试'
          : '今日验证码发送次数已达上限，请明天再试';
      return c.json(
        { error: message, message, resendAfter: result.resendAfter },
        429,
      );
    }
    return c.json({
      ok: true,
      expiresIn: result.expiresIn,
      resendAfter: result.resendAfter,
      ...(exposeDebugCode ? { debugCode: result.code } : {}),
    });
  });

  routes.post('/sms/login', async (c) => {
    const raw = (await c.req.json().catch(() => null)) as {
      phone?: unknown;
      code?: unknown;
    } | null;
    const phone = typeof raw?.phone === 'string' ? raw.phone.trim() : '';
    const code = typeof raw?.code === 'string' ? raw.code.trim() : '';
    if (!PHONE_RE.test(phone)) {
      return c.json({ error: '手机号格式不正确', field: 'phone' }, 400);
    }
    if (!/^\d{6}$/.test(code)) {
      return c.json({ error: '请输入 6 位数字验证码', field: 'code' }, 400);
    }

    const outcome = await sql.begin(async (tx) => {
      await tx`SELECT pg_advisory_xact_lock(hashtext(${`sms_login:${phone}`}))`;
      const verified = await consumeSmsCode(tx, phone, code, now());
      if (verified.kind !== 'ok') return { ok: false as const };
      const { user, entitlement } = await findOrCreateSmsUser(tx, phone);
      return { ok: true as const, user, entitlement };
    });

    if (!outcome.ok) {
      return c.json({ error: '验证码错误或已过期' }, 400);
    }

    const userId = Number(outcome.user.id);
    const tokens = await issueTokenPair(jwtSecret, userId, now());
    logger.info({ userId, method: 'sms' }, 'auth_login_success');
    return c.json({
      ...tokens,
      user: toAuthUserDto(outcome.user),
      entitlement: outcome.entitlement,
    });
  });

  routes.post('/wechat', async (c) => {
    const raw = (await c.req.json().catch(() => null)) as { code?: unknown } | null;
    const code = typeof raw?.code === 'string' ? raw.code.trim() : '';
    if (!code) {
      return c.json({ error: '微信授权 code 不能为空', field: 'code' }, 400);
    }
    const client = options.wechatClient;
    if (!client) {
      return c.json({ error: '微信登录暂未配置' }, 503);
    }

    try {
      const openid = await client.exchangeCode(code);
      const { user, entitlement } = await findOrCreateWechatUser(sql, openid);
      const tokens = await issueTokenPair(jwtSecret, Number(user.id), now());
      logger.info({ userId: Number(user.id), method: 'wechat' }, 'auth_login_success');
      return c.json({
        ...tokens,
        user: toAuthUserDto(user as UserRow),
        entitlement,
      });
    } catch (err) {
      if (err instanceof WechatExchangeError) {
        return c.json({ error: '微信授权失败，请重试' }, 400);
      }
      throw err;
    }
  });

  return routes;
}
