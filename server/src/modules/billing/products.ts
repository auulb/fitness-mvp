import { z } from 'zod';

export const billingProductSchema = z.object({
  productCode: z.enum(['PRO_MONTH', 'PRO_YEAR', 'MAX_MONTH', 'MAX_YEAR']),
  tier: z.enum(['PRO', 'MAX']),
  durationDays: z.union([z.literal(30), z.literal(365)]),
  amountFen: z.number().int().positive(),
});

export type BillingProduct = z.infer<typeof billingProductSchema>;

/**
 * 服务端唯一定价真值（规格 3.1 / 9.3；ADR-0001：单次购买固定时长，不自动续费）。
 * 下单接口与回调金额核对必须引用此表，禁止信任客户端金额。
 */
export const BILLING_PRODUCTS: readonly BillingProduct[] = [
  { productCode: 'PRO_MONTH', tier: 'PRO', durationDays: 30, amountFen: 2500 },
  { productCode: 'PRO_YEAR', tier: 'PRO', durationDays: 365, amountFen: 15800 },
  { productCode: 'MAX_MONTH', tier: 'MAX', durationDays: 30, amountFen: 4900 },
  { productCode: 'MAX_YEAR', tier: 'MAX', durationDays: 365, amountFen: 29800 },
];

export function listBillingProducts() {
  return { products: BILLING_PRODUCTS.map((p) => ({ ...p })) };
}
