import { Hono } from 'hono';
import { logger } from './logger';
import { listBillingProducts } from './modules/billing/products';

export function createApp() {
  const app = new Hono();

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

  app.onError((err, c) => {
    logger.error({ err, path: c.req.path }, 'unhandled_error');
    return c.json({ error: '服务器内部错误' }, 500);
  });

  return app;
}
