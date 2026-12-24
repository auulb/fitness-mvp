-- 002_enterprise_leads.sql：企业咨询线索与企微 Webhook 投递记录（规格 9.2、6.2）

CREATE TABLE IF NOT EXISTS enterprise_leads (
  id BIGSERIAL PRIMARY KEY,
  company_name TEXT NOT NULL,
  contact_name TEXT NOT NULL,
  contact_info TEXT NOT NULL,
  headcount_range TEXT NOT NULL CHECK (headcount_range IN ('20-50','50-200','200-500','500+')),
  notes TEXT,
  status TEXT NOT NULL DEFAULT 'NEW' CHECK (status IN ('NEW','CONTACTED','WON','INVALID')),
  client_ip TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_enterprise_leads_ip_created
  ON enterprise_leads(client_ip, created_at);

CREATE INDEX IF NOT EXISTS idx_enterprise_leads_contact_created
  ON enterprise_leads(contact_info, created_at);

CREATE TABLE IF NOT EXISTS webhook_deliveries (
  id BIGSERIAL PRIMARY KEY,
  lead_id BIGINT NOT NULL UNIQUE REFERENCES enterprise_leads(id),
  attempt_count INT NOT NULL DEFAULT 0,
  next_retry_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  last_error TEXT,
  delivered_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_webhook_deliveries_pending_retry
  ON webhook_deliveries(next_retry_at)
  WHERE delivered_at IS NULL;
