import { afterAll, describe, expect, it } from 'vitest';
import postgres from 'postgres';
import { runMigrations } from '../src/migrate';
import { ensureDatabaseExists, resolveTestDatabaseUrl } from './helpers/test-db';

describe('数据库迁移器公开接缝（独立测试库幂等）', () => {
  const databaseUrl = resolveTestDatabaseUrl();
  const sql = postgres(databaseUrl, { max: 2, onnotice: () => {} });

  afterAll(async () => {
    await sql.end({ timeout: 5 });
  });

  it('连续执行两次迁移幂等，users 与 user_entitlements 表存在且迁移记录不重复', async () => {
    await ensureDatabaseExists(databaseUrl);

    await runMigrations({ databaseUrl });
    await runMigrations({ databaseUrl });

    const tables = await sql<{ table_name: string }[]>`
      SELECT table_name
      FROM information_schema.tables
      WHERE table_schema = 'public'
        AND table_name IN ('users', 'user_entitlements', 'schema_migrations')
      ORDER BY table_name
    `;
    expect(tables.map((t) => t.table_name)).toEqual([
      'schema_migrations',
      'user_entitlements',
      'users',
    ]);

    const migrations = await sql<{ version: string }[]>`
      SELECT version FROM schema_migrations ORDER BY version
    `;
    const versions = migrations.map((m) => m.version);
    expect(new Set(versions).size).toBe(versions.length);
    expect(versions).toContain('001_init.sql');

    // 验证规格 5.2 约束确实生效：user_entitlements.tier 仅允许 FREE/PRO/MAX
    const userRows = await sql<{ id: number }[]>`
      INSERT INTO users (wechat_openid, nickname) VALUES ('test_openid_t01', '测试用户')
      ON CONFLICT (wechat_openid) DO UPDATE SET nickname = EXCLUDED.nickname
      RETURNING id
    `;
    const userId = userRows[0]!.id;
    await sql`
      INSERT INTO user_entitlements (user_id, tier) VALUES (${userId}, 'FREE')
      ON CONFLICT (user_id) DO UPDATE SET tier = EXCLUDED.tier
    `;
    await expect(
      sql`UPDATE user_entitlements SET tier = 'VIP' WHERE user_id = ${userId}`,
    ).rejects.toThrow();
  });
});
