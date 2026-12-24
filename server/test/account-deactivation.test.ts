import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import postgres from 'postgres';
import { createApp } from '../src/app';
import { runMigrations } from '../src/migrate';
import { ensureDatabaseExists } from './helpers/test-db';

// T10 固定使用独立测试库 fitness_test_t10，自带迁移与清理，不干扰其他票据默认测试库
const T10_DATABASE_URL =
  process.env.T10_TEST_DATABASE_URL ??
  'postgresql://postgres@127.0.0.1:55432/fitness_test_t10';

type App = ReturnType<typeof createApp>;

let clockMs = 1_850_000_000_000;
const now = () => clockMs;

const sql = postgres(T10_DATABASE_URL, { max: 5, onnotice: () => {} });
let app: App;

async function post(path: string, body?: unknown, token?: string) {
  return app.fetch(
    new Request(`http://localhost${path}`, {
      method: 'POST',
      headers: {
        ...(body !== undefined ? { 'content-type': 'application/json' } : {}),
        ...(token ? { authorization: `Bearer ${token}` } : {}),
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
    }),
  );
}

async function get(path: string, token?: string) {
  return app.fetch(
    new Request(`http://localhost${path}`, {
      headers: token ? { authorization: `Bearer ${token}` } : {},
    }),
  );
}

async function smsLogin(phone: string): Promise<{ accessToken: string; userId: number; tier: string }> {
  clockMs += 61_000;
  const sendRes = await post('/api/v1/auth/sms/send', { phone });
  expect(sendRes.status).toBe(200);
  const { debugCode } = (await sendRes.json()) as { debugCode: string };
  const loginRes = await post('/api/v1/auth/sms/login', { phone, code: debugCode });
  expect(loginRes.status).toBe(200);
  const body = (await loginRes.json()) as {
    accessToken: string;
    user: { id: number };
    entitlement: { tier: string };
  };
  return { accessToken: body.accessToken, userId: Number(body.user.id), tier: body.entitlement.tier };
}

beforeAll(async () => {
  await ensureDatabaseExists(T10_DATABASE_URL);
  await runMigrations({ databaseUrl: T10_DATABASE_URL });
  await sql`TRUNCATE sandbox_provider_payments, orders, workout_records, sms_codes, user_entitlements, users RESTART IDENTITY CASCADE`;
  app = createApp({
    databaseUrl: T10_DATABASE_URL,
    now,
    devAuthMock: true,
    jwtSecret: 't10-deactivation-test-secret',
    exposeSmsCodeInDev: true,
    enableSandboxPay: true,
  });
});

afterAll(async () => {
  await sql.end({ timeout: 5 });
});

describe('T10 账号注销与 JWT 失效（HTTP + PG 接缝）', () => {
  it('未携带 Token 或无效 Token 调 POST /me/deactivate 返回 401', async () => {
    const noToken = await post('/api/v1/me/deactivate');
    expect(noToken.status).toBe(401);
    const badToken = await post('/api/v1/me/deactivate', undefined, 'not-a-jwt');
    expect(badToken.status).toBe(401);
  });

  it('短信登录→同步训练记录与未完结订单→注销→旧 Token 立即 401、匿名化且清数据→同手机号重新注册为全新 FREE 用户', async () => {
    const phone = '13812340001';
    const { accessToken, userId } = await smsLogin(phone);
    expect(userId).toBeGreaterThan(0);

    // 正常用户 token 不受影响，注销前可访问
    const beforeMe = await get('/api/v1/me/entitlement', accessToken);
    expect(beforeMe.status).toBe(200);

    // 同步一条云端训练记录
    const syncRes = await post(
      '/api/v1/workout-records/sync',
      {
        records: [
          {
            clientUuid: 't10-record-uuid-001',
            planSlug: 'beginner_full_body',
            durationSeconds: 600,
            completedSets: 12,
            volumeKg: 1200,
            bodyParts: '胸,腿',
            finishedAtEpochMs: clockMs,
          },
        ],
      },
      accessToken,
    );
    expect(syncRes.status).toBe(200);

    // 制造一笔未完结订单（CREATED）并给权益写 PRO，验证注销重置为 FREE 且不硬删订单
    const orderRes = await post(
      '/api/v1/orders',
      { productCode: 'PRO_MONTH', channel: 'WECHAT' },
      accessToken,
    );
    expect([200, 201]).toContain(orderRes.status);
    const { outTradeNo } = (await orderRes.json()) as { outTradeNo: string };
    await sql`UPDATE user_entitlements SET tier = 'PRO', valid_until = now() + interval '30 days' WHERE user_id = ${userId}`;

    // 同时绑定一个 openid 模拟双通道绑定
    await sql`UPDATE users SET wechat_openid = 'openid-t10-001' WHERE id = ${userId}`;

    // 执行注销
    const deactRes = await post('/api/v1/me/deactivate', undefined, accessToken);
    expect(deactRes.status).toBe(200);
    expect(await deactRes.json()).toEqual({ ok: true, message: '账号已注销' });

    // 原 accessToken 立即失效
    const afterMe = await get('/api/v1/me/entitlement', accessToken);
    expect(afterMe.status).toBe(401);
    const afterSync = await post('/api/v1/workout-records/sync', { records: [] }, accessToken);
    expect(afterSync.status).toBe(401);

    // 数据库核验：行保留（供外键审计），手机/openid 清空，云端训练记录清空，权益重置 FREE，订单不硬删且未完结关单
    const userRows = await sql<
      { phone: string | null; wechat_openid: string | null; nickname: string; deactivated_at: Date | null }[]
    >`SELECT phone, wechat_openid, nickname, deactivated_at FROM users WHERE id = ${userId}`;
    expect(userRows.length).toBe(1);
    expect(userRows[0]!.phone).toBeNull();
    expect(userRows[0]!.wechat_openid).toBeNull();
    expect(userRows[0]!.deactivated_at).not.toBeNull();

    const recordRows = await sql`SELECT id FROM workout_records WHERE user_id = ${userId}`;
    expect(recordRows.length).toBe(0);

    const entRows = await sql<{ tier: string; valid_until: Date | null }[]>`
      SELECT tier, valid_until FROM user_entitlements WHERE user_id = ${userId}
    `;
    expect(entRows[0]!.tier).toBe('FREE');
    expect(entRows[0]!.valid_until).toBeNull();

    const orderRows = await sql<{ status: string }[]>`
      SELECT status FROM orders WHERE out_trade_no = ${outTradeNo} AND user_id = ${userId}
    `;
    expect(orderRows.length).toBe(1);
    expect(orderRows[0]!.status).toBe('CLOSED');

    // 同手机号重新注册 → 全新 user id 且 FREE
    const reLogin = await smsLogin(phone);
    expect(reLogin.userId).not.toBe(userId);
    expect(reLogin.tier).toBe('FREE');
    const reMe = await get('/api/v1/me/entitlement', reLogin.accessToken);
    expect(reMe.status).toBe(200);
    expect(((await reMe.json()) as { tier: string }).tier).toBe('FREE');
  });

  it('微信 openid 登录用户注销后 openid 清空，重复注销幂等由旧 token 401 拦截', async () => {
    const wxRes = await post('/api/v1/auth/wechat', { code: 't10-wx-code-1' });
    expect(wxRes.status).toBe(200);
    const wxBody = (await wxRes.json()) as { accessToken: string; user: { id: number } };
    const wxUserId = Number(wxBody.user.id);

    const deact = await post('/api/v1/me/deactivate', undefined, wxBody.accessToken);
    expect(deact.status).toBe(200);

    const rows = await sql<{ wechat_openid: string | null; deactivated_at: Date | null }[]>`
      SELECT wechat_openid, deactivated_at FROM users WHERE id = ${wxUserId}
    `;
    expect(rows[0]!.wechat_openid).toBeNull();
    expect(rows[0]!.deactivated_at).not.toBeNull();

    const again = await post('/api/v1/me/deactivate', undefined, wxBody.accessToken);
    expect(again.status).toBe(401);
  });
});
