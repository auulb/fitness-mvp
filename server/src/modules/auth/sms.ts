import { createHash, randomInt } from 'node:crypto';
import type postgres from 'postgres';
import { logger } from '../../logger';

export interface SmsSender {
  send(phone: string, code: string): Promise<void>;
}

/** 默认短信通道：未配置真实短信服务商前打印日志（生产配置 SMS_PROVIDER 后可替换为阿里云/腾讯云实现）。 */
export class ConsoleSmsSender implements SmsSender {
  async send(phone: string, code: string): Promise<void> {
    logger.info({ phone, code }, 'sms_verification_code_dispatched');
  }
}

export const SMS_CODE_TTL_MS = 5 * 60 * 1000;
export const SMS_RESEND_INTERVAL_MS = 60 * 1000;
export const SMS_DAILY_LIMIT = 10;
export const SMS_DAILY_WINDOW_MS = 24 * 60 * 60 * 1000;
export const PHONE_RE = /^1[3-9]\d{9}$/;

export function hashSmsCode(phone: string, code: string): string {
  return createHash('sha256').update(`${phone}:${code}`).digest('hex');
}

export type SmsSendResult =
  | { kind: 'ok'; code: string; resendAfter: number; expiresIn: number }
  | { kind: 'invalid_phone' }
  | { kind: 'rate_limited'; reason: 'interval' | 'daily'; resendAfter: number };

export async function issueSmsCode(
  sql: postgres.Sql,
  phone: string,
  nowMs: number,
  sender: SmsSender,
  codeGenerator: () => string = () =>
    String(randomInt(0, 1_000_000)).padStart(6, '0'),
): Promise<SmsSendResult> {
  if (!PHONE_RE.test(phone)) return { kind: 'invalid_phone' };

  const code = codeGenerator();
  const nowDate = new Date(nowMs);
  const expiresAt = new Date(nowMs + SMS_CODE_TTL_MS);
  const resendWindowStart = new Date(nowMs - SMS_RESEND_INTERVAL_MS);
  const dailyWindowStart = new Date(nowMs - SMS_DAILY_WINDOW_MS);

  const outcome = await sql.begin(async (tx) => {
    await tx`SELECT pg_advisory_xact_lock(hashtext(${`sms_send:${phone}`}))`;

    const recent = await tx<{ created_at: Date }[]>`
      SELECT created_at FROM sms_codes
      WHERE phone = ${phone} AND created_at > ${resendWindowStart}
      ORDER BY created_at DESC LIMIT 1
    `;
    if (recent[0]) {
      const elapsed = nowMs - new Date(recent[0].created_at).getTime();
      const retry = Math.max(1, Math.ceil((SMS_RESEND_INTERVAL_MS - elapsed) / 1000));
      return { kind: 'rate_limited' as const, reason: 'interval' as const, resendAfter: retry };
    }

    const dailyRows = await tx<{ count: string }[]>`
      SELECT count(*)::text AS count FROM sms_codes
      WHERE phone = ${phone} AND created_at > ${dailyWindowStart}
    `;
    if (Number(dailyRows[0]?.count ?? '0') >= SMS_DAILY_LIMIT) {
      return { kind: 'rate_limited' as const, reason: 'daily' as const, resendAfter: 3600 };
    }

    await tx`
      INSERT INTO sms_codes (phone, code_hash, expires_at, created_at)
      VALUES (${phone}, ${hashSmsCode(phone, code)}, ${expiresAt}, ${nowDate})
    `;
    return { kind: 'ok' as const };
  });

  if (outcome.kind === 'rate_limited') return outcome;

  await sender.send(phone, code);
  logger.info({ phone }, 'sms_code_issued');
  return {
    kind: 'ok',
    code,
    resendAfter: SMS_RESEND_INTERVAL_MS / 1000,
    expiresIn: SMS_CODE_TTL_MS / 1000,
  };
}

export type SmsVerifyResult =
  | { kind: 'ok' }
  | { kind: 'invalid_code' };

/** 校验并在成功时原子消费验证码（一次性失效）；过期或错误码拒绝。 */
export async function consumeSmsCode(
  tx: postgres.TransactionSql,
  phone: string,
  code: string,
  nowMs: number,
): Promise<SmsVerifyResult> {
  const nowDate = new Date(nowMs);
  const inputHash = hashSmsCode(phone, code);
  const rows = await tx<
    { id: string; code_hash: string; expires_at: Date; used_at: Date | null }[]
  >`
    SELECT id, code_hash, expires_at, used_at FROM sms_codes
    WHERE phone = ${phone}
      AND used_at IS NULL
      AND expires_at > ${nowDate}
    ORDER BY created_at DESC, id DESC
    LIMIT 10
  `;
  const matched = rows.find((r) => r.code_hash === inputHash);
  if (matched) {
    await tx`UPDATE sms_codes SET used_at = ${nowDate} WHERE id = ${matched.id}`;
    return { kind: 'ok' };
  }

  // 未命中时累加最新一条未使用验证码的错误尝试次数
  const latest = await tx<{ id: string }[]>`
    SELECT id FROM sms_codes
    WHERE phone = ${phone} AND used_at IS NULL
    ORDER BY created_at DESC, id DESC LIMIT 1
  `;
  if (latest[0]) {
    await tx`UPDATE sms_codes SET attempts = attempts + 1 WHERE id = ${latest[0].id}`;
  }
  return { kind: 'invalid_code' };
}
