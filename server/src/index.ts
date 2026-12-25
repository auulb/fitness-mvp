import { serve } from '@hono/node-server';
import { createApp } from './app';
import { config } from './config';
import { createSqlClient } from './db';
import { logger } from './logger';
import { runMigrations } from './migrate';
import { OrderService } from './modules/billing/service';
import { buildPaymentGatewaysFromEnv } from './modules/billing/payment-env';
import { assertProductionSecurity } from './security';

const DAY_MS = 24 * 60 * 60 * 1000;

async function main() {
  // 生产安全配置 fail-fast：弱密钥/沙箱/dev mock/明文验证码直接拒绝启动
  assertProductionSecurity(process.env);
  await runMigrations({ databaseUrl: config.DATABASE_URL });
  const sql = createSqlClient(config.DATABASE_URL);
  const sandboxEnabled =
    process.env.ENABLE_SANDBOX_PAY !== undefined
      ? process.env.ENABLE_SANDBOX_PAY === 'true'
      : process.env.NODE_ENV !== 'production';
  const paymentGateways = buildPaymentGatewaysFromEnv();
  const orderService = new OrderService({
    sql,
    paymentGateways,
    sandboxEnabled,
  });

  // 生产默认关闭微信 mock 登录，仅在显式配置 DEV_AUTH_MOCK=true 时开启
  const app = createApp({
    sql,
    orderService,
    startRetryWorker: true,
    devAuthMock: process.env.DEV_AUTH_MOCK === 'true',
    trustProxy: process.env.TRUST_PROXY === 'true',
  });

  // 每日定时对账：扫描 2–48h PAYING 订单，先查单（SUCCESS 幂等发货，NOTPAY 超时关单），防重入在 service 内部保证
  const reconcileTimer = setInterval(() => {
    orderService.reconcileStuckPayingOrders().catch((err) => {
      logger.error({ err }, 'daily_reconcile_failed');
    });
  }, DAY_MS);
  reconcileTimer.unref();

  const server = serve(
    { fetch: app.fetch, port: config.PORT, hostname: config.HOST },
    (info) => {
      logger.info({ port: info.port, host: config.HOST }, 'server_started');
    },
  );

  const shutdown = () => {
    logger.info('server_shutting_down');
    clearInterval(reconcileTimer);
    server.close(() => process.exit(0));
  };
  process.on('SIGINT', shutdown);
  process.on('SIGTERM', shutdown);
}

main().catch((err) => {
  logger.error({ err }, 'server_start_failed');
  process.exit(1);
});
