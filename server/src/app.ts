import { Hono } from 'hono';
import type postgres from 'postgres';
import { config } from './config';
import { createSqlClient } from './db';
import { logger } from './logger';
import { listBillingProducts } from './modules/billing/products';
import { createEnterpriseRoutes } from './modules/enterprise/routes';
import { createEnterpriseDeliveryService } from './modules/enterprise/deliveries';
import { createAuthRoutes } from './modules/auth/routes';
import { createAuthMiddleware, type AuthVariables } from './modules/auth/middleware';
import { getUserEntitlement } from './modules/auth/service';
import { createWorkoutSyncRoutes } from './modules/workout/routes';
import { MockWechatAuthClient, HttpWechatAuthClient, type WechatAuthClient } from './modules/auth/wechat';
import type { SmsSender } from './modules/auth/sms';
import { DEFAULT_DEV_JWT_SECRET } from './modules/auth/tokens';

export interface CreateAppOptions {
  databaseUrl?: string;
  sql?: postgres.Sql;
  wecomWebhookUrl?: string;
  startRetryWorker?: boolean;
  captchaEnabled?: boolean;
  verifyCaptcha?: (
    token: string | undefined,
    clientIp: string,
  ) => Promise<boolean> | boolean;
  /** T04：可注入时钟（epoch ms），默认 Date.now */
  now?: () => number;
  /** T04：短信发送通道，默认 ConsoleSmsSender */
  smsSender?: SmsSender;
  /** T04：微信 code->openid 客户端；显式传 null 表示关闭 */
  wechatClient?: WechatAuthClient | null;
  /** T04：开启后使用确定性 mock openid 映射（生产 index.ts 默认 false） */
  devAuthMock?: boolean;
  jwtSecret?: string;
  exposeSmsCodeInDev?: boolean;
}

export function createApp(options: CreateAppOptions = {}) {
  const app = new Hono();
  const sql = options.sql ?? createSqlClient(options.databaseUrl ?? config.DATABASE_URL);

  app.use('*', async (c, next) => {
    const start = Date.now();
    await next();
    logger.info(
      { method: c.req.method, path: c.req.path, status: c.res.status, durationMs: Date.now() - start },
      'http_request',
    );
  });

  app.get('/healthz', (c) => c.json({ status: 'ok' }));

  // 公开接口（规格 9.3：Token/无均可访问），价格必须以后端返回为准
  app.get('/api/v1/billing/products', (c) => c.json(listBillingProducts()));

  // 企业咨询留资公开接口（规格 9.3：无鉴权、限流）
  const deliveryService = createEnterpriseDeliveryService({
    sql,
    webhookUrl: options.wecomWebhookUrl ?? process.env.WECOM_WEBHOOK_URL ?? '',
  });
  app.route(
    '/api/v1/enterprise',
    createEnterpriseRoutes(options, sql, deliveryService),
  );

  // T04：双通道登录（前缀 /api/v1，规格 9.3）
  const jwtSecret = options.jwtSecret ?? process.env.JWT_SECRET ?? DEFAULT_DEV_JWT_SECRET;
  const devAuthMock = options.devAuthMock ?? process.env.DEV_AUTH_MOCK === 'true';
  const wechatClient =
    options.wechatClient !== undefined
      ? options.wechatClient
      : devAuthMock
        ? new MockWechatAuthClient()
        : process.env.WECHAT_APP_ID && process.env.WECHAT_APP_SECRET
          ? new HttpWechatAuthClient(process.env.WECHAT_APP_ID, process.env.WECHAT_APP_SECRET)
          : null;

  app.route(
    '/api/v1/auth',
    createAuthRoutes({
      sql,
      smsSender: options.smsSender,
      wechatClient,
      now: options.now,
      jwtSecret,
      exposeSmsCodeInDev: options.exposeSmsCodeInDev,
    }),
  );

  // T04：Bearer JWT 保护的接口（T05 订单接口可复用 createAuthMiddleware 与 c.get('userId')）
  const authMiddleware = createAuthMiddleware({ sql, jwtSecret });
  const protectedV1 = new Hono<{ Variables: AuthVariables }>();
  protectedV1.use('*', authMiddleware);
  protectedV1.get('/me/entitlement', async (c) => {
    const entitlement = await getUserEntitlement(sql, c.get('userId'));
    return c.json(entitlement);
  });
  protectedV1.route('/workout-records', createWorkoutSyncRoutes(sql));
  app.route('/api/v1', protectedV1);

  if (options.startRetryWorker) {
    const timer = setInterval(() => {
      deliveryService.processDueDeliveries().catch((err) => {
        logger.error({ err }, 'enterprise_delivery_poll_failed');
      });
    }, 10_000);
    timer.unref();
  }

  app.onError((err, c) => {
    logger.error({ err, path: c.req.path }, 'unhandled_error');
    return c.json({ error: '服务器内部错误' }, 500);
  });

  return app;
}
