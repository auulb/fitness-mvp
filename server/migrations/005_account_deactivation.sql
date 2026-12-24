-- 005_account_deactivation.sql：账号注销匿名化标记（规格 10、11 隐私合规）
-- 保留 users 行以维持 user_entitlements / orders 外键审计，注销时 phone / wechat_openid 置 NULL 允许重新注册
ALTER TABLE users ADD COLUMN IF NOT EXISTS deactivated_at TIMESTAMPTZ;
