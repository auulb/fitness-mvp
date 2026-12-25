import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import postgres from 'postgres';
import { logger } from './logger';

export interface RunMigrationsOptions {
  databaseUrl: string;
  migrationsDir?: string;
}

const DEFAULT_MIGRATIONS_DIR = resolve(
  dirname(fileURLToPath(import.meta.url)),
  '../migrations',
);

// 固定 advisory lock key，保证多实例并发启动时串行执行 DDL 迁移
const MIGRATION_LOCK_KEY = 726_401;

export async function runMigrations(options: RunMigrationsOptions): Promise<string[]> {
  const migrationsDir = options.migrationsDir ?? DEFAULT_MIGRATIONS_DIR;
  const files = readdirSync(migrationsDir)
    .filter((f) => f.endsWith('.sql'))
    .sort();

  const sql = postgres(options.databaseUrl, { max: 1, onnotice: () => {} });
  const appliedNow: string[] = [];
  try {
    await sql.begin(async (tx) => {
      await tx`SELECT pg_advisory_xact_lock(${MIGRATION_LOCK_KEY})`;
      await tx`
        CREATE TABLE IF NOT EXISTS schema_migrations (
          version TEXT PRIMARY KEY,
          applied_at TIMESTAMPTZ NOT NULL DEFAULT now()
        )
      `;
      const appliedRows = await tx<{ version: string }[]>`
        SELECT version FROM schema_migrations
      `;
      const appliedSet = new Set(appliedRows.map((r) => r.version));

      for (const file of files) {
        if (appliedSet.has(file)) continue;
        const content = readFileSync(join(migrationsDir, file), 'utf8');
        await tx.unsafe(content);
        await tx`INSERT INTO schema_migrations (version) VALUES (${file})`;
        appliedNow.push(file);
        logger.info({ version: file }, 'migration_applied');
      }
    });
  } finally {
    await sql.end({ timeout: 5 });
  }
  return appliedNow;
}

const invokedPath = process.argv[1] ? resolve(process.argv[1]) : '';
if (invokedPath === fileURLToPath(import.meta.url)) {
  const databaseUrl =
    process.env.DATABASE_URL ??
    'postgresql://postgres@127.0.0.1:55432/fitness_dev';
  runMigrations({ databaseUrl })
    .then((applied) => {
      logger.info({ appliedCount: applied.length }, 'migrations_finished');
      process.exit(0);
    })
    .catch((err) => {
      logger.error({ err }, 'migrations_failed');
      process.exit(1);
    });
}
