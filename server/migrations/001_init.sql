-- 001_init.sql：用户与当前订阅权益表（规格 9.2、5.2）

CREATE TABLE IF NOT EXISTS users (
  id BIGSERIAL PRIMARY KEY,
  wechat_openid TEXT UNIQUE,
  phone TEXT UNIQUE,
  nickname TEXT NOT NULL DEFAULT '健身用户',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS user_entitlements (
  user_id BIGINT PRIMARY KEY REFERENCES users(id),
  tier TEXT NOT NULL DEFAULT 'FREE' CHECK (tier IN ('FREE','PRO','MAX')),
  valid_until TIMESTAMPTZ,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
