/** 时钟抽象：订单复用窗口、权益顺延与到期回落统一走注入时钟，测试可精确推进。 */
export interface Clock {
  nowEpochMs(): number;
}

export const systemClock: Clock = {
  nowEpochMs: () => Date.now(),
};

export function createClock(nowEpochMs?: () => number): Clock {
  if (!nowEpochMs) return systemClock;
  return { nowEpochMs };
}
