import { Hono } from 'hono';
import type postgres from 'postgres';
import { z } from 'zod';
import type { AuthVariables } from '../auth/middleware';
import type { Clock } from './clock';
import type { OrderService } from './service';
import type { PaymentChannel } from './types';
import { logger } from '../../logger';
import { parseAlipayFormBody, type AlipayCallbackVerifier } from './alipay-gateway';
import type { WechatCallbackVerifier } from './wechat-gateway';
import { createPaymentAlertNotifier, type PaymentAlertHook } from './payment-config';

const createOrderBodySchema = z.object({
  productCode: z.enum(['PRO_MONTH', 'PRO_YEAR', 'MAX_MONTH', 'MAX_YEAR']),
  channel: z.enum(['WECHAT', 'ALIPAY']),
});

export interface OrderRouteOptions {
  orderService: OrderService;
  enableSandboxPay: boolean;
}

/** 受 JWT 保护的订单路由：挂载于 /api/v1 下（由 app.ts 的 protectedV1 统一加 JWT 中间件）。 */
export function createOrderProtectedRoutes(options: OrderRouteOptions): Hono<{ Variables: AuthVariables }> {
  const routes = new Hono<{ Variables: AuthVariables }>();
  const { orderService } = options;

  routes.post('/', async (c) => {
    const raw = await c.req.json().catch(() => null);
    const parsed = createOrderBodySchema.safeParse(raw);
    if (!parsed.success) {
      return c.json({ error: '商品编码或支付渠道不合法（支持 WECHAT / ALIPAY）' }, 400);
    }
    const result = await orderService.createOrder(
      c.get('userId'),
      parsed.data.productCode,
      parsed.data.channel as PaymentChannel,
    );
    if (!result.ok) {
      return c.json({ error: result.error, message: result.error }, result.status);
    }
    return c.json(
      {
        outTradeNo: result.order.outTradeNo,
        status: result.order.status,
        planTier: result.order.planTier,
        durationDays: result.order.durationDays,
        amountFen: result.order.amountFen,
        channel: result.order.channel,
        payParams: result.payParams,
        sandboxEnabled: result.sandboxEnabled,
      },
      result.reused ? 200 : 201,
    );
  });

  routes.get('/:outTradeNo', async (c) => {
    const order = await orderService.getOrderForUser(c.get('userId'), c.req.param('outTradeNo'));
    if (!order) return c.json({ error: '订单不存在' }, 404);
    return c.json(order);
  });

  routes.post('/:outTradeNo/sync', async (c) => {
    const synced = await orderService.syncOrder(c.get('userId'), c.req.param('outTradeNo'));
    if (!synced) return c.json({ error: '订单不存在' }, 404);
    return c.json({ ...synced.order, order: synced.order, entitlement: synced.entitlement });
  });

  return routes;
}

export interface PublicCallbackRouteOptions {
  sql: postgres.Sql;
  orderService: OrderService;
  clock: Clock;
  enableSandboxPay: boolean;
  /** T06：注入微信 V3 验签/解密器后才挂载 /wechat-pay（未配置密钥时 404 安全关闭） */
  wechatCallbackVerifier?: WechatCallbackVerifier;
  /** T06：注入支付宝 RSA2 验签器后才挂载 /alipay（未配置公钥时 404 安全关闭） */
  alipayCallbackVerifier?: AlipayCallbackVerifier;
  alertWebhookUrl?: string;
  alertHook?: PaymentAlertHook;
}

/**
 * 支付平台异步回调公开路由（无 JWT）：挂载于 /api/v1/callbacks。
 * /wechat-pay：Wechatpay-Signature 验签 + AES-GCM 解密 + 核对 appid/mchid/金额 → { code: 'SUCCESS' }。
 * /alipay：RSA2 验签 + 核对 app_id/seller_id/金额 + TRADE_SUCCESS|TRADE_FINISHED → 纯文本 success。
 */
export function createPublicCallbackRoutes(options: PublicCallbackRouteOptions): Hono {
  const routes = new Hono();
  const notifyAlert = createPaymentAlertNotifier({
    webhookUrl: options.alertWebhookUrl,
    alertHook: options.alertHook,
  });

  if (options.wechatCallbackVerifier) {
    const verifier = options.wechatCallbackVerifier;
    routes.post('/wechat-pay', async (c) => {
      const rawBody = await c.req.text();
      const verify = await verifier.verifyCallback(
        {
          timestamp: c.req.header('Wechatpay-Timestamp'),
          nonce: c.req.header('Wechatpay-Nonce'),
          signature: c.req.header('Wechatpay-Signature'),
          serial: c.req.header('Wechatpay-Serial'),
        },
        rawBody,
        options.clock.nowEpochMs(),
      );
      if (!verify.ok) {
        notifyAlert({ channel: 'WECHAT', reason: verify.message, detail: 'verify_failed' });
        return c.json({ code: 'FAIL', message: verify.message }, verify.status);
      }
      const { data } = verify;
      if (data.tradeState !== 'SUCCESS') {
        logger.warn({ outTradeNo: data.outTradeNo, tradeState: data.tradeState }, 'wechat_callback_non_success_state');
        return c.json({ code: 'FAIL', message: `交易状态非支付成功: ${data.tradeState}` }, 400);
      }
      const rows = await options.sql<{ amount_fen: number }[]>`
        SELECT amount_fen FROM orders WHERE out_trade_no = ${data.outTradeNo} LIMIT 1
      `;
      const orderRow = rows[0];
      if (!orderRow) {
        notifyAlert({ channel: 'WECHAT', reason: '订单不存在', outTradeNo: data.outTradeNo });
        return c.json({ code: 'FAIL', message: '订单不存在' }, 404);
      }
      if (Number(orderRow.amount_fen) !== data.amountFen) {
        notifyAlert({
          channel: 'WECHAT',
          reason: `支付金额不一致（渠道 ${data.amountFen} 分，订单 ${Number(orderRow.amount_fen)} 分）`,
          outTradeNo: data.outTradeNo,
        });
        return c.json({ code: 'FAIL', message: '支付金额与订单金额不一致' }, 400);
      }

      const paidAtMs = data.successTime ? Date.parse(data.successTime) : options.clock.nowEpochMs();
      const fulfill = await options.orderService.fulfillOrder(
        data.outTradeNo,
        data.transactionId || `wx_${data.outTradeNo}`,
        Number.isNaN(paidAtMs) ? options.clock.nowEpochMs() : paidAtMs,
        data.amountFen,
      );
      if (!fulfill.ok) {
        notifyAlert({ channel: 'WECHAT', reason: `发货失败: ${fulfill.reason}`, outTradeNo: data.outTradeNo });
        const status = fulfill.reason === 'NOT_FOUND' ? 404 : fulfill.reason === 'AMOUNT_MISMATCH' ? 400 : 409;
        return c.json({ code: 'FAIL', message: `发货失败: ${fulfill.reason}` }, status);
      }
      return c.json({ code: 'SUCCESS' });
    });
  }

  if (options.alipayCallbackVerifier) {
    const verifier = options.alipayCallbackVerifier;
    routes.post('/alipay', async (c) => {
      // 直接读原始 text 解析，避免 parseBody 丢失重复参数/原始编码细节
      const rawBody = await c.req.text();
      const params = parseAlipayFormBody(rawBody);
      const verify = verifier.verifyCallback(params);
      if (!verify.ok) {
        notifyAlert({ channel: 'ALIPAY', reason: verify.message, outTradeNo: params.out_trade_no });
        return c.text('failure');
      }
      const { data } = verify;
      if (data.tradeStatus !== 'TRADE_SUCCESS' && data.tradeStatus !== 'TRADE_FINISHED') {
        logger.warn({ outTradeNo: data.outTradeNo, tradeStatus: data.tradeStatus }, 'alipay_callback_non_success_state');
        return c.text('failure');
      }
      const rows = await options.sql<{ amount_fen: number }[]>`
        SELECT amount_fen FROM orders WHERE out_trade_no = ${data.outTradeNo} LIMIT 1
      `;
      const orderRow = rows[0];
      if (!orderRow) {
        notifyAlert({ channel: 'ALIPAY', reason: '订单不存在', outTradeNo: data.outTradeNo });
        return c.text('failure');
      }
      if (Number(orderRow.amount_fen) !== data.amountFen) {
        notifyAlert({
          channel: 'ALIPAY',
          reason: `total_amount 与订单金额不一致（渠道 ${data.amountFen} 分，订单 ${Number(orderRow.amount_fen)} 分）`,
          outTradeNo: data.outTradeNo,
        });
        return c.text('failure');
      }

      const fulfill = await options.orderService.fulfillOrder(
        data.outTradeNo,
        data.tradeNo || `ali_${data.outTradeNo}`,
        options.clock.nowEpochMs(),
        data.amountFen,
      );
      if (!fulfill.ok) {
        notifyAlert({ channel: 'ALIPAY', reason: `发货失败: ${fulfill.reason}`, outTradeNo: data.outTradeNo });
        return c.text('failure');
      }
      return c.text('success');
    });
  }

  if (options.enableSandboxPay) {
    routes.post('/sandbox', async (c) => {
      const raw = (await c.req.json().catch(() => null)) as
        | { outTradeNo?: unknown; amountFen?: unknown; transactionId?: unknown }
        | null;
      const outTradeNo = typeof raw?.outTradeNo === 'string' ? raw.outTradeNo.trim() : '';
      if (!outTradeNo) return c.json({ code: 'FAIL', error: '缺少 outTradeNo' }, 400);

      const orderRows = await options.sql<{ amount_fen: number }[]>`
        SELECT amount_fen FROM orders WHERE out_trade_no = ${outTradeNo} LIMIT 1
      `;
      if (!orderRows[0]) return c.json({ code: 'FAIL', error: '订单不存在' }, 404);

      const providerAmount =
        typeof raw?.amountFen === 'number' && Number.isInteger(raw.amountFen)
          ? raw.amountFen
          : Number(orderRows[0].amount_fen);
      const transactionId =
        typeof raw?.transactionId === 'string' && raw.transactionId.trim()
          ? raw.transactionId.trim()
          : `sandbox_cb_${outTradeNo}`;

      // 同步渠道侧沙箱账本（模拟渠道确已收款），再走正式幂等发货
      await options.sql`
        INSERT INTO sandbox_provider_payments (out_trade_no, paid, transaction_id, paid_amount_fen, updated_at)
        VALUES (${outTradeNo}, true, ${transactionId}, ${providerAmount}, ${new Date(options.clock.nowEpochMs())})
        ON CONFLICT (out_trade_no) DO UPDATE SET
          paid = true,
          transaction_id = EXCLUDED.transaction_id,
          paid_amount_fen = EXCLUDED.paid_amount_fen,
          updated_at = EXCLUDED.updated_at
      `;

      const result = await options.orderService.fulfillOrder(
        outTradeNo,
        transactionId,
        options.clock.nowEpochMs(),
        providerAmount,
      );
      if (!result.ok) {
        const status = result.reason === 'AMOUNT_MISMATCH' ? 400 : result.reason === 'NOT_FOUND' ? 404 : 409;
        return c.json({ code: 'FAIL', error: result.reason }, status);
      }
      return c.json({
        code: 'SUCCESS',
        outTradeNo,
        alreadyFulfilled: result.alreadyFulfilled,
        entitlement: result.entitlement,
      });
    });
  }

  return routes;
}

/**
 * Dev-only 沙箱工具路由（无 JWT，仅沙箱开关开启时挂载）：挂载于 /api/v1/sandbox。
 * /mark-paid 只模拟「用户在渠道侧完成扣款」，只写 sandbox_provider_payments，绝不直接改 orders。
 */
export function createSandboxDevRoutes(options: { sql: postgres.Sql; clock: Clock }): Hono {
  const routes = new Hono();

  routes.post('/mark-paid', async (c) => {
    const raw = (await c.req.json().catch(() => null)) as
      | { outTradeNo?: unknown; amountFen?: unknown }
      | null;
    const outTradeNo = typeof raw?.outTradeNo === 'string' ? raw.outTradeNo.trim() : '';
    if (!outTradeNo) return c.json({ error: '缺少 outTradeNo' }, 400);

    const orderRows = await options.sql<{ amount_fen: number }[]>`
      SELECT amount_fen FROM orders WHERE out_trade_no = ${outTradeNo} LIMIT 1
    `;
    if (!orderRows[0]) return c.json({ error: '订单不存在' }, 404);

    const paidAmountFen =
      typeof raw?.amountFen === 'number' && Number.isInteger(raw.amountFen)
        ? raw.amountFen
        : Number(orderRows[0].amount_fen);
    const transactionId = `sandbox_tx_${outTradeNo}`;
    await options.sql`
      INSERT INTO sandbox_provider_payments (out_trade_no, paid, transaction_id, paid_amount_fen, updated_at)
      VALUES (${outTradeNo}, true, ${transactionId}, ${paidAmountFen}, ${new Date(options.clock.nowEpochMs())})
      ON CONFLICT (out_trade_no) DO UPDATE SET
        paid = true,
        transaction_id = EXCLUDED.transaction_id,
        paid_amount_fen = EXCLUDED.paid_amount_fen,
        updated_at = EXCLUDED.updated_at
    `;

    return c.json({ ok: true, outTradeNo, paid: true, paidAmountFen, transactionId });
  });

  return routes;
}
