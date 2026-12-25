-- 003_auth_workout_sync.sql：短信验证码与云端跟练打卡记录（规格 4.1、9.2、9.3）

CREATE TABLE IF NOT EXISTS sms_codes (
  id BIGSERIAL PRIMARY KEY,
  phone TEXT NOT NULL,
  code_hash TEXT NOT NULL,
  expires_at TIMESTAMPTZ NOT NULL,
  attempts INT NOT NULL DEFAULT 0,
  used_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_sms_codes_phone_created
  ON sms_codes(phone, created_at DESC);

CREATE TABLE IF NOT EXISTS workout_records (
  id BIGSERIAL PRIMARY KEY,
  user_id BIGINT NOT NULL REFERENCES users(id),
  client_uuid TEXT NOT NULL,
  plan_slug TEXT,
  duration_seconds INT NOT NULL DEFAULT 0 CHECK (duration_seconds >= 0),
  completed_sets INT NOT NULL DEFAULT 0 CHECK (completed_sets >= 0),
  volume_kg DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (volume_kg >= 0),
  body_parts TEXT NOT NULL DEFAULT '',
  details JSONB NOT NULL DEFAULT '{}'::jsonb,
  finished_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT workout_records_user_client_uuid_unique UNIQUE (user_id, client_uuid)
);

CREATE INDEX IF NOT EXISTS idx_workout_records_user_finished
  ON workout_records(user_id, finished_at DESC);
