import { Hono } from 'hono';
import type postgres from 'postgres';
import { logger } from '../../logger';
import type { CreateAppOptions } from '../../app';
import { validateLeadInput } from './validation';
import type { EnterpriseDeliveryService } from './deliveries';

export const RATE_LIMIT_MESSAGE = '已收到提交，请勿重复操作';
export const SUCCESS_MESSAGE = '提交成功，顾问将在 1 个工作日内联系您';
const IP_WINDOW_INTERVAL = '1 minute';
const CONTENT_DEDUP_INTERVAL = '24 hours';

export function extractClientIp(headers: {
  get(name: string): string | null;
}): string {
  const forwarded = headers.get('x-forwarded-for');
  if (forwarded) {
    const first = forwarded.split(',')[0]?.trim();
    if (first) return first;
  }
  return headers.get('x-real-ip')?.trim() || '127.0.0.1';
}

type SubmitOutcome =
  | { kind: 'rate_limited' }
  | { kind: 'captcha_rejected' }
  | { kind: 'ok'; leadId: number; isNew: boolean; captchaRequired: boolean };

export function createEnterpriseRoutes(
  options: CreateAppOptions,
  sql: postgres.Sql,
  deliveryService: EnterpriseDeliveryService,
): Hono {
  const routes = new Hono();

  routes.post('/leads', async (c) => {
    const rawBody: unknown = await c.req.json().catch(() => null);
    const parsed = validateLeadInput(rawBody);
    if (!parsed.ok) {
      return c.json({ error: parsed.error, field: parsed.field }, 400);
    }
    const input = parsed.value;
    const clientIp = extractClientIp(c.req.raw.headers);
    const captchaEnabled =
      options.captchaEnabled ??
      process.env.ENTERPRISE_CAPTCHA_ENABLED === 'true';
    const verifyCaptcha =
      options.verifyCaptcha ?? ((token: string | undefined) => Boolean(token));

    const outcome: SubmitOutcome = await sql.begin(async (tx) => {
      // 固定顺序加事务级咨询锁，避免并发请求绕过 IP 限流或内容幂等
      await tx`SELECT pg_advisory_xact_lock(hashtext(${`lead_ip:${clientIp}`}))`;
      await tx`SELECT pg_advisory_xact_lock(hashtext(${`lead_contact:${input.contact_info}`}))`;

      const recentIpRows = await tx<{ id: string }[]>`
        SELECT id FROM enterprise_leads
        WHERE client_ip = ${clientIp}
          AND created_at > now() - ${IP_WINDOW_INTERVAL}::interval
        LIMIT 1
      `;
      if (recentIpRows.length > 0) {
        return { kind: 'rate_limited' };
      }

      const countRows = await tx<{ count: number }[]>`
        SELECT count(*)::int AS count FROM enterprise_leads
        WHERE client_ip = ${clientIp}
          AND created_at > now() - interval '24 hours'
      `;
      const priorIpCount = countRows[0]?.count ?? 0;
      const captchaRequired = priorIpCount >= 3;

      if (captchaEnabled && captchaRequired) {
        const tokenOk = await verifyCaptcha(input.captchaToken, clientIp);
        if (!tokenOk) {
          return { kind: 'captcha_rejected' };
        }
      }

      const existingRows = await tx<{ id: string }[]>`
        SELECT id FROM enterprise_leads
        WHERE contact_info = ${input.contact_info}
          AND company_name = ${input.company_name}
          AND contact_name = ${input.contact_name}
          AND headcount_range = ${input.headcount_range}
          AND COALESCE(notes, '') = COALESCE(${input.notes}, '')
          AND created_at > now() - ${CONTENT_DEDUP_INTERVAL}::interval
        ORDER BY id ASC
        LIMIT 1
      `;
      if (existingRows[0]) {
        return {
          kind: 'ok',
          leadId: Number(existingRows[0].id),
          isNew: false,
          captchaRequired,
        };
      }

      const leadRows = await tx<{ id: string }[]>`
        INSERT INTO enterprise_leads (
          company_name, contact_name, contact_info, headcount_range, notes, client_ip
        ) VALUES (
          ${input.company_name}, ${input.contact_name}, ${input.contact_info},
          ${input.headcount_range}, ${input.notes}, ${clientIp}
        )
        RETURNING id
      `;
      const leadId = Number(leadRows[0]!.id);

      await tx`
        INSERT INTO webhook_deliveries (lead_id, attempt_count, next_retry_at)
        VALUES (${leadId}, 0, now())
      `;

      return { kind: 'ok', leadId, isNew: true, captchaRequired };
    });

    if (outcome.kind === 'rate_limited') {
      return c.json(
        { error: RATE_LIMIT_MESSAGE, message: RATE_LIMIT_MESSAGE },
        429,
      );
    }
    if (outcome.kind === 'captcha_rejected') {
      return c.json(
        { error: '请先完成人机验证后再提交', captchaRequired: true },
        400,
      );
    }

    logger.info(
      { leadId: outcome.leadId, deduplicated: !outcome.isNew },
      'enterprise_lead_accepted',
    );
    // 仅新线索触发后台立即推送；内容幂等命中不重复推群，HTTP 响应不 await 推送结果
    if (outcome.isNew) {
      deliveryService.triggerNow(outcome.leadId);
    }
    return c.json(
      {
        lead_id: outcome.leadId,
        message: SUCCESS_MESSAGE,
        captchaRequired: outcome.captchaRequired,
      },
      201,
    );
  });

  return routes;
}
