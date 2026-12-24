import { describe, expect, it } from 'vitest';
import { z } from 'zod';
import { createApp } from '../src/app';

// 规格第 3.1 节与第 9.3 节的独立真值：单次购买固定时长（月卡30天/年卡365天），金额单位分
const SPEC_EXPECTED_PRODUCTS = [
  { productCode: 'PRO_MONTH', tier: 'PRO', durationDays: 30, amountFen: 2500 },
  { productCode: 'PRO_YEAR', tier: 'PRO', durationDays: 365, amountFen: 15800 },
  { productCode: 'MAX_MONTH', tier: 'MAX', durationDays: 30, amountFen: 4900 },
  { productCode: 'MAX_YEAR', tier: 'MAX', durationDays: 365, amountFen: 29800 },
] as const;

const productSchema = z.object({
  productCode: z.enum(['PRO_MONTH', 'PRO_YEAR', 'MAX_MONTH', 'MAX_YEAR']),
  tier: z.enum(['PRO', 'MAX']),
  durationDays: z.number().int(),
  amountFen: z.number().int().positive(),
});

const responseSchema = z.object({
  products: z.array(productSchema).length(4),
});

describe('GET /api/v1/billing/products 公开接缝', () => {
  it('无需 Token 返回规格定义的四个产品编码、金额（分）与有效期天数', async () => {
    const app = createApp();
    const res = await app.fetch(
      new Request('http://localhost/api/v1/billing/products'),
    );

    expect(res.status).toBe(200);
    const body = responseSchema.parse(await res.json());
    expect(body.products).toEqual(SPEC_EXPECTED_PRODUCTS);
  });
});
