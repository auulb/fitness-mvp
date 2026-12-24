import { Hono } from 'hono';
import type postgres from 'postgres';
import { config } from './config';
import { createSqlClient } from './db';
import { logger } from './logger';
import { listBillingProducts } from './modules/billing/products';
import { createEnterpriseRoutes } from './modules/enterprise/routes';
import { createEnterpriseDeliveryService } from './modules/enterprise/deliveries';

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
