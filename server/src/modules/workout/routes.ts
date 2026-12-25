import { Hono } from 'hono';
import type postgres from 'postgres';
import type { AuthVariables } from '../auth/middleware';

interface WorkoutRecordRow {
  client_uuid: string;
  plan_slug: string | null;
  duration_seconds: number;
  completed_sets: number;
  volume_kg: number;
  body_parts: string;
  finished_at: Date;
  created_at: Date;
}

interface NormalizedRecord {
  clientUuid: string;
  planSlug: string | null;
  durationSeconds: number;
  completedSets: number;
  volumeKg: number;
  bodyParts: string;
  finishedAtEpochMs: number;
  details: Record<string, unknown>;
}

function toInt(v: unknown, fallback = 0): number | null {
  if (v === undefined || v === null) return fallback;
  const n = Number(v);
  if (!Number.isFinite(n)) return null;
  return Math.trunc(n);
}

export function createWorkoutSyncRoutes(sql: postgres.Sql): Hono<{ Variables: AuthVariables }> {
  const routes = new Hono<{ Variables: AuthVariables }>();

  routes.post('/sync', async (c) => {
    const userId = c.get('userId');
    const raw = (await c.req.json().catch(() => null)) as { records?: unknown } | null;
    if (!raw || !Array.isArray(raw.records)) {
      return c.json({ error: 'records 必须为数组' }, 400);
    }
    if (raw.records.length > 500) {
      return c.json({ error: '单次最多同步 500 条记录' }, 400);
    }

    const normalized: NormalizedRecord[] = [];
    for (const item of raw.records) {
      if (!item || typeof item !== 'object') {
        return c.json({ error: '记录格式不正确' }, 400);
      }
      const r = item as Record<string, unknown>;
      const clientUuid = typeof r.clientUuid === 'string' ? r.clientUuid.trim() : '';
      if (!clientUuid || clientUuid.length > 128) {
        return c.json({ error: 'clientUuid 不能为空且不超过 128 字符' }, 400);
      }
      const durationSeconds = toInt(r.durationSeconds, 0);
      const completedSets = toInt(r.completedSets, 0);
      const volumeKg = r.volumeKg === undefined ? 0 : Number(r.volumeKg);
      const finishedAtEpochMs = Number(r.finishedAtEpochMs ?? Date.now());
      if (
        durationSeconds === null || durationSeconds < 0 ||
        completedSets === null || completedSets < 0 ||
        !Number.isFinite(volumeKg) || volumeKg < 0 ||
        !Number.isFinite(finishedAtEpochMs) || finishedAtEpochMs <= 0
      ) {
        return c.json({ error: '记录数值字段不合法' }, 400);
      }
      const bodyParts = Array.isArray(r.bodyParts)
        ? r.bodyParts.filter((p): p is string => typeof p === 'string').join(',')
        : typeof r.bodyParts === 'string'
          ? r.bodyParts
          : '';
      const planSlug =
        typeof r.planSlug === 'string' && r.planSlug.trim() ? r.planSlug.trim() : null;
      normalized.push({
        clientUuid,
        planSlug,
        durationSeconds,
        completedSets,
        volumeKg,
        bodyParts,
        finishedAtEpochMs,
        details: r,
      });
    }

    await sql.begin(async (tx) => {
      for (const rec of normalized) {
        await tx`
          INSERT INTO workout_records (
            user_id, client_uuid, plan_slug, duration_seconds, completed_sets,
            volume_kg, body_parts, details, finished_at
          ) VALUES (
            ${userId}, ${rec.clientUuid}, ${rec.planSlug}, ${rec.durationSeconds},
            ${rec.completedSets}, ${rec.volumeKg}, ${rec.bodyParts},
            ${sql.json(rec.details as Parameters<typeof sql.json>[0])},
            ${new Date(rec.finishedAtEpochMs)}
          )
          ON CONFLICT (user_id, client_uuid) DO NOTHING
        `;
      }
    });

    const rows = await sql<WorkoutRecordRow[]>`
      SELECT client_uuid, plan_slug, duration_seconds, completed_sets, volume_kg,
             body_parts, finished_at, created_at
      FROM workout_records
      WHERE user_id = ${userId}
      ORDER BY finished_at DESC, id DESC
    `;

    return c.json({
      records: rows.map((row) => ({
        clientUuid: row.client_uuid,
        planSlug: row.plan_slug ?? '',
        durationSeconds: row.duration_seconds,
        completedSets: row.completed_sets,
        volumeKg: row.volume_kg,
        bodyParts: row.body_parts,
        finishedAtEpochMs: new Date(row.finished_at).getTime(),
        createdAt: new Date(row.created_at).toISOString(),
      })),
      serverTime: new Date().toISOString(),
    });
  });

  return routes;
}
