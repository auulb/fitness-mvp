export const HEADCOUNT_RANGES = ['20-50', '50-200', '200-500', '500+'] as const;
export type HeadcountRange = (typeof HEADCOUNT_RANGES)[number];

export interface LeadInput {
  company_name: string;
  contact_name: string;
  contact_info: string;
  headcount_range: HeadcountRange;
  notes: string | null;
  captchaToken?: string;
  captchaAnswer?: string;
}

export type LeadValidationResult =
  | { ok: true; value: LeadInput }
  | { ok: false; field: string; error: string };

const CONTACT_INFO_MOBILE_RE = /^1[3-9]\d{9}$/;

function charLength(value: string): number {
  return [...value].length;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export function validateLeadInput(raw: unknown): LeadValidationResult {
  if (!isRecord(raw)) {
    return { ok: false, field: 'body', error: '请求体格式不正确' };
  }

  if (typeof raw.company_name !== 'string') {
    return { ok: false, field: 'company_name', error: '请填写公司名称' };
  }
  const companyName = raw.company_name.trim();
  const companyLen = charLength(companyName);
  if (companyLen < 2 || companyLen > 60) {
    return { ok: false, field: 'company_name', error: '公司名称长度需为 2–60 个字' };
  }

  if (typeof raw.contact_name !== 'string') {
    return { ok: false, field: 'contact_name', error: '请填写联系人称呼' };
  }
  const contactName = raw.contact_name.trim();
  const contactNameLen = charLength(contactName);
  if (contactNameLen < 1 || contactNameLen > 30) {
    return { ok: false, field: 'contact_name', error: '联系人称呼长度需为 1–30 个字' };
  }

  if (typeof raw.contact_info !== 'string') {
    return { ok: false, field: 'contact_info', error: '请填写联系电话或微信号' };
  }
  const contactInfo = raw.contact_info.trim();
  const contactInfoLen = charLength(contactInfo);
  if (contactInfoLen < 5 || contactInfoLen > 40) {
    return { ok: false, field: 'contact_info', error: '电话/微信号长度需为 5–40 个字' };
  }
  // 前 11 位为纯数字时，须整体满足大陆手机号正则 ^1[3-9]\d{9}$
  if (/^\d{11}/.test(contactInfo) && !CONTACT_INFO_MOBILE_RE.test(contactInfo)) {
    return { ok: false, field: 'contact_info', error: '手机号格式不正确，请填写有效的 11 位大陆手机号' };
  }

  if (
    typeof raw.headcount_range !== 'string' ||
    !(HEADCOUNT_RANGES as readonly string[]).includes(raw.headcount_range)
  ) {
    return { ok: false, field: 'headcount_range', error: '请选择有效的预计人数范围' };
  }

  let notes: string | null = null;
  if (raw.notes !== undefined && raw.notes !== null) {
    if (typeof raw.notes !== 'string') {
      return { ok: false, field: 'notes', error: '需求备注格式不正确' };
    }
    notes = raw.notes.trim();
    if (charLength(notes) > 500) {
      return { ok: false, field: 'notes', error: '需求备注不能超过 500 个字' };
    }
    if (notes.length === 0) notes = null;
  }

  const captchaToken =
    typeof raw.captchaToken === 'string' ? raw.captchaToken : undefined;
  const captchaAnswer =
    typeof raw.captchaAnswer === 'string' ? raw.captchaAnswer.trim() : undefined;

  return {
    ok: true,
    value: {
      company_name: companyName,
      contact_name: contactName,
      contact_info: contactInfo,
      headcount_range: raw.headcount_range as HeadcountRange,
      notes,
      captchaToken,
      ...(captchaAnswer !== undefined ? { captchaAnswer } : {}),
    },
  };
}
