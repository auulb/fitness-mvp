import { createHash } from 'node:crypto';

export interface WechatAuthClient {
  /** 用客户端 wx.login / SendAuth 返回的 code 换取微信 openid。 */
  exchangeCode(code: string): Promise<string>;
}

export class WechatExchangeError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'WechatExchangeError';
  }
}

export class HttpWechatAuthClient implements WechatAuthClient {
  constructor(
    private readonly appId: string,
    private readonly appSecret: string,
  ) {}

  async exchangeCode(code: string): Promise<string> {
    const url = new URL('https://api.weixin.qq.com/sns/oauth2/access_token');
    url.searchParams.set('appid', this.appId);
    url.searchParams.set('secret', this.appSecret);
    url.searchParams.set('code', code);
    url.searchParams.set('grant_type', 'authorization_code');

    const res = await fetch(url, { signal: AbortSignal.timeout(10_000) });
    const data = (await res.json().catch(() => null)) as {
      openid?: string;
      errcode?: number;
      errmsg?: string;
    } | null;
    if (!res.ok || !data?.openid) {
      throw new WechatExchangeError(
        `微信 code 换取 openid 失败: ${data?.errcode ?? res.status} ${data?.errmsg ?? ''}`,
      );
    }
    return data.openid;
  }
}

/** 开发/测试显式开启 DEV_AUTH_MOCK=true 时启用：code → 确定性 openid。 */
export class MockWechatAuthClient implements WechatAuthClient {
  async exchangeCode(code: string): Promise<string> {
    if (!code || typeof code !== 'string') {
      throw new WechatExchangeError('code 不能为空');
    }
    const digest = createHash('sha256').update(code).digest('hex').slice(0, 24);
    return `mock_openid_${digest}`;
  }
}
