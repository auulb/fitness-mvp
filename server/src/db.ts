import postgres from 'postgres';

export function createSqlClient(databaseUrl: string) {
  return postgres(databaseUrl, { max: 10, onnotice: () => {} });
}

export type SqlClient = ReturnType<typeof createSqlClient>;
