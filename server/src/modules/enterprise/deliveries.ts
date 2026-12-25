import type postgres from 'postgres';
import { logger } from '../../logger';

/** 初始投递失败后的 3 次重试间隔：1m / 5m / 15m（总尝试次数上限 1 + 3 = 4） */
export const RETRY_DELAYS_MS = [60_000, 300_000, 900_000] as const;
export const MAX_TOTAL_ATTEMPTS = 1 + RETRY_DELAYS_MS.length;
export const WECOM_WEBHOOK_TIMEOUT_MS = 5000;

export interface EnterpriseDeliveryServiceOptions {
  sql: postgres.Sql;
  /** 企微群机器人 Webhook URL；空字符串表示不发起外网请求并直接标记投递完成 */
  webhookUrl?: string;
  requestTimeoutMs?: number;
  /** 预留系统告警钩子：3 次重试全部耗尽后触发 */
  onExhausted?: (info: {
    deliveryId: number;
    leadId: number;
    lastError: string;
  }) => void;
}

export interface EnterpriseDeliveryService {
  /** 事务提交后立即在后台异步触发一次投递（非阻塞，HTTP 响应不等待企微网络） */
  triggerNow(leadId: number): void;
  /** 扫描 next_retry_at <= now 且未投递完成的记录进行投递；now 可注入驱动重试测试 */
  processDueDeliveries(now?: Date): Promise<number>;
}

interface DeliveryWithLeadRow {
  delivery_id: number;
  attempt_count: number;
  delivered_at: Date | null;
  lead_id: number;
  company_name: string;
  contact_name: string;
  contact_info: string;
  headcount_range: string;
  notes: string | null;
  created_at: Date;
}

export function buildLeadMarkdown(lead: {
  company_name: string;
  contact_name: string;
  contact_info: string;
  headcount_range: string;
  notes: string | null;
  created_at: Date;
}): string {
  const notes =
    lead.notes && lead.notes.trim().length > 0 ? lead.notes : '未填写';
  return [
    '**新企业咨询线索（MVP）**',
    `公司：<font color="comment">${lead.company_name}</font>`,
    `联系人：${lead.contact_name}（${lead.contact_info}）`,
    `预计人数：${lead.headcount_range} 人`,
    `需求：${notes}`,
    `提交时间：${lead.created_at.toISOString()}`,
  ].join('\n');
}

export function createEnterpriseDeliveryService(
  options: EnterpriseDeliveryServiceOptions,
): EnterpriseDeliveryService {
  const { sql } = options;
  const webhookUrl = (
    options.webhookUrl ?? process.env.WECOM_WEBHOOK_URL ?? ''
  ).trim();
  const timeoutMs = options.requestTimeoutMs ?? WECOM_WEBHOOK_TIMEOUT_MS;
  const inFlight = new Set<number>();

  async function attemptById(
    deliveryId: number,
    baseTime: Date = new Date(),
  ): Promise<boolean> {
    if (inFlight.has(deliveryId)) return false;
    inFlight.add(deliveryId);
    try {
      const rows = await sql<DeliveryWithLeadRow[]>`
        SELECT d.id AS delivery_id, d.attempt_count, d.delivered_at,
               l.id AS lead_id, l.company_name, l.contact_name, l.contact_info,
               l.headcount_range, l.notes, l.created_at
        FROM webhook_deliveries d
        JOIN enterprise_leads l ON l.id = d.lead_id
        WHERE d.id = ${deliveryId}
      `;
      const row = rows[0];
      if (
        !row ||
        row.delivered_at !== null ||
        row.attempt_count >= MAX_TOTAL_ATTEMPTS
      ) {
        return false;
      }

      // 未配置 WECOM_WEBHOOK_URL：绝不伪造投递完成，保持待投递并推迟 5 分钟再查，不消耗 attempt_count
      if (!webhookUrl) {
        const nextRetryAt = new Date(baseTime.getTime() + 5 * 60_000);
        await sql`
          UPDATE webhook_deliveries
          SET last_error = 'WECOM_WEBHOOK_URL 未配置',
              next_retry_at = ${nextRetryAt}
          WHERE id = ${deliveryId} AND delivered_at IS NULL
        `;
        logger.warn(
          { leadId: Number(row.lead_id), deliveryId, nextRetryAt },
          'wecom_webhook_not_configured_kept_pending',
        );
        return false;
      }

      const content = buildLeadMarkdown(row);
      let errorMessage: string | null = null;

      try {
        const response = await fetch(webhookUrl, {
          method: 'POST',
          headers: { 'content-type': 'application/json' },
          body: JSON.stringify({
            msgtype: 'markdown',
            markdown: { content },
          }),
          signal: AbortSignal.timeout(timeoutMs),
        });

        if (!response.ok) {
          errorMessage = `HTTP ${response.status}`;
        } else {
          const payload = (await response.json().catch(() => null)) as {
            errcode?: unknown;
            errmsg?: unknown;
          } | null;
          if (payload && payload.errcode === 0) {
            await sql`
              UPDATE webhook_deliveries
              SET attempt_count = attempt_count + 1,
                  delivered_at = now(),
                  last_error = NULL
              WHERE id = ${deliveryId} AND delivered_at IS NULL
            `;
            logger.info(
              { leadId: Number(row.lead_id), deliveryId },
              'wecom_webhook_delivered',
            );
            return true;
          }
          errorMessage = `errcode=${String(payload?.errcode ?? 'invalid_response')} errmsg=${String(payload?.errmsg ?? '')}`;
        }
      } catch (err) {
        errorMessage = err instanceof Error ? err.message : String(err);
      }

      const nextAttemptCount = row.attempt_count + 1;
      const delayMs =
        nextAttemptCount <= RETRY_DELAYS_MS.length
          ? RETRY_DELAYS_MS[nextAttemptCount - 1]!
          : null;

      if (delayMs !== null) {
        const nextRetryAt = new Date(baseTime.getTime() + delayMs);
        await sql`
          UPDATE webhook_deliveries
          SET attempt_count = ${nextAttemptCount},
              last_error = ${errorMessage},
              next_retry_at = ${nextRetryAt}
          WHERE id = ${deliveryId}
        `;
      } else {
        await sql`
          UPDATE webhook_deliveries
          SET attempt_count = ${nextAttemptCount},
              last_error = ${errorMessage}
          WHERE id = ${deliveryId}
        `;
      }

      if (nextAttemptCount >= MAX_TOTAL_ATTEMPTS) {
        logger.error(
          {
            deliveryId,
            leadId: Number(row.lead_id),
            attemptCount: nextAttemptCount,
            lastError: errorMessage,
          },
          'wecom_webhook_delivery_exhausted',
        );
        options.onExhausted?.({
          deliveryId,
          leadId: Number(row.lead_id),
          lastError: errorMessage ?? 'unknown error',
        });
      } else {
        logger.warn(
          {
            deliveryId,
            leadId: Number(row.lead_id),
            attemptCount: nextAttemptCount,
            nextRetryDelayMs: delayMs,
            lastError: errorMessage,
          },
          'wecom_webhook_delivery_retry_scheduled',
        );
      }
      return false;
    } finally {
      inFlight.delete(deliveryId);
    }
  }

  return {
    triggerNow(leadId: number): void {
      setImmediate(() => {
        sql<{ id: number }[]>`
          SELECT id FROM webhook_deliveries WHERE lead_id = ${leadId}
        `
          .then((rows) => {
            const id = rows[0]?.id;
            if (id !== undefined) return attemptById(Number(id));
            return undefined;
          })
          .catch((err) => {
            logger.error({ err, leadId }, 'wecom_webhook_trigger_failed');
          });
      });
    },

    async processDueDeliveries(now: Date = new Date()): Promise<number> {
      const dueRows = await sql<{ id: number }[]>`
        SELECT id FROM webhook_deliveries
        WHERE delivered_at IS NULL
          AND attempt_count < ${MAX_TOTAL_ATTEMPTS}
          AND next_retry_at <= ${now}
        ORDER BY next_retry_at ASC, id ASC
        LIMIT 50
      `;
      if (dueRows.length === 0) return 0;
      await Promise.all(
        dueRows.map((r) => attemptById(Number(r.id), now)),
      );
      return dueRows.length;
    },
  };
}
