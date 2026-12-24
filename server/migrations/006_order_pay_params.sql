-- 006_order_pay_params.sql：持久化拉起支付参数，30 分钟同渠道复用时避免重复官方下单
ALTER TABLE orders ADD COLUMN IF NOT EXISTS pay_params JSONB;
