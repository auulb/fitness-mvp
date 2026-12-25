import type postgres from 'postgres';
import type { BillingProduct } from './products';
import type { OrderRow, PaymentChannel } from './types';

export interface PaymentQuerySuccess {
  status: 'SUCCESS';
  transactionId?: string;
  paidAmountFen?: number;
}
export interface PaymentQueryNotPay {
  status: 'NOTPAY';
}
export interface PaymentQueryClosed {
  status: 'CLOSED';
}

export type QueryOrderResult = PaymentQuerySuccess | PaymentQueryNotPay | PaymentQueryClosed;

export interface CreateOrderResult {
  /** 客户端拉起支付所需参数（沙箱返回占位参数；T06 返回微信二次签名参数或支付宝 orderString） */
  payParams: Record<string, unknown>;
}

/**
 * 支付渠道网关抽象（T05 沙箱实现，T06 提供 WechatPaymentGateway / AlipayPaymentGateway）。
 * 订单 service、fulfillOrder 与 /sync 只依赖此接口，不感知具体支付 SDK。
 */
export interface PaymentGateway {
  createOrder(order: OrderRow, product: BillingProduct): Promise<CreateOrderResult>;
  queryOrder(outTradeNo: string): Promise<QueryOrderResult>;
  closeOrder(outTradeNo: string): Promise<void>;
}

/** 按渠道解析网关：T06 注册真实网关时只需替换 createApp 的 paymentGateways 或此处工厂。 */
export type PaymentGatewayResolver = (channel: PaymentChannel) => PaymentGateway;

/** 沙箱支付网关：读写 sandbox_provider_payments（渠道侧账本），绝不直接改 orders。 */
export class SandboxPaymentGateway implements PaymentGateway {
  constructor(private readonly sql: postgres.Sql) {}

  async createOrder(order: OrderRow, product: BillingProduct): Promise<CreateOrderResult> {
    await this.sql`
      INSERT INTO sandbox_provider_payments (out_trade_no, paid, updated_at)
      VALUES (${order.out_trade_no}, false, now())
      ON CONFLICT (out_trade_no) DO NOTHING
    `;
    return {
      payParams: {
        sandbox: true,
        channel: order.channel,
        outTradeNo: order.out_trade_no,
        amountFen: Number(order.amount_fen),
        description: `${product.tier === 'MAX' ? 'Max' : 'Pro'} ${product.durationDays === 30 ? '月卡' : '年卡'}`,
      },
    };
  }

  async queryOrder(outTradeNo: string): Promise<QueryOrderResult> {
    const rows = await this.sql<
      { paid: boolean; transaction_id: string | null; paid_amount_fen: number | null }[]
    >`
      SELECT paid, transaction_id, paid_amount_fen
      FROM sandbox_provider_payments
      WHERE out_trade_no = ${outTradeNo}
      LIMIT 1
    `;
    const row = rows[0];
    if (!row || !row.paid) return { status: 'NOTPAY' };
    return {
      status: 'SUCCESS',
      transactionId: row.transaction_id ?? `sandbox_tx_${outTradeNo}`,
      ...(row.paid_amount_fen !== null ? { paidAmountFen: Number(row.paid_amount_fen) } : {}),
    };
  }

  async closeOrder(_outTradeNo: string): Promise<void> {
    // 沙箱账本不关闭已创建支付单；本地 CLOSED 状态在 orders 中维护。
  }
}
