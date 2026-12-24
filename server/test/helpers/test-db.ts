import postgres from 'postgres';

const DEFAULT_TEST_DATABASE_URL =
  'postgresql://postgres@127.0.0.1:55432/fitness_test_t01';

export function resolveTestDatabaseUrl(): string {
  return (
    process.env.TEST_DATABASE_URL ??
    process.env.DATABASE_URL ??
    DEFAULT_TEST_DATABASE_URL
  );
}

/** 若目标测试库不存在则通过维护库 postgres 创建，保证干净机器上 npm test 直接可跑。 */
export async function ensureDatabaseExists(databaseUrl: string): Promise<void> {
  const target = new URL(databaseUrl);
  const dbName = decodeURIComponent(target.pathname.replace(/^\//, ''));
  if (!/^[A-Za-z0-9_]+$/.test(dbName)) {
    throw new Error(`非法测试库名: ${dbName}`);
  }
  const adminUrl = new URL(databaseUrl);
  adminUrl.pathname = '/postgres';
  const adminSql = postgres(adminUrl.toString(), { max: 1 });
  try {
    const rows = await adminSql`
      SELECT 1 FROM pg_database WHERE datname = ${dbName}
    `;
    if (rows.length === 0) {
      await adminSql.unsafe(`CREATE DATABASE "${dbName}"`);
    }
  } finally {
    await adminSql.end({ timeout: 5 });
  }
}
