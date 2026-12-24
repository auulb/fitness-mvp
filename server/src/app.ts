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
import { createWorkoutSyncRoutes } from './modules/workout/routes';
import { createClock, type Clock } from './modules/billing/clock';
import type { PaymentGateway } from './modules/billing/gateway';
import {
  createOrderProtectedRoutes,
  createPublicCallbackRoutes,
  createSandboxDevRoutes,
} from './modules/billing/routes';
import { OrderService } from './modules/billing/service';
import type { PaymentChannel } from './modules/billing/types';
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
  /** T05：注入时钟（默认系统时钟；未传时回退复用 T04 的 options.now） */
  clock?: Clock;
  /** T05：测试或自定义单网关；T06 也可通过 paymentGateways 按渠道注入微信/支付宝网关 */
  paymentGateway?: PaymentGateway;
  /** T06 扩展点：按 WECHAT / ALIPAY 分发真实支付网关 */
  paymentGateways?: Partial<Record<PaymentChannel, PaymentGateway>>;
  /** 沙箱支付开关：默认非 production 开启，production 关闭（除非显式 true） */
  enableSandboxPay?: boolean;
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

  // T05：沙箱支付开关（非 production 默认 true；NODE_ENV=production 默认 false 除非显式 true）
  const enableSandboxPay =
    options.enableSandboxPay ??
    (process.env.ENABLE_SANDBOX_PAY !== undefined
      ? process.env.ENABLE_SANDBOX_PAY === 'true'
      : process.env.NODE_ENV !== 'production');

  const clock = options.clock ?? createClock(options.now);
  const orderService = new OrderService({
    sql,
    clock,
    paymentGateway: options.paymentGateway,
    paymentGateways: options.paymentGateways,
    sandboxEnabled: enableSandboxPay,
  });

  // 公开回调与沙箱 dev 路由必须挂在 JWT protectedV1 之前，确保绝不套入 JWT 中间件
  if (enableSandboxPay) {
    app.route(
      '/api/v1/callbacks',
      createPublicCallbackRoutes({ sql, orderService, clock, enableSandboxPay }),
    );
    app.route(
      '/api/v1/sandbox',
      createSandboxDevRoutes({ sql, clock }),
    );
  }

  // 按精确前缀分别挂载 JWT 保护的子路由，避免 /api/v1/* 通配中间件误伤 /callbacks/* 公开接口
  const authMiddleware = createAuthMiddleware({ sql, jwtSecret });
  const meGroup = new Hono<{ Variables: AuthVariables }>();
  meGroup.use('*', authMiddleware);
  meGroup.get('/entitlement', async (c) => {
    const entitlement = await orderService.getEntitlementWithCompensation(c.get('userId'));
    return c.json(entitlement);
  });
  app.route('/api/v1/me', meGroup);

  const workoutGroup = new Hono<{ Variables: AuthVariables }>();
  workoutGroup.use('*', authMiddleware);
  workoutGroup.route('/', createWorkoutSyncRoutes(sql));
  app.route('/api/v1/workout-records', workoutGroup);

  const ordersGroup = new Hono<{ Variables: AuthVariables }>();
  ordersGroup.use('*', authMiddleware);
  ordersGroup.route(
    '/',
    createOrderProtectedRoutes({ orderService, enableSandboxPay }),
  );
  app.route('/api/v1/orders', ordersGroup);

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
