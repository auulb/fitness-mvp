import { serve } from '@hono/node-server';
import { createApp } from './app';
import { config } from './config';
import { logger } from './logger';
import { runMigrations } from './migrate';

async function main() {
  await runMigrations({ databaseUrl: config.DATABASE_URL });
  const app = createApp({ startRetryWorker: true });
  const server = serve(
    { fetch: app.fetch, port: config.PORT, hostname: config.HOST },
    (info) => {
      logger.info({ port: info.port, host: config.HOST }, 'server_started');
    },
  );

  const shutdown = () => {
    logger.info('server_shutting_down');
    server.close(() => process.exit(0));
  };
  process.on('SIGINT', shutdown);
  process.on('SIGTERM', shutdown);
}

main().catch((err) => {
  logger.error({ err }, 'server_start_failed');
  process.exit(1);
});
