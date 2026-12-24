import { BILLING_PRODUCTS } from './products';

export type PaymentChannel = 'WECHAT' | 'ALIPAY';

export const ORDER_STATUSES = [
  'CREATED',
  'PAYING',
  'PAID',
  'FULFILLED',
  'CLOSED',
  'REFUNDING',
  'REFUNDED',
] as const;

export type OrderStatus = (typeof ORDER_STATUSES)[number];

const TERMINAL_ORDER_STATUSES: ReadonlySet<OrderStatus> = new Set([
  'FULFILLED',
  'CLOSED',
  'REFUNDED',
]);

export function isTerminalOrderStatus(status: OrderStatus): boolean {
  return TERMINAL_ORDER_STATUSES.has(status);
}

export type BillingProductCode = (typeof BILLING_PRODUCTS)[number]['productCode'];

export interface OrderRow {
  id: string | number;
  out_trade_no: string;
  user_id: string | number;
  plan_tier: 'PRO' | 'MAX';
  duration_days: number;
  amount_fen: number;
  channel: PaymentChannel;
  status: OrderStatus;
  transaction_id: string | null;
  paid_at: Date | string | null;
  fulfilled_at: Date | string | null;
  closed_at: Date | string | null;
  created_at: Date | string;
  updated_at: Date | string;
  pay_params?: Record<string, unknown> | null;
}

export interface OrderDto {
  outTradeNo: string;
  productCode: BillingProductCode;
  planTier: 'PRO' | 'MAX';
  durationDays: number;
  amountFen: number;
  channel: PaymentChannel;
  status: OrderStatus;
  transactionId: string | null;
  paidAt: string | null;
  fulfilledAt: string | null;
  createdAt: string;
}

function toIso(v: Date | string | null): string | null {
  return v ? new Date(v).toISOString() : null;
}

export function deriveProductCode(
  tier: 'PRO' | 'MAX',
  durationDays: number,
): BillingProductCode {
  return `${tier}_${durationDays === 30 ? 'MONTH' : 'YEAR'}` as BillingProductCode;
}

export function toOrderDto(row: OrderRow): OrderDto {
  return {
    outTradeNo: row.out_trade_no,
    productCode: deriveProductCode(row.plan_tier, Number(row.duration_days)),
    planTier: row.plan_tier,
    durationDays: Number(row.duration_days),
    amountFen: Number(row.amount_fen),
    channel: row.channel,
    status: row.status,
    transactionId: row.transaction_id,
    paidAt: toIso(row.paid_at),
    fulfilledAt: toIso(row.fulfilled_at),
    createdAt: toIso(row.created_at)!,
  };
}
