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
import { WechatPaymentGateway, type WechatCallbackVerifier } from './modules/billing/wechat-gateway';
import { AlipayPaymentGateway, type AlipayCallbackVerifier } from './modules/billing/alipay-gateway';
import type { PaymentAlertHook } from './modules/billing/payment-config';
import { buildPaymentGatewaysFromEnv } from './modules/billing/payment-env';
import {
  createOrderProtectedRoutes,
  createPublicCallbackRoutes,
  createSandboxDevRoutes,
} from './modules/billing/routes';
import { OrderService } from './modules/billing/service';
import type { PaymentChannel } from './modules/billing/types';
import { MockWechatAuthClient, HttpWechatAuthClient, type WechatAuthClient } from './modules/auth/wechat';
import { buildSmsSenderFromEnv, type SmsSender } from './modules/auth/sms';
import { resolveJwtSecret } from './modules/auth/tokens';

export interface CreateAppOptions {
  databaseUrl?: string;
  sql?: postgres.Sql;
  wecomWebhookUrl?: string;
  startRetryWorker?: boolean;
  captchaEnabled?: boolean;
  verifyCaptcha?: (
    token: string | undefined,
    clientIp: string,
    answer?: string,
  ) => Promise<boolean> | boolean;
  captchaSecret?: string;
  /** 是否信任 X-Forwarded-For / X-Real-IP（默认 true 兼容测试；index.ts 生产按 TRUST_PROXY 显式传入） */
  trustProxy?: boolean;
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
  /** T06：可选外部传入共享 OrderService（便于 index.ts 持有引用起每日对账定时器） */
  orderService?: OrderService;
  /** T06：覆盖支付环境变量来源（默认 process.env），测试可传自定义 env */
  paymentEnv?: NodeJS.ProcessEnv;
  /** T06：显式注入回调验签器（默认从解析出的 Wechat/Alipay 网关自动取得） */
  wechatCallbackVerifier?: WechatCallbackVerifier;
  alipayCallbackVerifier?: AlipayCallbackVerifier;
  paymentAlertWebhookUrl?: string;
  paymentAlertHook?: PaymentAlertHook;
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
  const jwtSecret = resolveJwtSecret(options.jwtSecret);
  const smsSender: SmsSender | null | undefined =
    options.smsSender !== undefined
      ? options.smsSender
      : (buildSmsSenderFromEnv() ?? (process.env.NODE_ENV === 'production' ? null : undefined));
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
      smsSender,
      wechatClient,
      now: options.now,
      jwtSecret,
      exposeSmsCodeInDev: options.exposeSmsCodeInDev,
      ...(options.trustProxy !== undefined ? { trustProxy: options.trustProxy } : {}),
    }),
  );

  // T05：沙箱支付开关（非 production 默认 true；NODE_ENV=production 默认 false 除非显式 true）
  const enableSandboxPay =
    options.enableSandboxPay ??
    (process.env.ENABLE_SANDBOX_PAY !== undefined
      ? process.env.ENABLE_SANDBOX_PAY === 'true'
      : process.env.NODE_ENV !== 'production');

  const clock = options.clock ?? createClock(options.now);
  // 环境变量具备真实微信/支付宝配置时自动构造真实网关；options.paymentGateways 显式注入优先于 env 自动装配
  const envGateways = buildPaymentGatewaysFromEnv({ env: options.paymentEnv ?? process.env, clock });
  const mergedGateways: Partial<Record<PaymentChannel, PaymentGateway>> = {
    ...(envGateways.WECHAT ? { WECHAT: envGateways.WECHAT } : {}),
    ...(envGateways.ALIPAY ? { ALIPAY: envGateways.ALIPAY } : {}),
    ...(options.paymentGateways?.WECHAT ? { WECHAT: options.paymentGateways.WECHAT } : {}),
    ...(options.paymentGateways?.ALIPAY ? { ALIPAY: options.paymentGateways.ALIPAY } : {}),
  };
  const orderService =
    options.orderService ??
    new OrderService({
      sql,
      clock,
      paymentGateway: options.paymentGateway,
      paymentGateways: mergedGateways,
      sandboxEnabled: enableSandboxPay,
    });

  // 回调验签器：显式选项 > 当前渠道解析出的真实网关实例；未配置密钥/网关时对应公开路由不挂载（404 安全关闭）
  const resolvedWechatGw = orderService.tryResolveGateway('WECHAT');
  const resolvedAlipayGw = orderService.tryResolveGateway('ALIPAY');
  const wechatCallbackVerifier =
    options.wechatCallbackVerifier ??
    (resolvedWechatGw instanceof WechatPaymentGateway ? resolvedWechatGw : undefined);
  const alipayCallbackVerifier =
    options.alipayCallbackVerifier ??
    (resolvedAlipayGw instanceof AlipayPaymentGateway ? resolvedAlipayGw : undefined);

  const alertHookFns = new Set<PaymentAlertHook>();
  if (options.paymentAlertHook) alertHookFns.add(options.paymentAlertHook);
  if (resolvedWechatGw instanceof WechatPaymentGateway && resolvedWechatGw.alertHook) {
    alertHookFns.add(resolvedWechatGw.alertHook);
  }
  if (resolvedAlipayGw instanceof AlipayPaymentGateway && resolvedAlipayGw.alertHook) {
    alertHookFns.add(resolvedAlipayGw.alertHook);
  }
  const combinedAlertHook: PaymentAlertHook | undefined =
    alertHookFns.size > 0
      ? (event) => {
          for (const fn of alertHookFns) void fn(event);
        }
      : undefined;
  const paymentAlertWebhookUrl =
    options.paymentAlertWebhookUrl ?? (process.env.PAYMENT_ALERT_WEBHOOK_URL?.trim() || undefined);

  // 公开回调与沙箱 dev 路由必须挂在 JWT protectedV1 之前，确保绝不套入 JWT 中间件
  app.route(
    '/api/v1/callbacks',
    createPublicCallbackRoutes({
      sql,
      orderService,
      clock,
      enableSandboxPay,
      ...(wechatCallbackVerifier ? { wechatCallbackVerifier } : {}),
      ...(alipayCallbackVerifier ? { alipayCallbackVerifier } : {}),
      ...(paymentAlertWebhookUrl ? { alertWebhookUrl: paymentAlertWebhookUrl } : {}),
      ...(combinedAlertHook ? { alertHook: combinedAlertHook } : {}),
    }),
  );
  if (enableSandboxPay) {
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
  meGroup.get('/orders', async (c) => {
    const orders = await orderService.listOrdersForUser(c.get('userId'));
    return c.json({ orders });
  });
  meGroup.post('/deactivate', async (c) => {
    const userId = c.get('userId');
    await sql.begin(async (tx) => {
      const phoneRows = await tx<{ phone: string | null }[]>`
        SELECT phone FROM users WHERE id = ${userId} AND deactivated_at IS NULL FOR UPDATE
      `;
      const oldPhone = phoneRows[0]?.phone ?? null;
      await tx`
        UPDATE users
        SET deactivated_at = now(),
            wechat_openid = NULL,
            phone = NULL,
            nickname = '已注销用户'
        WHERE id = ${userId} AND deactivated_at IS NULL
      `;
      if (oldPhone) {
        await tx`DELETE FROM sms_codes WHERE phone = ${oldPhone}`;
        await tx`UPDATE enterprise_leads SET contact_info = '已注销脱敏' WHERE contact_info = ${oldPhone}`;
      }
      await tx`DELETE FROM workout_records WHERE user_id = ${userId}`;
      await tx`
        UPDATE user_entitlements
        SET tier = 'FREE', valid_until = NULL, updated_at = now()
        WHERE user_id = ${userId}
      `;
      await tx`
        UPDATE orders
        SET status = 'CLOSED', closed_at = now(), updated_at = now()
        WHERE user_id = ${userId} AND status IN ('CREATED', 'PAYING')
      `;
    });
    logger.info({ userId }, 'account_deactivated');
    return c.json({ ok: true, message: '账号已注销' });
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
