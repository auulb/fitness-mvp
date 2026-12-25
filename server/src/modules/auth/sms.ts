import { createHash, createHmac, randomInt } from 'node:crypto';
import type postgres from 'postgres';
import { logger } from '../../logger';

export interface SmsSender {
  send(phone: string, code: string): Promise<void>;
}

/** 非生产默认控制台短信通道：日志中的验证码打码脱敏，绝不输出明文。 */
export class ConsoleSmsSender implements SmsSender {
  async send(phone: string, code: string): Promise<void> {
    const masked = code.length >= 2 ? `${code.slice(0, 2)}****` : '****';
    logger.info({ phone, codeMasked: masked }, 'sms_verification_code_dispatched_console');
  }
}

export interface TencentSmsConfig {
  secretId: string;
  secretKey: string;
  sdkAppId: string;
  signName: string;
  templateId: string;
  region?: string;
  endpoint?: string;
  fetchImpl?: typeof fetch;
}

/** 腾讯云 SMS v3（TC3-HMAC-SHA256 签名）真实发送实现。 */
export class TencentSmsSender implements SmsSender {
  private readonly fetchImpl: typeof fetch;
  constructor(private readonly config: TencentSmsConfig) {
    this.fetchImpl =
      config.fetchImpl ??
      ((input: Parameters<typeof fetch>[0], init?: Parameters<typeof fetch>[1]) => fetch(input, init));
  }

  async send(phone: string, code: string): Promise<void> {
    const host = 'sms.tencentcloudapi.com';
    const endpoint = this.config.endpoint ?? `https://${host}/`;
    const service = 'sms';
    const version = '2021-01-11';
    const action = 'SendSms';
    const region = this.config.region ?? 'ap-guangzhou';
    const timestamp = Math.floor(Date.now() / 1000);
    const date = new Date(timestamp * 1000).toISOString().slice(0, 10);
    const payload = JSON.stringify({
      PhoneNumberSet: [phone.startsWith('+') ? phone : `+86${phone}`],
      SmsSdkAppId: this.config.sdkAppId,
      SignName: this.config.signName,
      TemplateId: this.config.templateId,
      TemplateParamSet: [code],
    });

    const hashedPayload = createHash('sha256').update(payload, 'utf8').digest('hex');
    const canonicalHeaders = `content-type:application/json; charset=utf-8\nhost:${host}\n`;
    const signedHeaders = 'content-type;host';
    const canonicalRequest = `POST\n/\n\n${canonicalHeaders}\n${signedHeaders}\n${hashedPayload}`;
    const credentialScope = `${date}/${service}/tc3_request`;
    const stringToSign = `TC3-HMAC-SHA256\n${timestamp}\n${credentialScope}\n${createHash('sha256').update(canonicalRequest, 'utf8').digest('hex')}`;
    const hmac = (key: string | Buffer, data: string) => createHmac('sha256', key).update(data, 'utf8').digest();
    const secretDate = hmac(`TC3${this.config.secretKey}`, date);
    const secretService = hmac(secretDate, service);
    const secretSigning = hmac(secretService, 'tc3_request');
    const signature = createHmac('sha256', secretSigning).update(stringToSign, 'utf8').digest('hex');
    const authorization =
      `TC3-HMAC-SHA256 Credential=${this.config.secretId}/${credentialScope}, ` +
      `SignedHeaders=${signedHeaders}, Signature=${signature}`;

    const res = await this.fetchImpl(endpoint, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json; charset=utf-8',
        Authorization: authorization,
        'X-TC-Action': action,
        'X-TC-Version': version,
        'X-TC-Region': region,
        'X-TC-Timestamp': String(timestamp),
      },
      body: payload,
    });
    const json = (await res.json().catch(() => null)) as {
      Response?: {
        Error?: { Code?: string; Message?: string };
        SendStatusSet?: Array<{ Code?: string; Message?: string }>;
      };
    } | null;
    const r = json?.Response;
    const statusCode = r?.SendStatusSet?.[0]?.Code;
    if (!res.ok || !r || r.Error || (statusCode !== 'Ok' && statusCode !== 'OK')) {
      throw new Error(
        `腾讯云短信发送失败: ${r?.Error?.Code ?? statusCode ?? `HTTP ${res.status}`} ${r?.Error?.Message ?? ''}`,
      );
    }
  }
}

export interface AliyunSmsConfig {
  secretId: string;
  secretKey: string;
  signName: string;
  templateId: string;
  endpoint?: string;
  fetchImpl?: typeof fetch;
}

/** 阿里云短信 RPC（HMAC-SHA1 签名）真实发送实现。 */
export class AliyunSmsSender implements SmsSender {
  private readonly fetchImpl: typeof fetch;
  constructor(private readonly config: AliyunSmsConfig) {
    this.fetchImpl =
      config.fetchImpl ??
      ((input: Parameters<typeof fetch>[0], init?: Parameters<typeof fetch>[1]) => fetch(input, init));
  }

  async send(phone: string, code: string): Promise<void> {
    const endpoint = this.config.endpoint ?? 'https://dysmsapi.aliyuncs.com/';
    const params: Record<string, string> = {
      AccessKeyId: this.config.secretId,
      Action: 'SendSms',
      Format: 'JSON',
      PhoneNumbers: phone,
      RegionId: 'cn-hangzhou',
      SignName: this.config.signName,
      SignatureMethod: 'HMAC-SHA1',
      SignatureNonce: `${Date.now()}${randomInt(100000, 999999)}`,
      SignatureVersion: '1.0',
      TemplateCode: this.config.templateId,
      TemplateParam: JSON.stringify({ code }),
      Timestamp: new Date().toISOString().replace(/\.\d{3}Z$/, 'Z'),
      Version: '2017-05-25',
    };
    const percentEncode = (s: string) =>
      encodeURIComponent(s).replace(/\+/g, '%20').replace(/\*/g, '%2A').replace(/%7E/g, '~');
    const canonical = Object.keys(params).sort().map((k) => `${percentEncode(k)}=${percentEncode(params[k]!)}`).join('&');
    const stringToSign = `GET&${percentEncode('/')}&${percentEncode(canonical)}`;
    const signature = createHmac('sha1', `${this.config.secretKey}&`).update(stringToSign, 'utf8').digest('base64');
    const url = `${endpoint}?Signature=${percentEncode(signature)}&${canonical}`;

    const res = await this.fetchImpl(url, { method: 'GET' });
    const json = (await res.json().catch(() => null)) as { Code?: string; Message?: string } | null;
    if (!res.ok || json?.Code !== 'OK') {
      throw new Error(`阿里云短信发送失败: ${json?.Code ?? `HTTP ${res.status}`} ${json?.Message ?? ''}`);
    }
  }
}

export function buildSmsSenderFromEnv(env: NodeJS.ProcessEnv = process.env): SmsSender | null {
  const provider = env.SMS_PROVIDER?.trim().toLowerCase();
  const secretId = env.SMS_SECRET_ID?.trim();
  const secretKey = env.SMS_SECRET_KEY?.trim();
  const signName = env.SMS_SIGN_NAME?.trim();
  const templateId = env.SMS_TEMPLATE_ID?.trim();
  if (!provider || !secretId || !secretKey || !signName || !templateId) return null;
  if (provider === 'tencent') {
    const sdkAppId = env.SMS_SDK_APP_ID?.trim();
    if (!sdkAppId) return null;
    return new TencentSmsSender({
      secretId, secretKey, sdkAppId, signName, templateId,
      ...(env.SMS_REGION?.trim() ? { region: env.SMS_REGION.trim() } : {}),
    });
  }
  if (provider === 'aliyun') {
    return new AliyunSmsSender({ secretId, secretKey, signName, templateId });
  }
  return null;
}

export const SMS_CODE_TTL_MS = 5 * 60 * 1000;
export const SMS_RESEND_INTERVAL_MS = 60 * 1000;
export const SMS_DAILY_LIMIT = 10;
export const SMS_MAX_ATTEMPTS = 5;
export const SMS_DAILY_WINDOW_MS = 24 * 60 * 60 * 1000;
export const PHONE_RE = /^1[3-9]\d{9}$/;

export function resolveSmsHmacSecret(explicit?: string): string {
  const explicitTrimmed = explicit?.trim() ?? '';
  if (explicitTrimmed.length > 0) return explicit!;
  const envHmac = process.env.SMS_CODE_HMAC_SECRET?.trim() ?? '';
  if (envHmac.length > 0) return process.env.SMS_CODE_HMAC_SECRET!;
  const jwtSecret = process.env.JWT_SECRET?.trim() ?? '';
  if (jwtSecret.length > 0) return process.env.JWT_SECRET!;
  return 'fitness-dev-sms-hmac-pepper';
}

export function hashSmsCode(phone: string, code: string, hmacSecret?: string): string {
  return createHmac('sha256', resolveSmsHmacSecret(hmacSecret)).update(`${phone}:${code}`, 'utf8').digest('hex');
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
  hmacSecret?: string,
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
      VALUES (${phone}, ${hashSmsCode(phone, code, hmacSecret)}, ${expiresAt}, ${nowDate})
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
  | { kind: 'invalid_code' }
  | { kind: 'too_many_attempts' };

/** 校验并在成功时原子消费验证码（一次性失效）；单码错满 5 次立即失效。 */
export async function consumeSmsCode(
  tx: postgres.TransactionSql,
  phone: string,
  code: string,
  nowMs: number,
  hmacSecret?: string,
): Promise<SmsVerifyResult> {
  const nowDate = new Date(nowMs);
  const inputHash = hashSmsCode(phone, code, hmacSecret);

  const rows = await tx<{ id: string; code_hash: string; attempts: number }[]>`
    SELECT id, code_hash, attempts FROM sms_codes
    WHERE phone = ${phone}
      AND used_at IS NULL
      AND expires_at > ${nowDate}
    ORDER BY created_at DESC, id DESC
    LIMIT 10
    FOR UPDATE
  `;
  if (rows.length === 0) return { kind: 'invalid_code' };

  const matched = rows.find((r) => r.code_hash === inputHash && r.attempts < SMS_MAX_ATTEMPTS);
  if (matched) {
    const consumed = await tx<{ id: string }[]>`
      UPDATE sms_codes SET used_at = ${nowDate}
      WHERE id = ${matched.id} AND used_at IS NULL AND attempts < ${SMS_MAX_ATTEMPTS}
      RETURNING id
    `;
    if (consumed.length > 0) return { kind: 'ok' };
  }

  const latest = rows[0]!;
  if (latest.attempts >= SMS_MAX_ATTEMPTS) {
    return { kind: 'too_many_attempts' };
  }
  const updated = await tx<{ attempts: number }[]>`
    UPDATE sms_codes SET attempts = attempts + 1
    WHERE id = ${latest.id} AND used_at IS NULL AND attempts < ${SMS_MAX_ATTEMPTS}
    RETURNING attempts
  `;
  const attempts = updated[0]?.attempts ?? SMS_MAX_ATTEMPTS;
  if (attempts >= SMS_MAX_ATTEMPTS) {
    return { kind: 'too_many_attempts' };
  }
  return { kind: 'invalid_code' };
}
