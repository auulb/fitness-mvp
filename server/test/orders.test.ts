import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import postgres from 'postgres';
import { createApp } from '../src/app';
import { runMigrations } from '../src/migrate';
import { ensureDatabaseExists } from './helpers/test-db';
import type { Clock } from '../src/modules/billing/clock';

const T05_DATABASE_URL =
  'postgresql://postgres@127.0.0.1:55432/fitness_test_t05';

const DAY_MS = 24 * 60 * 60 * 1000;

class FakeClock implements Clock {
  constructor(private currentMs: number) {}
  nowEpochMs(): number {
    return this.currentMs;
  }
  advance(ms: number) {
    this.currentMs += ms;
  }
  set(ms: number) {
    this.currentMs = ms;
  }
}

type App = ReturnType<typeof createApp>;

const sql = postgres(T05_DATABASE_URL, { max: 5, onnotice: () => {} });
const clock = new FakeClock(1_800_000_000_000);
let app: App;
let codeSeq = 0;

async function login(): Promise<{ token: string; userId: number }> {
  codeSeq += 1;
  const res = await post('/api/v1/auth/wechat', { code: `t05_user_${codeSeq}` });
  expect(res.status).toBe(200);
  const body = (await res.json()) as { accessToken: string; user: { id: number } };
  return { token: body.accessToken, userId: body.user.id };
}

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

async function buyAndPay(
  token: string,
  productCode: string,
  channel: 'WECHAT' | 'ALIPAY' = 'WECHAT',
) {
  const createRes = await post('/api/v1/orders', { productCode, channel }, token);
  expect([200, 201]).toContain(createRes.status);
  const created = (await createRes.json()) as { outTradeNo: string; amountFen: number };
  const cbRes = await post('/api/v1/callbacks/sandbox', { outTradeNo: created.outTradeNo });
  expect(cbRes.status).toBe(200);
  return { outTradeNo: created.outTradeNo, amountFen: created.amountFen };
}

beforeAll(async () => {
  await ensureDatabaseExists(T05_DATABASE_URL);
  await runMigrations({ databaseUrl: T05_DATABASE_URL });
  await runMigrations({ databaseUrl: T05_DATABASE_URL });
  await sql`TRUNCATE orders, sandbox_provider_payments, workout_records, sms_codes, user_entitlements, users RESTART IDENTITY CASCADE`;
  app = createApp({
    databaseUrl: T05_DATABASE_URL,
    clock,
    devAuthMock: true,
    jwtSecret: 't05-test-secret',
    enableSandboxPay: true,
    exposeSmsCodeInDev: true,
  });
});

beforeEach(() => {
  clock.set(1_800_000_000_000);
});

afterAll(async () => {
  await sql.end({ timeout: 5 });
});

describe('T05 建单与下单规则（PG 集成接缝）', () => {
  it('未登录建单返回 401；非法商品与非法渠道返回 400', async () => {
    expect((await post('/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' })).status).toBe(401);
    const { token } = await login();
    expect((await post('/api/v1/orders', { productCode: 'FREE', channel: 'WECHAT' }, token)).status).toBe(400);
    expect((await post('/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'SANDBOX' }, token)).status).toBe(400);
  });

  it('客户端传 amount_fen:1 / amountFen:1 不影响服务端定价，订单金额严格 2500 且 channel 为 WECHAT/ALIPAY', async () => {
    const { token } = await login();
    const res = await post(
      '/api/v1/orders',
      { productCode: 'PRO_MONTH', channel: 'ALIPAY', amount_fen: 1, amountFen: 1 },
      token,
    );
    expect([200, 201]).toContain(res.status);
    const body = (await res.json()) as { outTradeNo: string; amountFen: number; channel: string; payParams?: unknown };
    expect(body.amountFen).toBe(2500);
    expect(body.channel).toBe('ALIPAY');
    expect(body.payParams).toBeTruthy();

    const rows = await sql<{ amount_fen: number; channel: string }[]>`
      SELECT amount_fen, channel FROM orders WHERE out_trade_no = ${body.outTradeNo}
    `;
    expect(rows[0]!.amount_fen).toBe(2500);
    expect(rows[0]!.channel).toBe('ALIPAY');

    const queryRes = await get(`/api/v1/orders/${body.outTradeNo}`, token);
    expect(queryRes.status).toBe(200);
    const queried = (await queryRes.json()) as { amountFen: number; status: string };
    expect(queried.amountFen).toBe(2500);
    expect(queried.status).toBe('PAYING');
  });

  it('同用户同商品 30 分钟内未支付订单复用同一 outTradeNo，超过 30 分钟生成新单', async () => {
    const { token } = await login();
    const r1 = await (await post('/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token)).json() as { outTradeNo: string };
    clock.advance(29 * 60 * 1000);
    const r2 = await (await post('/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token)).json() as { outTradeNo: string };
    expect(r2.outTradeNo).toBe(r1.outTradeNo);

    clock.advance(31 * 60 * 1000);
    const r3 = await (await post('/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token)).json() as { outTradeNo: string };
    expect(r3.outTradeNo).not.toBe(r1.outTradeNo);

    // 不同商品不复用
    const r4 = await (await post('/api/v1/orders', { productCode: 'PRO_YEAR', channel: 'WECHAT' }, token)).json() as { outTradeNo: string };
    expect(r4.outTradeNo).not.toBe(r3.outTradeNo);
  });

  it('不能查询他人订单（越权返回 404）', async () => {
    const u1 = await login();
    const u2 = await login();
    const order = await (await post('/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, u1.token)).json() as { outTradeNo: string };
    expect((await get(`/api/v1/orders/${order.outTradeNo}`, u2.token)).status).toBe(404);
    expect((await post(`/api/v1/orders/${order.outTradeNo}/sync`, {}, u2.token)).status).toBe(404);
  });
});

describe('T05 有效期顺延、跨档升级与 409 规则（注入 Clock）', () => {
  it('Pro 月卡购买后 validUntil == now + 30d', async () => {
    const { token } = await login();
    const t0 = clock.nowEpochMs();
    await buyAndPay(token, 'PRO_MONTH');
    const ent = await (await get('/api/v1/me/entitlement', token)).json() as { tier: string; validUntil: string };
    expect(ent.tier).toBe('PRO');
    expect(new Date(ent.validUntil).getTime() - t0).toBe(30 * DAY_MS);
  });

  it('Pro 剩 10 天（时钟推进 20 天）再买 Pro 年卡：validUntil == now + 375d', async () => {
    const { token } = await login();
    const t0 = clock.nowEpochMs();
    await buyAndPay(token, 'PRO_MONTH');
    clock.advance(20 * DAY_MS);
    await buyAndPay(token, 'PRO_YEAR');
    const ent = await (await get('/api/v1/me/entitlement', token)).json() as { tier: string; validUntil: string };
    expect(ent.tier).toBe('PRO');
    // 原到期 t0+30d 顺延 365d = 绝对 t0+395d = 距当前购买时刻(now=t0+20d) 375d
    expect(new Date(ent.validUntil).getTime() - t0).toBe(395 * DAY_MS);
    expect(new Date(ent.validUntil).getTime() - clock.nowEpochMs()).toBe(375 * DAY_MS);
  });

  it('Pro 剩 20 天买 Max 月卡：立即 MAX，且 validUntil == 原 Pro 到期时间 + 30 天', async () => {
    const { token } = await login();
    const t0 = clock.nowEpochMs();
    await buyAndPay(token, 'PRO_MONTH');
    const originalProExpire = t0 + 30 * DAY_MS;
    clock.advance(10 * DAY_MS); // 剩 20 天
    await buyAndPay(token, 'MAX_MONTH');
    const ent = await (await get('/api/v1/me/entitlement', token)).json() as { tier: string; validUntil: string };
    expect(ent.tier).toBe('MAX');
    expect(new Date(ent.validUntil).getTime()).toBe(originalProExpire + 30 * DAY_MS);
  });

  it('Max 有效期内买 PRO 后端返回 409，Max 到期后惰性回落 FREE 并持久化', async () => {
    const { token, userId } = await login();
    await buyAndPay(token, 'MAX_MONTH');
    const res = await post('/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token);
    expect(res.status).toBe(409);
    const body = (await res.json()) as { error?: string };
    expect(body.error).toBeTruthy();

    clock.advance(30 * DAY_MS + 1000);
    const ent = await (await get('/api/v1/me/entitlement', token)).json() as { tier: string; validUntil: string | null };
    expect(ent).toEqual({ tier: 'FREE', validUntil: null });
    const dbRows = await sql<{ tier: string; valid_until: Date | null }[]>`
      SELECT tier, valid_until FROM user_entitlements WHERE user_id = ${userId}
    `;
    expect(dbRows[0]!.tier).toBe('FREE');
    expect(dbRows[0]!.valid_until).toBeNull();
  });
});

describe('T05 幂等发货、金额核对与防掉单补偿（PG 集成接缝）', () => {
  it('同一笔订单重复回调 3 次只发一次时长、状态稳定 FULFILLED', async () => {
    const { token } = await login();
    const t0 = clock.nowEpochMs();
    const createRes = await post('/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token);
    const { outTradeNo } = (await createRes.json()) as { outTradeNo: string };

    const b1 = await (await post('/api/v1/callbacks/sandbox', { outTradeNo, transactionId: 'wx_tx_001' })).json() as { alreadyFulfilled: boolean };
    clock.advance(60_000);
    const b2 = await (await post('/api/v1/callbacks/sandbox', { outTradeNo, transactionId: 'wx_tx_001' })).json() as { alreadyFulfilled: boolean };
    const b3 = await (await post('/api/v1/callbacks/sandbox', { outTradeNo, transactionId: 'wx_tx_001' })).json() as { alreadyFulfilled: boolean };

    expect(b1.alreadyFulfilled).toBe(false);
    expect(b2.alreadyFulfilled).toBe(true);
    expect(b3.alreadyFulfilled).toBe(true);

    const order = await (await get(`/api/v1/orders/${outTradeNo}`, token)).json() as { status: string; paidAt: string };
    expect(order.status).toBe('FULFILLED');
    const ent = await (await get('/api/v1/me/entitlement', token)).json() as { tier: string; validUntil: string };
    expect(ent.tier).toBe('PRO');
    expect(new Date(ent.validUntil).getTime()).toBe(t0 + 30 * DAY_MS);
  });

  it('回调/查单金额与订单 amount_fen 不符时拒绝发货、打 ERROR 且不改权益', async () => {
    const { token } = await login();
    const createRes = await post('/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token);
    const { outTradeNo } = (await createRes.json()) as { outTradeNo: string };

    const cb = await post('/api/v1/callbacks/sandbox', { outTradeNo, amountFen: 1 });
    expect(cb.status).toBe(400);

    // 沙箱侧以 1 分标记已扣款后，/sync 查单核对金额也应拒绝发货
    await post('/api/v1/sandbox/mark-paid', { outTradeNo, amountFen: 1 });
    const syncRes = await post(`/api/v1/orders/${outTradeNo}/sync`, {}, token);
    expect(syncRes.status).toBe(200);
    const synced = (await syncRes.json()) as { status: string; entitlement: { tier: string } };
    expect(synced.status).toBe('PAYING');
    expect(synced.entitlement.tier).toBe('FREE');
    const dbEnt = await sql<{ tier: string }[]>`SELECT e.tier FROM user_entitlements e JOIN orders o ON o.user_id = e.user_id WHERE o.out_trade_no = ${outTradeNo}`;
    expect(dbEnt[0]!.tier).toBe('FREE');
  });

  it('防掉单模型：mark-paid 只写渠道账本不动 orders；未收回调前订单仍 PAYING，主动 /sync 后幂等到账', async () => {
    const { token } = await login();
    const t0 = clock.nowEpochMs();
    const createRes = await post('/api/v1/orders', { productCode: 'PRO_YEAR', channel: 'ALIPAY' }, token);
    const { outTradeNo } = (await createRes.json()) as { outTradeNo: string };

    const markRes = await post('/api/v1/sandbox/mark-paid', { outTradeNo });
    expect(markRes.status).toBe(200);

    // 渠道已扣款，但商户未收到回调：订单本地状态与权益未变
    const beforeOrder = await (await get(`/api/v1/orders/${outTradeNo}`, token)).json() as { status: string };
    expect(beforeOrder.status).toBe('PAYING');
    const dbStatus = await sql<{ status: string; tier: string }[]>`
      SELECT o.status, e.tier FROM orders o JOIN user_entitlements e ON e.user_id = o.user_id
      WHERE o.out_trade_no = ${outTradeNo}
    `;
    expect(dbStatus[0]!.status).toBe('PAYING');
    expect(dbStatus[0]!.tier).toBe('FREE');

    // 主动 sync 查单成功 -> FULFILLED + 权益到账
    const syncRes = await post(`/api/v1/orders/${outTradeNo}/sync`, {}, token);
    expect(syncRes.status).toBe(200);
    const synced = (await syncRes.json()) as { status: string; entitlement: { tier: string; validUntil: string } };
    expect(synced.status).toBe('FULFILLED');
    expect(synced.entitlement.tier).toBe('PRO');
    expect(new Date(synced.entitlement.validUntil).getTime() - t0).toBe(365 * DAY_MS);

    // 重复 sync（终态不再重复查单发货）权益不叠加
    clock.advance(DAY_MS);
    const syncAgain = await (await post(`/api/v1/orders/${outTradeNo}/sync`, {}, token)).json() as { status: string; entitlement: { validUntil: string } };
    expect(syncAgain.status).toBe('FULFILLED');
    expect(new Date(syncAgain.entitlement.validUntil).getTime() - t0).toBe(365 * DAY_MS);
  });

  it('回调延迟/丢失场景：渠道已扣款后进入「我的」调 /me/entitlement 触发后台补偿自动到账', async () => {
    const { token } = await login();
    const t0 = clock.nowEpochMs();
    const createRes = await post('/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token);
    const { outTradeNo } = (await createRes.json()) as { outTradeNo: string };

    await post('/api/v1/sandbox/mark-paid', { outTradeNo });
    await get('/api/v1/me/entitlement', token);

    await vi.waitFor(
      async () => {
        const res = await get(`/api/v1/orders/${outTradeNo}`, token);
        const order = (await res.json()) as { status: string };
        expect(order.status).toBe('FULFILLED');
      },
      { timeout: 3000, interval: 20 },
    );

    const ent = await (await get('/api/v1/me/entitlement', token)).json() as { tier: string; validUntil: string };
    expect(ent.tier).toBe('PRO');
    expect(new Date(ent.validUntil).getTime() - t0).toBe(30 * DAY_MS);
  });

  it('ENABLE_SANDBOX_PAY 关闭或 production 默认环境下不挂载沙箱路由，且回调路径绝不带 JWT 拦截', async () => {
    const { token } = await login();
    const createRes = await post('/api/v1/orders', { productCode: 'PRO_MONTH', channel: 'WECHAT' }, token);
    const { outTradeNo } = (await createRes.json()) as { outTradeNo: string };

    const closedApp = createApp({
      databaseUrl: T05_DATABASE_URL,
      clock,
      jwtSecret: 't05-test-secret',
      enableSandboxPay: false,
    });
    const cbClosed = await closedApp.fetch(new Request('http://localhost/api/v1/callbacks/sandbox', {
      method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ outTradeNo }),
    }));
    expect(cbClosed.status).toBe(404);
    const mpClosed = await closedApp.fetch(new Request('http://localhost/api/v1/sandbox/mark-paid', {
      method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ outTradeNo }),
    }));
    expect(mpClosed.status).toBe(404);

    const prevNodeEnv = process.env.NODE_ENV;
    process.env.NODE_ENV = 'production';
    try {
      const prodDefaultApp = createApp({ databaseUrl: T05_DATABASE_URL, clock, jwtSecret: 't05-test-secret' });
      const prodCb = await prodDefaultApp.fetch(new Request('http://localhost/api/v1/callbacks/sandbox', {
        method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ outTradeNo }),
      }));
      expect(prodCb.status).toBe(404);
    } finally {
      process.env.NODE_ENV = prevNodeEnv;
    }
  });
});
