import type postgres from 'postgres';

export interface UserRow {
  id: string;
  wechat_openid: string | null;
  phone: string | null;
  nickname: string;
}

export interface EntitlementRow {
  user_id: string;
  tier: 'FREE' | 'PRO' | 'MAX';
  valid_until: Date | string | null;
}

export interface AuthUserDto {
  id: number;
  nickname: string;
  phone: string | null;
  maskedPhone: string | null;
}

export interface EntitlementDto {
  tier: 'FREE' | 'PRO' | 'MAX';
  validUntil: string | null;
}

export function maskPhone(phone: string | null): string | null {
  if (!phone || phone.length < 7) return phone;
  return `${phone.slice(0, 3)}****${phone.slice(-4)}`;
}

export function toAuthUserDto(row: UserRow): AuthUserDto {
  return {
    id: Number(row.id),
    nickname: row.nickname,
    phone: row.phone,
    maskedPhone: maskPhone(row.phone),
  };
}

export function isEntitlementExpired(row: EntitlementRow | undefined, nowMs: number = Date.now()): boolean {
  if (!row || row.tier === 'FREE') return false;
  if (!row.valid_until) return true;
  return new Date(row.valid_until).getTime() <= nowMs;
}

export function toEntitlementDto(row: EntitlementRow | undefined, nowMs: number = Date.now()): EntitlementDto {
  if (!row || isEntitlementExpired(row, nowMs)) return { tier: 'FREE', validUntil: null };
  return {
    tier: row.tier,
    validUntil: row.valid_until ? new Date(row.valid_until).toISOString() : null,
  };
}

export async function ensureEntitlementAndGet(
  tx: postgres.TransactionSql,
  userId: number,
  nowMs: number = Date.now(),
): Promise<EntitlementRow> {
  await tx`
    INSERT INTO user_entitlements (user_id, tier)
    VALUES (${userId}, 'FREE')
    ON CONFLICT (user_id) DO NOTHING
  `;
  const rows = await tx<EntitlementRow[]>`
    SELECT user_id, tier, valid_until FROM user_entitlements WHERE user_id = ${userId} FOR UPDATE
  `;
  const row = rows[0]!;
  if (isEntitlementExpired(row, nowMs)) {
    const updated = await tx<EntitlementRow[]>`
      UPDATE user_entitlements
      SET tier = 'FREE', valid_until = NULL, updated_at = ${new Date(nowMs)}
      WHERE user_id = ${userId}
      RETURNING user_id, tier, valid_until
    `;
    return updated[0]!;
  }
  return row;
}

export async function findOrCreateSmsUser(
  tx: postgres.TransactionSql,
  phone: string,
  nowMs: number = Date.now(),
): Promise<{ user: UserRow; entitlement: EntitlementDto }> {
  await tx`SELECT pg_advisory_xact_lock(hashtext(${`user_phone:${phone}`}))`;
  let rows = await tx<UserRow[]>`SELECT id, wechat_openid, phone, nickname FROM users WHERE phone = ${phone} LIMIT 1`;
  if (!rows[0]) {
    await tx`
      INSERT INTO users (phone, nickname) VALUES (${phone}, '健身用户')
      ON CONFLICT (phone) DO NOTHING
    `;
    rows = await tx<UserRow[]>`SELECT id, wechat_openid, phone, nickname FROM users WHERE phone = ${phone} LIMIT 1`;
  }
  const user = rows[0]!;
  const ent = await ensureEntitlementAndGet(tx, Number(user.id), nowMs);
  return { user, entitlement: toEntitlementDto(ent, nowMs) };
}

export async function findOrCreateWechatUser(
  sql: postgres.Sql,
  openid: string,
  nowMs: number = Date.now(),
): Promise<{ user: UserRow; entitlement: EntitlementDto }> {
  return sql.begin(async (tx) => {
    await tx`SELECT pg_advisory_xact_lock(hashtext(${`user_openid:${openid}`}))`;
    let rows = await tx<UserRow[]>`
      SELECT id, wechat_openid, phone, nickname FROM users WHERE wechat_openid = ${openid} LIMIT 1
    `;
    if (!rows[0]) {
      await tx`
        INSERT INTO users (wechat_openid, nickname) VALUES (${openid}, '健身用户')
        ON CONFLICT (wechat_openid) DO NOTHING
      `;
      rows = await tx<UserRow[]>`
        SELECT id, wechat_openid, phone, nickname FROM users WHERE wechat_openid = ${openid} LIMIT 1
      `;
    }
    const user = rows[0]!;
    const ent = await ensureEntitlementAndGet(tx, Number(user.id), nowMs);
    return { user, entitlement: toEntitlementDto(ent, nowMs) };
  });
}

export async function getUserEntitlement(
  sql: postgres.Sql,
  userId: number,
  nowMs: number = Date.now(),
): Promise<EntitlementDto> {
  return sql.begin(async (tx) => {
    const ent = await ensureEntitlementAndGet(tx, userId, nowMs);
    return toEntitlementDto(ent, nowMs);
  });
}
