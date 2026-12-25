import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import { createServer, type Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import postgres from 'postgres';
import { createApp } from '../src/app';
import { createEnterpriseDeliveryService } from '../src/modules/enterprise/deliveries';
import { runMigrations } from '../src/migrate';
import { ensureDatabaseExists } from './helpers/test-db';

const DEFAULT_T09_DATABASE_URL =
  'postgresql://postgres@127.0.0.1:55432/fitness_test_t09';
const databaseUrl =
  process.env.TEST_DATABASE_URL ??
  process.env.DATABASE_URL ??
  DEFAULT_T09_DATABASE_URL;

type WebhookMode = 'ok' | 'fail500' | 'hang' | 'script';

let sql: postgres.Sql;
let webhookServer: Server;
let webhookUrl: string;
let webhookMode: WebhookMode;
let scriptedResponses: Array<{ status: number; body: unknown }>;
let webhookBodies: Array<Record<string, unknown>>;
let app: ReturnType<typeof createApp>;

const VALID_LEAD = {
  company_name: '星河科技有限公司',
  contact_name: '王经理',
  contact_info: '13812345678',
  headcount_range: '50-200',
  notes: '希望做员工体能提升活动',
};

async function postLead(
  overrides: Record<string, unknown> = {},
  ip = '203.0.113.10',
): Promise<Response> {
  return app.fetch(
    new Request('http://localhost/api/v1/enterprise/leads', {
      method: 'POST',
      headers: {
        'content-type': 'application/json',
        'x-forwarded-for': ip,
      },
      body: JSON.stringify({ ...VALID_LEAD, ...overrides }),
    }),
  );
}

beforeAll(async () => {
  await ensureDatabaseExists(databaseUrl);
  await runMigrations({ databaseUrl });

  webhookServer = createServer((req, res) => {
    let raw = '';
    req.on('data', (chunk) => {
      raw += chunk;
    });
    req.on('end', () => {
      try {
        webhookBodies.push(JSON.parse(raw) as Record<string, unknown>);
      } catch {
        webhookBodies.push({ raw });
      }
      if (webhookMode === 'hang') {
        // 永不响应，直到客户端 AbortSignal 超时断开
        req.on('close', () => res.destroy());
        return;
      }
      if (webhookMode === 'script') {
        const next = scriptedResponses.shift() ?? {
          status: 200,
          body: { errcode: 0, errmsg: 'ok' },
        };
        res.writeHead(next.status, { 'content-type': 'application/json' });
        res.end(JSON.stringify(next.body));
        return;
      }
      if (webhookMode === 'fail500') {
        res.writeHead(500, { 'content-type': 'application/json' });
        res.end(JSON.stringify({ errcode: 1, errmsg: 'mock failure' }));
        return;
      }
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ errcode: 0, errmsg: 'ok' }));
    });
  });
  await new Promise<void>((resolve) =>
    webhookServer.listen(0, '127.0.0.1', () => resolve()),
  );
  const port = (webhookServer.address() as AddressInfo).port;
  webhookUrl = `http://127.0.0.1:${port}/webhook`;

  sql = postgres(databaseUrl, { max: 5, onnotice: () => {} });
});

beforeEach(async () => {
  webhookMode = 'ok';
  scriptedResponses = [];
  webhookBodies = [];
  // 不重置序列，避免后台尚在途中的请求写入后续测试复用的 id
  await sql`DELETE FROM webhook_deliveries`;
  await sql`DELETE FROM enterprise_leads`;
  app = createApp({
    sql,
    wecomWebhookUrl: webhookUrl,
    startRetryWorker: false,
  });
});

afterAll(async () => {
  if (sql) await sql.end({ timeout: 5 });
  if (webhookServer) {
    webhookServer.closeAllConnections();
    await new Promise<void>((resolve) => webhookServer.close(() => resolve()));
  }
});

describe('POST /api/v1/enterprise/leads 字段校验公开接缝（规格 6.2）', () => {
  it('公司名去首尾空格后 2–60 字：1 字拒、2 字过、首尾空格入库前去除', async () => {
    const tooShort = await postLead({ company_name: '甲' }, '203.0.113.11');
    expect(tooShort.status).toBe(400);

    const trimmedTooShort = await postLead(
      { company_name: ' 甲 ' },
      '203.0.113.12',
    );
    expect(trimmedTooShort.status).toBe(400);

    const ok = await postLead({ company_name: ' 星河 ' }, '203.0.113.13');
    expect(ok.status).toBe(201);
    const body = (await ok.json()) as { lead_id: number; message: string };
    expect(body.lead_id).toBeGreaterThan(0);
    expect(body.message).toContain('1 个工作日');

    const rows = await sql<{ company_name: string }[]>`
      SELECT company_name FROM enterprise_leads WHERE id = ${body.lead_id}
    `;
    expect(rows[0]?.company_name).toBe('星河');
  });

  it('电话/微信：12345678901 拒、13812345678 过、wx_fitness01 过，长度 5–40', async () => {
    expect((await postLead({ contact_info: '12345678901' }, '203.0.113.21')).status).toBe(400);
    expect((await postLead({ contact_info: '138123456781' }, '203.0.113.22')).status).toBe(400);
    expect((await postLead({ contact_info: '1234' }, '203.0.113.23')).status).toBe(400);
    expect((await postLead({ contact_info: 'w'.repeat(41) }, '203.0.113.24')).status).toBe(400);
    expect((await postLead({ contact_info: '13812345678' }, '203.0.113.25')).status).toBe(201);
    expect((await postLead({ contact_info: 'wx_fitness01' }, '203.0.113.26')).status).toBe(201);
  });

  it('联系人、人数枚举与备注边界：非法联系人/人数拒，备注 501 字拒、500 字过', async () => {
    expect((await postLead({ contact_name: '' }, '203.0.113.31')).status).toBe(400);
    expect((await postLead({ contact_name: '联'.repeat(31) }, '203.0.113.32')).status).toBe(400);
    expect((await postLead({ headcount_range: '10-20' }, '203.0.113.33')).status).toBe(400);
    expect((await postLead({ notes: '备'.repeat(501) }, '203.0.113.34')).status).toBe(400);
    expect((await postLead({ notes: '备'.repeat(500) }, '203.0.113.35')).status).toBe(201);
  });
});

describe('POST /api/v1/enterprise/leads 防刷与幂等公开接缝', () => {
  it('同一 IP 60 秒内第二次提交返回 429 与友好提示', async () => {
    const first = await postLead({}, '198.51.100.1');
    expect(first.status).toBe(201);

    const second = await postLead(
      { contact_info: '13912345678' },
      '198.51.100.1',
    );
    expect(second.status).toBe(429);
    const body = (await second.json()) as { message?: string; error?: string };
    expect(`${body.message ?? ''}${body.error ?? ''}`).toContain(
      '已收到提交，请勿重复操作',
    );
  });

  it('同 contact_info 且字段完全相同 24h 内不同 IP 重提交返回同 lead_id，不重复插行、不重复推群', async () => {
    const first = await postLead({}, '198.51.100.2');
    expect(first.status).toBe(201);
    const firstBody = (await first.json()) as { lead_id: number };

    // 给后台立即投递留出完成时间（第一次失败或未触发重试也不影响投递记录唯一性）
    const duplicate = await postLead({}, '198.51.100.3');
    expect(duplicate.status).toBe(201);
    const dupBody = (await duplicate.json()) as { lead_id: number };
    expect(dupBody.lead_id).toBe(firstBody.lead_id);

    const leadRows = await sql`
      SELECT id FROM enterprise_leads WHERE contact_info = ${VALID_LEAD.contact_info}
    `;
    expect(leadRows.length).toBe(1);
    const deliveries = await sql`
      SELECT lead_id FROM webhook_deliveries WHERE lead_id = ${firstBody.lead_id}
    `;
    expect(deliveries.length).toBe(1);

    // 同 contact_info 但字段不同（备注不同）不属于完全相同幂等，应生成新线索
    const changedNotes = await postLead(
      { notes: '补充：希望安排周五晚上' },
      '198.51.100.4',
    );
    expect(changedNotes.status).toBe(201);
    const changedBody = (await changedNotes.json()) as { lead_id: number };
    expect(changedBody.lead_id).not.toBe(firstBody.lead_id);
  });

  it('单 IP 单日提交 >3 次响应 captchaRequired=true，配置开启后强制校验 captchaToken', async () => {
    const ip = '198.51.100.9';
    for (let i = 0; i < 3; i++) {
      await sql`
        INSERT INTO enterprise_leads (company_name, contact_name, contact_info, headcount_range, client_ip, created_at)
        VALUES ('历史公司', '李经理', ${`wx_history_${i}`}, '20-50', ${ip}, now() - interval '2 hours')
      `;
    }

    const fourth = await postLead({ contact_info: 'wx_fitness01' }, ip);
    expect(fourth.status).toBe(201);
    expect(((await fourth.json()) as { captchaRequired: boolean }).captchaRequired).toBe(true);

    // 默认不强制验证码（仅标记）；开启配置后走 captchaToken 校验钩子
    const captchaApp = createApp({
      sql,
      wecomWebhookUrl: webhookUrl,
      startRetryWorker: false,
      captchaEnabled: true,
      verifyCaptcha: (token) => token === 'slider-ok',
    });

    for (let i = 0; i < 4; i++) {
      await sql`
        INSERT INTO enterprise_leads (company_name, contact_name, contact_info, headcount_range, client_ip, created_at)
        VALUES ('历史公司', '李经理', ${`wx_hist_c_${i}`}, '20-50', '198.51.100.7', now() - interval '2 hours')
      `;
    }
    const blocked = await captchaApp.fetch(
      new Request('http://localhost/api/v1/enterprise/leads', {
        method: 'POST',
        headers: { 'content-type': 'application/json', 'x-forwarded-for': '198.51.100.7' },
        body: JSON.stringify({ ...VALID_LEAD, contact_info: 'wx_no_captcha' }),
      }),
    );
    expect(blocked.status).toBe(400);

    // 另一个 IP 达到第 4 次并携带合法 captchaToken 后通过
    for (let i = 0; i < 4; i++) {
      await sql`
        INSERT INTO enterprise_leads (company_name, contact_name, contact_info, headcount_range, client_ip, created_at)
        VALUES ('历史公司', '李经理', ${`wx_hist_b_${i}`}, '20-50', '198.51.100.8', now() - interval '2 hours')
      `;
    }
    const passed = await captchaApp.fetch(
      new Request('http://localhost/api/v1/enterprise/leads', {
        method: 'POST',
        headers: { 'content-type': 'application/json', 'x-forwarded-for': '198.51.100.8' },
        body: JSON.stringify({ ...VALID_LEAD, captchaToken: 'slider-ok' }),
      }),
    );
    expect(passed.status).toBe(201);
  });
});

interface DeliveryRow {
  id: number;
  lead_id: string | number;
  attempt_count: number;
  next_retry_at: Date;
  last_error: string | null;
  delivered_at: Date | null;
}

async function getDelivery(leadId: number): Promise<DeliveryRow | undefined> {
  const rows = await sql<DeliveryRow[]>`
    SELECT id, lead_id, attempt_count, next_retry_at, last_error, delivered_at
    FROM webhook_deliveries WHERE lead_id = ${leadId}
  `;
  return rows[0];
}

async function waitFor(
  predicate: () => Promise<boolean>,
  timeoutMs = 4000,
): Promise<void> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (await predicate()) return;
    await new Promise((r) => setTimeout(r, 30));
  }
  throw new Error('等待异步条件超时');
}

describe('企微 Webhook 异步投递与重试公开接缝', () => {
  it('Webhook 不可达时 POST 仍在 300ms 内返回 201，线索落库且有 pending 投递记录', async () => {
    const unreachableApp = createApp({
      sql,
      wecomWebhookUrl: 'http://127.0.0.1:1/unreachable',
      startRetryWorker: false,
    });
    const start = performance.now();
    const res = await unreachableApp.fetch(
      new Request('http://localhost/api/v1/enterprise/leads', {
        method: 'POST',
        headers: { 'content-type': 'application/json', 'x-forwarded-for': '203.0.113.200' },
        body: JSON.stringify(VALID_LEAD),
      }),
    );
    const elapsedMs = performance.now() - start;

    expect(res.status).toBe(201);
    const body = (await res.json()) as { lead_id: number };
    expect(elapsedMs).toBeLessThan(300);
    console.log(`[11.2 指标] Webhook 不可达时 POST 响应耗时: ${elapsedMs.toFixed(1)}ms (<300ms)`);

    const leads = await sql<{ status: string }[]>`
      SELECT status FROM enterprise_leads WHERE id = ${body.lead_id}
    `;
    expect(leads[0]?.status).toBe('NEW');
    const delivery = await getDelivery(body.lead_id);
    expect(delivery).toBeDefined();
    expect(delivery!.delivered_at).toBeNull();
  });

  it('Webhook 地址挂起不响应时 POST 依然 <300ms 返回 201（不阻塞在企微网络）', async () => {
    webhookMode = 'hang';
    const start = performance.now();
    const res = await postLead({}, '203.0.113.201');
    const elapsedMs = performance.now() - start;
    expect(res.status).toBe(201);
    expect(elapsedMs).toBeLessThan(300);
    console.log(`[11.2 指标] Webhook 挂起时 POST 响应耗时: ${elapsedMs.toFixed(1)}ms (<300ms)`);
    await new Promise((r) => setTimeout(r, 100));
  });

  it('首次 500 后续 errcode=0：立即尝试失败记 last_error，1m 到期重试后 delivered_at 非空且 Markdown 含模板字段', async () => {
    webhookMode = 'script';
    scriptedResponses = [
      { status: 500, body: { errcode: 1, errmsg: 'server error' } },
      { status: 200, body: { errcode: 0, errmsg: 'ok' } },
    ];

    const res = await postLead(
      { notes: undefined },
      '203.0.113.202',
    );
    expect(res.status).toBe(201);
    const { lead_id: leadId } = (await res.json()) as { lead_id: number };

    await waitFor(async () => (await getDelivery(leadId))?.attempt_count === 1);
    const afterFirst = await getDelivery(leadId);
    expect(afterFirst?.delivered_at).toBeNull();
    expect(afterFirst?.last_error).toBeTruthy();
    const delayMs = afterFirst!.next_retry_at.getTime() - Date.now();
    expect(delayMs).toBeGreaterThan(50_000);
    expect(delayMs).toBeLessThanOrEqual(65_000);

    const service = createEnterpriseDeliveryService({ sql, webhookUrl });

    // 尚未到 1 分钟：不投递
    const tooEarly = await service.processDueDeliveries(
      new Date(afterFirst!.next_retry_at.getTime() - 1000),
    );
    expect(tooEarly).toBe(0);
    expect(webhookBodies.length).toBe(1);

    // 到 1 分钟后驱动：投递成功
    const processed = await service.processDueDeliveries(
      new Date(afterFirst!.next_retry_at.getTime() + 1000),
    );
    expect(processed).toBe(1);

    const afterRetry = await getDelivery(leadId);
    expect(afterRetry?.delivered_at).not.toBeNull();
    expect(afterRetry?.last_error).toBeNull();
    expect(webhookBodies.length).toBe(2);

    const msg = webhookBodies[1] as {
      msgtype: string;
      markdown: { content: string };
    };
    expect(msg.msgtype).toBe('markdown');
    expect(msg.markdown.content).toContain('新企业咨询线索（MVP）');
    expect(msg.markdown.content).toContain(VALID_LEAD.company_name);
    expect(msg.markdown.content).toContain(VALID_LEAD.contact_name);
    expect(msg.markdown.content).toContain(VALID_LEAD.contact_info);
    expect(msg.markdown.content).toContain(VALID_LEAD.headcount_range);
    expect(msg.markdown.content).toContain('未填写');
  });

  it('持续失败（含 HTTP 200 但 errcode!=0）按 1m/5m/15m 重试 3 次后停止，线索仍在库', async () => {
    webhookMode = 'script';
    // 第 1 次 HTTP 200 但 errcode!=0 判失败；后续 HTTP 500
    scriptedResponses = [
      { status: 200, body: { errcode: 40014, errmsg: 'invalid webhook url' } },
      { status: 500, body: { errcode: 1, errmsg: 'fail2' } },
      { status: 500, body: { errcode: 1, errmsg: 'fail3' } },
      { status: 500, body: { errcode: 1, errmsg: 'fail4' } },
    ];
    webhookMode = 'script';
    const res = await postLead({}, '203.0.113.203');
    expect(res.status).toBe(201);
    const { lead_id: leadId } = (await res.json()) as { lead_id: number };

    await waitFor(async () => (await getDelivery(leadId))?.attempt_count === 1);
    expect((await getDelivery(leadId))?.last_error).toContain('errcode');

    const service = createEnterpriseDeliveryService({ sql, webhookUrl });

    // 剩余 3 次重试的预期间隔：5m、15m、（15m 后第 3 次重试失败即停止）
    const expectedIntervalsMs = [5 * 60_000, 15 * 60_000];
    let cursor = (await getDelivery(leadId))!.next_retry_at;
    // 第 1 次重试（总第 2 次尝试）
    await service.processDueDeliveries(new Date(cursor.getTime() + 500));
    let row = (await getDelivery(leadId))!;
    expect(row.attempt_count).toBe(2);
    expect(row.delivered_at).toBeNull();
    let intervalMs = row.next_retry_at.getTime() - cursor.getTime();
    expect(intervalMs).toBeGreaterThan(expectedIntervalsMs[0]! - 10_000);
    expect(intervalMs).toBeLessThanOrEqual(expectedIntervalsMs[0]! + 5_000);

    // 第 2 次重试（总第 3 次尝试）→ 间隔 15m
    cursor = row.next_retry_at;
    await service.processDueDeliveries(new Date(cursor.getTime() + 500));
    row = (await getDelivery(leadId))!;
    expect(row.attempt_count).toBe(3);
    intervalMs = row.next_retry_at.getTime() - cursor.getTime();
    expect(intervalMs).toBeGreaterThan(expectedIntervalsMs[1]! - 10_000);
    expect(intervalMs).toBeLessThanOrEqual(expectedIntervalsMs[1]! + 5_000);

    // 第 3 次重试（总第 4 次尝试）→ 彻底停止
    cursor = row.next_retry_at;
    await service.processDueDeliveries(new Date(cursor.getTime() + 500));
    row = (await getDelivery(leadId))!;
    expect(row.attempt_count).toBe(4);
    expect(row.delivered_at).toBeNull();

    // 再次驱动未来时间也不再重试（首次尝试 1 + 重试 3 = 4 次请求）
    const more = await service.processDueDeliveries(
      new Date(cursor.getTime() + 10 * 24 * 3600 * 1000),
    );
    expect(more).toBe(0);
    expect(webhookBodies.length).toBe(4);

    const leads = await sql`SELECT id FROM enterprise_leads WHERE id = ${leadId}`;
    expect(leads.length).toBe(1);
  });

  it('未配置 WECOM_WEBHOOK_URL 时不外发且保持待投递（记录未配置原因）；env 配置时自动读取并投递', async () => {
    const noHookApp = createApp({
      sql,
      wecomWebhookUrl: '',
      startRetryWorker: false,
    });
    const res = await noHookApp.fetch(
      new Request('http://localhost/api/v1/enterprise/leads', {
        method: 'POST',
        headers: { 'content-type': 'application/json', 'x-forwarded-for': '203.0.113.204' },
        body: JSON.stringify({ ...VALID_LEAD, contact_info: 'wx_nohook' }),
      }),
    );
    expect(res.status).toBe(201);
    const { lead_id: leadId } = (await res.json()) as { lead_id: number };
    // 等待 triggerNow 后台执行一次后，断言未写 delivered_at 且记录了未配置原因
    await waitFor(async () => (await getDelivery(leadId))?.last_error != null);
    const pendingDelivery = await getDelivery(leadId);
    expect(pendingDelivery?.delivered_at).toBeNull();
    expect(pendingDelivery?.last_error).toContain('WECOM_WEBHOOK_URL');
    expect(pendingDelivery?.attempt_count).toBe(0);
    expect(webhookBodies.length).toBe(0);

    const prevEnv = process.env.WECOM_WEBHOOK_URL;
    process.env.WECOM_WEBHOOK_URL = webhookUrl;
    try {
      const envApp = createApp({ sql, startRetryWorker: false });
      const envRes = await envApp.fetch(
        new Request('http://localhost/api/v1/enterprise/leads', {
          method: 'POST',
          headers: { 'content-type': 'application/json', 'x-forwarded-for': '203.0.113.205' },
          body: JSON.stringify({ ...VALID_LEAD, contact_info: 'wx_envhook' }),
        }),
      );
      expect(envRes.status).toBe(201);
      await waitFor(() => Promise.resolve(webhookBodies.length >= 1));
    } finally {
      if (prevEnv === undefined) delete process.env.WECOM_WEBHOOK_URL;
      else process.env.WECOM_WEBHOOK_URL = prevEnv;
    }
  });
});
