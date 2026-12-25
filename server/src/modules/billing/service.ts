import { randomBytes } from 'node:crypto';
import type postgres from 'postgres';
import { logger } from '../../logger';
import type { EntitlementDto, EntitlementRow } from '../auth/service';
import { toEntitlementDto } from '../auth/service';
import type { Clock } from './clock';
import { systemClock } from './clock';
import type { CreateOrderResult, PaymentGateway, PaymentGatewayResolver } from './gateway';
import { SandboxPaymentGateway } from './gateway';
import { BILLING_PRODUCTS, type BillingProduct } from './products';
import {
  isTerminalOrderStatus,
  toOrderDto,
  type OrderDto,
  type OrderRow,
  type OrderStatus,
  type PaymentChannel,
} from './types';

const DAY_MS = 24 * 60 * 60 * 1000;
const ORDER_REUSE_WINDOW_MS = 30 * 60 * 1000;
const BACKGROUND_COMPENSATION_WINDOW_MS = 48 * 60 * 60 * 1000;
const PREPAY_EXPIRE_MS = 2 * 60 * 60 * 1000;

export type FulfillResult =
  | { ok: true; alreadyFulfilled: boolean; entitlement: EntitlementDto }
  | {
      ok: false;
      reason: 'NOT_FOUND' | 'AMOUNT_MISMATCH' | 'INVALID_STATE';
    };

export type CreateOrderServiceResult =
  | {
      ok: true;
      reused: boolean;
      order: OrderDto;
      payParams: Record<string, unknown>;
      sandboxEnabled: boolean;
    }
  | { ok: false; status: 400 | 409 | 502 | 503; error: string };

export type ManualRefundResult =
  | { ok: true; alreadyRefunded: boolean; order: OrderDto; entitlement: EntitlementDto }
  | { ok: false; reason: 'NOT_FOUND' | 'INVALID_STATE'; entitlement?: undefined };

/** 支付渠道未配置真实网关且未开启沙箱时的异常 */
export class PaymentChannelUnavailableError extends Error {
  constructor(public readonly channel: PaymentChannel) {
    super(`支付渠道暂未开通或未完成配置: ${channel}`);
    this.name = 'PaymentChannelUnavailableError';
  }
}

export interface SyncOrderServiceResult {
  ok: boolean;
  order: OrderDto;
  entitlement: EntitlementDto;
}

export interface OrderServiceOptions {
  sql: postgres.Sql;
  clock?: Clock;
  /** 所有渠道共用的网关（测试或纯沙箱模式） */
  paymentGateway?: PaymentGateway;
  /** 按渠道分发的网关表（T06 注册 WechatPaymentGateway / AlipayPaymentGateway） */
  paymentGateways?: Partial<Record<PaymentChannel, PaymentGateway>>;
  sandboxEnabled?: boolean;
}

function rowToDto(row: OrderRow): OrderDto {
  return toOrderDto(row);
}

/**
 * 订单与权益核心服务（规格 5.1 / 5.2 / 5.3）。
 * 所有时间读取均通过注入 Clock，金额真值取自 BILLING_PRODUCTS。
 */
export class OrderService {
  private readonly sql: postgres.Sql;
  private readonly clock: Clock;
  private readonly sandboxGateway: SandboxPaymentGateway;
  private readonly paymentGateway?: PaymentGateway;
  private readonly paymentGateways?: Partial<Record<PaymentChannel, PaymentGateway>>;
  private readonly sandboxEnabled: boolean;
  private readonly inFlightSyncs = new Map<string, Promise<OrderRow>>();
  private readonly backgroundRunning = new Set<string>();
  private reconcileRunning = false;

  constructor(options: OrderServiceOptions) {
    this.sql = options.sql;
    this.clock = options.clock ?? systemClock;
    this.sandboxGateway = new SandboxPaymentGateway(this.sql);
    this.paymentGateway = options.paymentGateway;
    this.paymentGateways = options.paymentGateways;
    this.sandboxEnabled = options.sandboxEnabled ?? true;
  }

  /** 按渠道解析网关：真实网关优先；仅当显式 sandboxEnabled=true 才回退沙箱，否则抛配置异常。 */
  resolveGateway(channel: PaymentChannel): PaymentGateway {
    const real = this.paymentGateways?.[channel] ?? this.paymentGateway;
    if (real) return real;
    if (this.sandboxEnabled) return this.sandboxGateway;
    throw new PaymentChannelUnavailableError(channel);
  }

  /** 非抛出式网关解析，供启动期查找回调验签器使用。 */
  tryResolveGateway(channel: PaymentChannel): PaymentGateway | undefined {
    try {
      return this.resolveGateway(channel);
    } catch {
      return undefined;
    }
  }

  private async queryOrderRow(
    tx: postgres.Sql | postgres.TransactionSql,
    outTradeNo: string,
  ): Promise<OrderRow | undefined> {
    const rows = await tx<OrderRow[]>`
      SELECT * FROM orders WHERE out_trade_no = ${outTradeNo} LIMIT 1
    `;
    return rows[0];
  }

  /**
   * 事务内读取并惰性回落过期权益（tier != 'FREE' 且 valid_until <= now 时持久化为 FREE/null）。
   * 返回的有效 PRO/MAX 保证 valid_until 严格大于当前 Clock 时间。
   */
  async getValidEntitlement(userId: number): Promise<EntitlementDto> {
    const nowMs = this.clock.nowEpochMs();
    return this.sql.begin(async (tx) => {
      return this.getValidEntitlementInTx(tx, userId, nowMs);
    });
  }

  private async getValidEntitlementInTx(
    tx: postgres.TransactionSql,
    userId: number,
    nowMs: number,
  ): Promise<EntitlementDto> {
    await tx`
      INSERT INTO user_entitlements (user_id, tier)
      VALUES (${userId}, 'FREE')
      ON CONFLICT (user_id) DO NOTHING
    `;
    const rows = await tx<EntitlementRow[]>`
      SELECT user_id, tier, valid_until
      FROM user_entitlements
      WHERE user_id = ${userId}
      FOR UPDATE
    `;
    const row = rows[0]!;
    if (row.tier !== 'FREE') {
      const validMs = row.valid_until ? new Date(row.valid_until).getTime() : 0;
      if (!row.valid_until || validMs <= nowMs) {
        await tx`
          UPDATE user_entitlements
          SET tier = 'FREE', valid_until = NULL, updated_at = ${new Date(nowMs)}
          WHERE user_id = ${userId}
        `;
        return { tier: 'FREE', validUntil: null };
      }
    }
    return toEntitlementDto(row, nowMs);
  }

  async createOrder(
    userId: number,
    productCode: string,
    channel: PaymentChannel,
  ): Promise<CreateOrderServiceResult> {
    const product = BILLING_PRODUCTS.find((p) => p.productCode === productCode);
    if (!product || channel !== 'WECHAT' && channel !== 'ALIPAY') {
      return { ok: false, status: 400, error: '不支持的商品或支付渠道' };
    }

    const nowMs = this.clock.nowEpochMs();
    const nowDate = new Date(nowMs);
    const cutoffDate = new Date(nowMs - ORDER_REUSE_WINDOW_MS);

    // 提前校验目标渠道网关可用（未配真实网关且未显式开沙箱时直接 503，不落假可支付订单）
    let channelGateway: PaymentGateway;
    try {
      channelGateway = this.resolveGateway(channel);
    } catch (err) {
      if (err instanceof PaymentChannelUnavailableError) {
        logger.error({ channel, userId }, 'payment_channel_gateway_not_configured');
        return { ok: false, status: 503, error: '支付渠道暂未开通或未完成配置，请稍后再试' };
      }
      throw err;
    }

    // 1. 事务内：用户级咨询锁防并发重复建单 + Max 409 校验 + 同渠道 30 分钟未支付单复用
    const txResult = await this.sql.begin(async (tx) => {
      await tx`SELECT pg_advisory_xact_lock(hashtext(${`order_create:${userId}`}))`;
      const entitlement = await this.getValidEntitlementInTx(tx, userId, nowMs);
      if (product.tier === 'PRO' && entitlement.tier === 'MAX') {
        return {
          kind: 'max_conflict' as const,
          error: '您已是 Max 会员，Max 到期后可开通 Pro',
        };
      }

      const reusable = await tx<OrderRow[]>`
        SELECT * FROM orders
        WHERE user_id = ${userId}
          AND plan_tier = ${product.tier}
          AND duration_days = ${product.durationDays}
          AND channel = ${channel}
          AND status IN ('CREATED', 'PAYING')
          AND created_at >= ${cutoffDate}
        ORDER BY created_at DESC
        LIMIT 1
      `;
      if (reusable[0]) {
        return { kind: 'reused' as const, order: reusable[0] };
      }

      const outTradeNo = generateOutTradeNo(nowMs);
      const inserted = await tx<OrderRow[]>`
        INSERT INTO orders (
          out_trade_no, user_id, plan_tier, duration_days, amount_fen,
          channel, status, created_at, updated_at
        ) VALUES (
          ${outTradeNo}, ${userId}, ${product.tier}, ${product.durationDays}, ${product.amountFen},
          ${channel}, 'CREATED', ${nowDate}, ${nowDate}
        )
        RETURNING *
      `;
      return { kind: 'created' as const, order: inserted[0]! };
    });

    if (txResult.kind === 'max_conflict') {
      return { ok: false, status: 409, error: txResult.error };
    }

    const gateway = this.resolveGateway(txResult.order.channel);
    let payParams: Record<string, unknown> | null =
      txResult.kind === 'reused' && txResult.order.pay_params && typeof txResult.order.pay_params === 'object'
        ? txResult.order.pay_params
        : null;

    if (!payParams) {
      try {
        const createResult = await gateway.createOrder(txResult.order, product);
        payParams = createResult.payParams;
        await this.sql`
          UPDATE orders SET pay_params = ${this.sql.json(payParams as Parameters<typeof this.sql.json>[0])}, updated_at = ${nowDate}
          WHERE out_trade_no = ${txResult.order.out_trade_no}
        `;
      } catch (err) {
        logger.error({ err, outTradeNo: txResult.order.out_trade_no }, 'payment_gateway_create_order_failed');
        return { ok: false, status: 502, error: '支付下单失败，请稍后重试' };
      }
    }
    void channelGateway;

    // 拉起支付：CREATED -> PAYING（复用单已是 PAYING 或 PAID，仅在 CREATED 时推进）
    let latest = (await this.queryOrderRow(this.sql, txResult.order.out_trade_no))!;
    if (latest.status === 'CREATED') {
      const updated = await this.sql<OrderRow[]>`
        UPDATE orders SET status = 'PAYING', updated_at = ${nowDate}
        WHERE out_trade_no = ${latest.out_trade_no} AND status = 'CREATED'
        RETURNING *
      `;
      latest = updated[0] ?? latest;
    }

    return {
      ok: true,
      reused: txResult.kind === 'reused',
      order: rowToDto(latest),
      payParams,
      sandboxEnabled: gateway instanceof SandboxPaymentGateway && this.sandboxEnabled,
    };
  }

  /** 当前用户历史订单（按创建时间倒序），供「我的订单」页展示。 */
  async listOrdersForUser(userId: number, limit = 200): Promise<OrderDto[]> {
    const rows = await this.sql<OrderRow[]>`
      SELECT * FROM orders
      WHERE user_id = ${userId}
      ORDER BY created_at DESC, id DESC
      LIMIT ${limit}
    `;
    return rows.map(rowToDto);
  }

  async getOrderForUser(userId: number, outTradeNo: string): Promise<OrderDto | null> {
    const rows = await this.sql<OrderRow[]>`
      SELECT * FROM orders WHERE out_trade_no = ${outTradeNo} AND user_id = ${userId} LIMIT 1
    `;
    return rows[0] ? rowToDto(rows[0]) : null;
  }

  /**
   * 幂等发货核心（规格 5.1、5.2）：
   * 事务内 SELECT ... FOR UPDATE 锁订单行与用户权益行，核对渠道实付金额；
   * 状态 CREATED/PAYING -> PAID -> FULFILLED；同档/跨档均 max(now, valid_until) + 购买天数。
   */
  async fulfillOrder(
    outTradeNo: string,
    transactionId: string,
    paidAt: Date | number,
    providerAmountFen: number,
  ): Promise<FulfillResult> {
    const nowMs = this.clock.nowEpochMs();
    const nowDate = new Date(nowMs);
    const paidAtDate = new Date(paidAt);
    const paidAtSafe = Number.isNaN(paidAtDate.getTime()) ? nowDate : paidAtDate;

    const result = await this.sql.begin(async (tx) => {
      const rows = await tx<OrderRow[]>`
        SELECT * FROM orders WHERE out_trade_no = ${outTradeNo} FOR UPDATE
      `;
      const order = rows[0];
      if (!order) return { ok: false as const, reason: 'NOT_FOUND' as const };

      const userId = Number(order.user_id);
      if (order.status === 'FULFILLED') {
        const ent = await this.getValidEntitlementInTx(tx, userId, nowMs);
        return { ok: true as const, alreadyFulfilled: true, entitlement: ent };
      }
      if (order.status !== 'CREATED' && order.status !== 'PAYING' && order.status !== 'PAID') {
        logger.warn({ outTradeNo, status: order.status }, 'fulfill_order_invalid_state');
        return { ok: false as const, reason: 'INVALID_STATE' as const };
      }

      if (Number(order.amount_fen) !== providerAmountFen) {
        logger.error(
          { outTradeNo, expectedFen: Number(order.amount_fen), providerAmountFen },
          'payment_amount_mismatch_fulfillment_rejected',
        );
        return { ok: false as const, reason: 'AMOUNT_MISMATCH' as const };
      }

      const currentEnt = await this.getValidEntitlementInTx(tx, userId, nowMs);
      // 当前有效档位的 valid_until 毫秒数（FREE 或已过期则从 now 起算）
      const baseMs =
        currentEnt.tier !== 'FREE' && currentEnt.validUntil
          ? Math.max(nowMs, new Date(currentEnt.validUntil).getTime())
          : nowMs;
      const newValidUntil = new Date(baseMs + Number(order.duration_days) * DAY_MS);
      // Max 有效期购买 Pro 已在下单 409 拦截；兜底保护不让 Max 被 Pro 降级
      const newTier: 'PRO' | 'MAX' =
        currentEnt.tier === 'MAX' && order.plan_tier === 'PRO'
          ? 'MAX'
          : order.plan_tier;

      await tx`
        UPDATE orders
        SET status = 'PAID', transaction_id = ${transactionId}, paid_at = ${paidAtSafe}, updated_at = ${nowDate}
        WHERE out_trade_no = ${outTradeNo}
      `;
      await tx`
        UPDATE orders
        SET status = 'FULFILLED', fulfilled_at = ${nowDate}, updated_at = ${nowDate}
        WHERE out_trade_no = ${outTradeNo}
      `;
      await tx`
        UPDATE user_entitlements
        SET tier = ${newTier}, valid_until = ${newValidUntil}, updated_at = ${nowDate}
        WHERE user_id = ${userId}
      `;
      logger.info(
        { outTradeNo, userId, newTier, newValidUntil, transactionId },
        'order_fulfilled',
      );
      return {
        ok: true as const,
        alreadyFulfilled: false,
        entitlement: { tier: newTier, validUntil: newValidUntil.toISOString() },
      };
    });

    return result;
  }

  /**
   * 主动查单补偿（/orders/{outTradeNo}/sync）：非终态才调网关查单，查到 SUCCESS 走 fulfillOrder。
   * 同一订单并发 sync 自动合并去重。
   */
  async syncOrder(userId: number, outTradeNo: string): Promise<SyncOrderServiceResult | null> {
    const existing = await this.sql<OrderRow[]>`
      SELECT * FROM orders WHERE out_trade_no = ${outTradeNo} AND user_id = ${userId} LIMIT 1
    `;
    if (!existing[0]) return null;

    const orderRow = await this.queryAndMaybeFulfill(existing[0]);
    const freshRows = await this.sql<OrderRow[]>`
      SELECT * FROM orders WHERE out_trade_no = ${outTradeNo} LIMIT 1
    `;
    const fresh = freshRows[0] ?? orderRow;
    const entitlement = await this.getValidEntitlement(userId);
    return { ok: true, order: rowToDto(fresh), entitlement };
  }

  private queryAndMaybeFulfill(order: OrderRow): Promise<OrderRow> {
    const outTradeNo = order.out_trade_no;
    if (isTerminalOrderStatus(order.status)) {
      return Promise.resolve(order);
    }
    const inflight = this.inFlightSyncs.get(outTradeNo);
    if (inflight) return inflight;

    const task = (async () => {
      try {
        const gateway = this.resolveGateway(order.channel);
        const q = await gateway.queryOrder(outTradeNo);
        if (q.status === 'SUCCESS') {
          if (typeof q.paidAmountFen !== 'number' || !Number.isFinite(q.paidAmountFen)) {
            logger.error(
              { outTradeNo, channel: order.channel, status: q.status },
              'sync_missing_paid_amount_fulfillment_rejected',
            );
          } else {
            const fulfill = await this.fulfillOrder(
              outTradeNo,
              q.transactionId ?? `sync_tx_${outTradeNo}`,
              this.clock.nowEpochMs(),
              q.paidAmountFen,
            );
            if (!fulfill.ok) {
              logger.error({ outTradeNo, reason: fulfill.reason }, 'sync_fulfill_failed');
            }
          }
        } else if (order.status === 'PAYING' || order.status === 'CREATED') {
          if (q.status === 'CLOSED') {
            await this.markOrderClosed(outTradeNo);
          } else if (q.status === 'NOTPAY') {
            const createdMs = new Date(order.created_at).getTime();
            if (this.clock.nowEpochMs() - createdMs >= PREPAY_EXPIRE_MS) {
              // prepay_id 2 小时超时：必须先查单确认为 NOTPAY，再关单成功后才置本地 CLOSED
              try {
                await gateway.closeOrder(outTradeNo);
                await this.markOrderClosed(outTradeNo);
              } catch (closeErr) {
                logger.error({ err: closeErr, outTradeNo }, 'close_expired_order_failed');
              }
            }
          }
        }
      } catch (err) {
        logger.error({ err, outTradeNo }, 'sync_query_order_failed');
      } finally {
        this.inFlightSyncs.delete(outTradeNo);
      }
      return (await this.queryOrderRow(this.sql, outTradeNo))!;
    })();

    this.inFlightSyncs.set(outTradeNo, task);
    return task;
  }

  /**
   * GET /me/entitlement：先惰性到期回落返回当前权益，同时 fire-and-forget 触发 48h 内 PAYING 订单后台查单补偿。
   * 不阻塞接口返回；同订单后台查重通过 backgroundRunning + inFlightSyncs 去重。
   */
  async getEntitlementWithCompensation(userId: number): Promise<EntitlementDto> {
    const entitlement = await this.getValidEntitlement(userId);
    const cutoff = new Date(this.clock.nowEpochMs() - BACKGROUND_COMPENSATION_WINDOW_MS);
    void this.sql<OrderRow[]>`
      SELECT * FROM orders
      WHERE user_id = ${userId}
        AND status IN ('CREATED', 'PAYING')
        AND created_at >= ${cutoff}
    `
      .then((orders) => {
        for (const order of orders) {
          if (this.backgroundRunning.has(order.out_trade_no)) continue;
          this.backgroundRunning.add(order.out_trade_no);
          void this.queryAndMaybeFulfill(order)
            .catch((err) => logger.error({ err, outTradeNo: order.out_trade_no }, 'bg_compensation_failed'))
            .finally(() => {
              this.backgroundRunning.delete(order.out_trade_no);
            });
        }
      })
      .catch((err) => logger.error({ err, userId }, 'bg_compensation_scan_failed'));
    return entitlement;
  }

  private async markOrderClosed(outTradeNo: string): Promise<void> {
    const nowDate = new Date(this.clock.nowEpochMs());
    await this.sql`
      UPDATE orders
      SET status = 'CLOSED', closed_at = ${nowDate}, updated_at = ${nowDate}
      WHERE out_trade_no = ${outTradeNo} AND status IN ('CREATED', 'PAYING')
    `;
  }

  /**
   * 人工售后退款落账（规格 5.4）：
   * 行锁订单，PAID/FULFILLED/REFUNDING -> REFUNDING -> REFUNDED；已 REFUNDED 幂等返回不重复扣减。
   * 时长扣减口径（运营确认）：从当前剩余有效期直接扣除该订单购买天数（valid_until - durationDays），
   * 结果 <= now（或剩余已不足）立即回落 FREE / NULL。
   */
  async processManualRefund(outTradeNo: string, reason?: string): Promise<ManualRefundResult> {
    const nowMs = this.clock.nowEpochMs();
    const nowDate = new Date(nowMs);
    return this.sql.begin(async (tx) => {
      const rows = await tx<OrderRow[]>`
        SELECT * FROM orders WHERE out_trade_no = ${outTradeNo} FOR UPDATE
      `;
      const order = rows[0];
      if (!order) return { ok: false as const, reason: 'NOT_FOUND' as const };
      const userId = Number(order.user_id);
      if (order.status === 'REFUNDED') {
        const entitlement = await this.getValidEntitlementInTx(tx, userId, nowMs);
        return { ok: true as const, alreadyRefunded: true, order: rowToDto(order), entitlement };
      }
      if (order.status !== 'PAID' && order.status !== 'FULFILLED' && order.status !== 'REFUNDING') {
        logger.warn({ outTradeNo, status: order.status }, 'manual_refund_invalid_state');
        return { ok: false as const, reason: 'INVALID_STATE' as const };
      }

      const currentEnt = await this.getValidEntitlementInTx(tx, userId, nowMs);
      let newTier: 'FREE' | 'PRO' | 'MAX' = currentEnt.tier;
      let newValidUntil: Date | null = currentEnt.validUntil ? new Date(currentEnt.validUntil) : null;
      if (currentEnt.tier !== 'FREE' && newValidUntil && newValidUntil.getTime() > nowMs) {
        const deductedMs = newValidUntil.getTime() - Number(order.duration_days) * DAY_MS;
        if (deductedMs <= nowMs) {
          newTier = 'FREE';
          newValidUntil = null;
        } else {
          newValidUntil = new Date(deductedMs);
        }
      } else {
        newTier = 'FREE';
        newValidUntil = null;
      }

      await tx`UPDATE orders SET status = 'REFUNDING', updated_at = ${nowDate} WHERE out_trade_no = ${outTradeNo}`;
      const updatedRows = await tx<OrderRow[]>`
        UPDATE orders SET status = 'REFUNDED', updated_at = ${nowDate}
        WHERE out_trade_no = ${outTradeNo}
        RETURNING *
      `;
      await tx`
        UPDATE user_entitlements
        SET tier = ${newTier}, valid_until = ${newValidUntil}, updated_at = ${nowDate}
        WHERE user_id = ${userId}
      `;
      logger.warn(
        { outTradeNo, userId, reason: reason ?? '', durationDays: Number(order.duration_days), newTier, newValidUntil },
        'manual_refund_processed_reconcile_required',
      );
      return {
        ok: true as const,
        alreadyRefunded: false,
        order: rowToDto(updatedRows[0]!),
        entitlement: { tier: newTier, validUntil: newValidUntil ? newValidUntil.toISOString() : null },
      };
    });
  }

  /**
   * 每日定时对账：扫描 2–48 小时前仍为 PAYING 的订单，先主动查单（SUCCESS 幂等发货，NOTPAY 超时关单置 CLOSED）。
   * 防重入：上一轮未结束时并发调用直接跳过；不在 createApp 内自动起 timer（由 index.ts 起每日定时器）。
   */
  async reconcileStuckPayingOrders(): Promise<number> {
    if (this.reconcileRunning) return 0;
    this.reconcileRunning = true;
    try {
      const nowMs = this.clock.nowEpochMs();
      const newerThan = new Date(nowMs - BACKGROUND_COMPENSATION_WINDOW_MS);
      const olderThan = new Date(nowMs - PREPAY_EXPIRE_MS);
      const rows = await this.sql<OrderRow[]>`
        SELECT * FROM orders
        WHERE status = 'PAYING' AND created_at >= ${newerThan} AND created_at <= ${olderThan}
        ORDER BY created_at ASC
        LIMIT 200
      `;
      for (const row of rows) {
        await this.queryAndMaybeFulfill(row);
      }
      return rows.length;
    } finally {
      this.reconcileRunning = false;
    }
  }
}

function generateOutTradeNo(nowMs: number): string {
  const d = new Date(nowMs);
  const pad = (n: number, width = 2) => String(n).padStart(width, '0');
  const stamp = `${d.getUTCFullYear()}${pad(d.getUTCMonth() + 1)}${pad(d.getUTCDate())}${pad(d.getUTCHours())}${pad(d.getUTCMinutes())}${pad(d.getUTCSeconds())}`;
  const suffix = randomBytes(4).toString('hex').toUpperCase();
  return `FM${stamp}${suffix}`;
}

export type { PaymentGatewayResolver, OrderStatus, BillingProduct };
