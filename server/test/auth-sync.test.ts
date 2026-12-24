import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import postgres from 'postgres';
import { createApp } from '../src/app';
import { runMigrations } from '../src/migrate';
import { ensureDatabaseExists } from './helpers/test-db';

// 本票据固定使用独立测试库，保证裸跑 npm test 或外部 TEST_DATABASE_URL 切换库时互不干扰
const T04_DATABASE_URL =
  'postgresql://postgres@127.0.0.1:55432/fitness_test_t04';

type App = ReturnType<typeof createApp>;

let clockMs = 1_800_000_000_000;
const now = () => clockMs;

const sql = postgres(T04_DATABASE_URL, { max: 5, onnotice: () => {} });
let app: App;

async function post(path: string, body: unknown, token?: string) {
  return app.fetch(
    new Request(`http://localhost${path}`, {
      method: 'POST',
      headers: {
        'content-type': 'application/json',
        ...(token ? { authorization: `Bearer ${token}` } : {}),
      },
      body: JSON.stringify(body),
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

beforeAll(async () => {
  await ensureDatabaseExists(T04_DATABASE_URL);
  await runMigrations({ databaseUrl: T04_DATABASE_URL });
  await runMigrations({ databaseUrl: T04_DATABASE_URL });
  await sql`TRUNCATE workout_records, sms_codes, user_entitlements, users RESTART IDENTITY CASCADE`;
  app = createApp({
    databaseUrl: T04_DATABASE_URL,
    now,
    devAuthMock: true,
    jwtSecret: 't04-test-secret',
  });
});

afterAll(async () => {
  await sql.end({ timeout: 5 });
});

describe('T04 短信验证码发码与限流（HTTP + PG 接缝）', () => {
  it('非法手机号拒绝，合法发码返回 6 位验证码，60s 内重发返回 429，推进时钟后可重发', async () => {
    clockMs = 1_800_000_000_000;
    const bad = await post('/api/v1/auth/sms/send', { phone: '12345' });
    expect(bad.status).toBe(400);

    const phone = '13800010001';
    const r1 = await post('/api/v1/auth/sms/send', { phone });
    expect(r1.status).toBe(200);
    const b1 = (await r1.json()) as { debugCode?: string; resendAfter?: number };
    expect(b1.debugCode).toMatch(/^\d{6}$/);
    expect(b1.resendAfter).toBe(60);

    clockMs += 30_000;
    const r2 = await post('/api/v1/auth/sms/send', { phone });
    expect(r2.status).toBe(429);

    clockMs += 31_000; // 距首发 61s
    const r3 = await post('/api/v1/auth/sms/send', { phone });
    expect(r3.status).toBe(200);
  });

  it('单手机号单日（24h）上限 10 条，超限返回 429', async () => {
    clockMs = 1_800_100_000_000;
    const phone = '13800010002';
    for (let i = 0; i < 10; i++) {
      if (i > 0) clockMs += 61_000;
      const res = await post('/api/v1/auth/sms/send', { phone });
      expect(res.status).toBe(200);
    }
    clockMs += 61_000;
    const res11 = await post('/api/v1/auth/sms/send', { phone });
    expect(res11.status).toBe(429);
  });
});

describe('T04 短信登录与用户幂等创建', () => {
  it('错误码拒绝、过期码拒绝、一次性失效；正确码登录建用户且 FREE entitlement 落行，再次登录同一用户', async () => {
    clockMs = 1_800_200_000_000;
    const phone = '13900020001';

    // 过期码：5 分钟后过期
    const sendExp = await post('/api/v1/auth/sms/send', { phone });
    const { debugCode: expiredCode } = (await sendExp.json()) as { debugCode: string };
    clockMs += 5 * 60_000 + 1_000;
    const expLogin = await post('/api/v1/auth/sms/login', { phone, code: expiredCode });
    expect(expLogin.status).toBe(400);

    // 新码：先错码，再对码
    clockMs += 61_000;
    const sendOk = await post('/api/v1/auth/sms/send', { phone });
    const { debugCode: code } = (await sendOk.json()) as { debugCode: string };
    const wrongCode = code === '000000' ? '111111' : '000000';
    const wrong = await post('/api/v1/auth/sms/login', { phone, code: wrongCode });
    expect(wrong.status).toBe(400);

    const ok = await post('/api/v1/auth/sms/login', { phone, code });
    expect(ok.status).toBe(200);
    const body = (await ok.json()) as {
      accessToken: string;
      refreshToken: string;
      user: { id: number; phone: string; nickname: string };
      entitlement: { tier: string; validUntil: string | null };
    };
    expect(body.accessToken.length).toBeGreaterThan(20);
    expect(body.refreshToken.length).toBeGreaterThan(20);
    expect(body.user.phone).toBe(phone);
    expect(body.entitlement).toEqual({ tier: 'FREE', validUntil: null });

    // 验证码一次性使用
    const replay = await post('/api/v1/auth/sms/login', { phone, code });
    expect(replay.status).toBe(400);

    // 再次发码登录，同一手机号返回同一用户 ID
    clockMs += 61_000;
    const sendAgain = await post('/api/v1/auth/sms/send', { phone });
    const { debugCode: code2 } = (await sendAgain.json()) as { debugCode: string };
    const second = await post('/api/v1/auth/sms/login', { phone, code: code2 });
    const secondBody = (await second.json()) as { user: { id: number } };
    expect(second.status).toBe(200);
    expect(secondBody.user.id).toBe(body.user.id);

    const userRows = await sql<{ count: string }[]>`
      SELECT count(*)::text AS count FROM users WHERE phone = ${phone}
    `;
    expect(Number(userRows[0]!.count)).toBe(1);
  });

  it('并发使用同手机号不同有效验证码登录只创建一个用户', async () => {
    clockMs = 1_800_300_000_000;
    const phone = '13700030001';
    const send1 = await post('/api/v1/auth/sms/send', { phone });
    const { debugCode: c1 } = (await send1.json()) as { debugCode: string };
    clockMs += 61_000;
    const send2 = await post('/api/v1/auth/sms/send', { phone });
    const { debugCode: c2 } = (await send2.json()) as { debugCode: string };

    const [r1, r2] = await Promise.all([
      post('/api/v1/auth/sms/login', { phone, code: c1 }),
      post('/api/v1/auth/sms/login', { phone, code: c2 }),
    ]);
    expect(r1.status).toBe(200);
    expect(r2.status).toBe(200);
    const b1 = (await r1.json()) as { user: { id: number } };
    const b2 = (await r2.json()) as { user: { id: number } };
    expect(b1.user.id).toBe(b2.user.id);

    const ents = await sql<{ count: string }[]>`
      SELECT count(*)::text AS count FROM user_entitlements WHERE user_id = ${b1.user.id}
    `;
    expect(Number(ents[0]!.count)).toBe(1);
  });
});

describe('T04 微信 mock 登录', () => {
  it('相同 mock code 两次登录映射同一 openid 用户，不同 code 不同用户，空 code 400', async () => {
    const bad = await post('/api/v1/auth/wechat', { code: '' });
    expect(bad.status).toBe(400);

    const r1 = await post('/api/v1/auth/wechat', { code: 'wx-dev-code-1' });
    const r2 = await post('/api/v1/auth/wechat', { code: 'wx-dev-code-1' });
    const r3 = await post('/api/v1/auth/wechat', { code: 'wx-dev-code-2' });
    expect(r1.status).toBe(200);
    expect(r2.status).toBe(200);
    expect(r3.status).toBe(200);
    const b1 = (await r1.json()) as { user: { id: number }; entitlement: { tier: string } };
    const b2 = (await r2.json()) as { user: { id: number } };
    const b3 = (await r3.json()) as { user: { id: number } };
    expect(b1.user.id).toBe(b2.user.id);
    expect(b3.user.id).not.toBe(b1.user.id);
    expect(b1.entitlement.tier).toBe('FREE');
  });
});

describe('T04 JWT 鉴权与权益查询', () => {
  it('缺失/伪造 Token 访问受保护接口返回 401，合法 Token 返回 { tier, validUntil }', async () => {
    expect((await get('/api/v1/me/entitlement')).status).toBe(401);
    expect((await get('/api/v1/me/entitlement', 'not-a-jwt')).status).toBe(401);
    expect(
      (await post('/api/v1/workout-records/sync', { records: [] })).status,
    ).toBe(401);

    const login = await post('/api/v1/auth/wechat', { code: 'wx-ent-check' });
    const { accessToken } = (await login.json()) as { accessToken: string };
    const res = await get('/api/v1/me/entitlement', accessToken);
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ tier: 'FREE', validUntil: null });
  });

  it('账号被删除（注销）后旧 accessToken 立即返回 401（供 T10 复用）', async () => {
    const login = await post('/api/v1/auth/wechat', { code: 'wx-deleted-user' });
    const { accessToken, user } = (await login.json()) as {
      accessToken: string;
      user: { id: number };
    };
    expect((await get('/api/v1/me/entitlement', accessToken)).status).toBe(200);

    await sql`DELETE FROM user_entitlements WHERE user_id = ${user.id}`;
    await sql`DELETE FROM users WHERE id = ${user.id}`;

    expect((await get('/api/v1/me/entitlement', accessToken)).status).toBe(401);
  });
});

describe('T04 打卡记录云端幂等同步', () => {
  it('同 clientUuid 重复同步服务端只保留一条；多用户之间互不影响；返回服务端最新记录', async () => {
    const l1 = await post('/api/v1/auth/wechat', { code: 'wx-sync-user-a' });
    const u1Body = (await l1.json()) as { accessToken: string; user: { id: number } };
    const tA = u1Body.accessToken;
    const l2 = await post('/api/v1/auth/wechat', { code: 'wx-sync-user-b' });
    const u2Body = (await l2.json()) as { accessToken: string; user: { id: number } };
    const tB = u2Body.accessToken;

    const rec1 = {
      clientUuid: 'sync-uuid-1',
      planSlug: 'beginner-fat-loss',
      durationSeconds: 900,
      completedSets: 12,
      volumeKg: 1500.5,
      bodyParts: '胸,肩',
      finishedAtEpochMs: 1_800_000_100_000,
    };
    const rec2 = {
      clientUuid: 'sync-uuid-2',
      planSlug: 'bodyweight-core',
      durationSeconds: 1200,
      completedSets: 18,
      volumeKg: 2400,
      bodyParts: '核心',
      finishedAtEpochMs: 1_800_000_200_000,
    };

    const s1 = await post('/api/v1/workout-records/sync', { records: [rec1, rec2] }, tA);
    expect(s1.status).toBe(200);
    const s1Body = (await s1.json()) as { records: { clientUuid: string }[] };
    expect(s1Body.records).toHaveLength(2);

    // 重复同步同 clientUuid（字段不同也不重复建行），并追加新记录
    const s2 = await post(
      '/api/v1/workout-records/sync',
      { records: [{ ...rec1, durationSeconds: 999 }, { ...rec2, clientUuid: 'sync-uuid-3' }] },
      tA,
    );
    expect(s2.status).toBe(200);
    const s2Body = (await s2.json()) as {
      records: { clientUuid: string; durationSeconds: number }[];
    };
    const uuidsA = s2Body.records.map((r) => r.clientUuid).sort();
    expect(uuidsA).toEqual(['sync-uuid-1', 'sync-uuid-2', 'sync-uuid-3']);

    // 另一个用户上传相同 clientUuid 不冲突
    const sB = await post('/api/v1/workout-records/sync', { records: [rec1] }, tB);
    expect(sB.status).toBe(200);
    const sBBody = (await sB.json()) as { records: { clientUuid: string }[] };
    expect(sBBody.records.map((r) => r.clientUuid)).toEqual(['sync-uuid-1']);

    const dbCountA = await sql<{ count: string }[]>`
      SELECT count(*)::text AS count FROM workout_records
      WHERE user_id = ${u1Body.user.id} AND client_uuid = 'sync-uuid-1'
    `;
    expect(Number(dbCountA[0]!.count)).toBe(1);
    const dbCountB = await sql<{ count: string }[]>`
      SELECT count(*)::text AS count FROM workout_records
      WHERE user_id = ${u2Body.user.id}
    `;
    expect(Number(dbCountB[0]!.count)).toBe(1);
  });
});
