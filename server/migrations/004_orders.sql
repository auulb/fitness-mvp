-- 004_orders.sql：订单与沙箱渠道账本（规格 9.2、5.1）

CREATE TABLE IF NOT EXISTS orders (
  id BIGSERIAL PRIMARY KEY,
  out_trade_no TEXT NOT NULL UNIQUE,
  user_id BIGINT NOT NULL REFERENCES users(id),
  plan_tier TEXT NOT NULL CHECK (plan_tier IN ('PRO','MAX')),
  duration_days INT NOT NULL CHECK (duration_days IN (30, 365)),
  amount_fen INT NOT NULL,
  channel TEXT NOT NULL CHECK (channel IN ('WECHAT','ALIPAY')),
  status TEXT NOT NULL DEFAULT 'CREATED'
    CHECK (status IN ('CREATED','PAYING','PAID','FULFILLED','CLOSED','REFUNDING','REFUNDED')),
  transaction_id TEXT,
  paid_at TIMESTAMPTZ,
  fulfilled_at TIMESTAMPTZ,
  closed_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_orders_user_status ON orders(user_id, status);
CREATE INDEX IF NOT EXISTS idx_orders_user_created ON orders(user_id, created_at DESC);

-- 沙箱支付渠道侧账本：模拟微信/支付宝那边是否已扣款，与商户 orders 表解耦
CREATE TABLE IF NOT EXISTS sandbox_provider_payments (
  out_trade_no TEXT PRIMARY KEY,
  paid BOOLEAN NOT NULL DEFAULT false,
  transaction_id TEXT,
  paid_amount_fen INT,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
