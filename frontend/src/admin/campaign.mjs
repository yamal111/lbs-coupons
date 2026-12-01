const minute = 60_000
const day = 24 * 60 * minute

function canonicalLocal(value) {
  // datetime-local omits zero seconds and insignificant fractional digits.
  return value.replace(/(\.\d*?)0+$/, '$1').replace(/\.$/, '').replace(/(T\d\d:\d\d):00$/, '$1')
}

function localTime(value) {
  if (!value) return ''
  const time = new Date(value)
  if (Number.isNaN(time.getTime())) return ''
  const local = new Date(time.getTime() - time.getTimezoneOffset() * minute)
  return canonicalLocal(local.toISOString().slice(0, -1))
}

function zonedTime(input, original) {
  if (!input) throw new Error('请填写完整的日期和时间。')
  const normalized = canonicalLocal(input)
  if (original && normalized === localTime(original)) return original
  const time = new Date(input)
  if (Number.isNaN(time.getTime())) throw new Error('请填写完整的日期和时间。')
  if (localTime(time) !== normalized) {
    throw new Error('此本地时间不存在，请重新选择。')
  }
  return time.toISOString()
}

export function draftCampaign(row = {}) {
  const now = Math.floor(Date.now() / minute) * minute
  return {
    name: row.name || '', kind: row.kind || 'AMOUNT',
    value: row.value == null ? '' : row.value / (row.kind === 'PERCENT' ? 10 : 100),
    threshold: (row.thresholdCents || 0) / 100, totalStock: row.totalStock ?? 100,
    storeScope: row.storeScope || 'ALL', storeIds: [...(row.storeIds || [])],
    productScope: row.productScope || 'ALL', productIds: [...(row.productIds || [])],
    claimStart: localTime(row.claimStart || now), claimEnd: localTime(row.claimEnd || now + 7 * day),
    validity: row.validFrom && row.validDays == null ? 'FIXED' : 'DAYS',
    validFrom: localTime(row.validFrom || now), validUntil: localTime(row.validUntil || now + 14 * day),
    validDays: row.validDays ?? 7, online: row.online ?? false
  }
}

export function campaignPayload(draft, original = {}) {
  const percent = draft.kind === 'PERCENT'
  const value = Math.round(draft.value * (percent ? 10 : 100))
  const thresholdCents = Math.round(draft.threshold * 100)
  if (!draft.name.trim()) throw new Error('请填写活动名称。')
  if (!Number.isSafeInteger(value) || value <= 0 || (percent && value > 99)) {
    throw new Error(percent ? '折扣须在 0.1 至 9.9 折之间。' : '面额须大于 0 元。')
  }
  if (draft.threshold === '' || !Number.isSafeInteger(thresholdCents) || thresholdCents < 0) {
    throw new Error('请填写有效的消费门槛。')
  }
  for (const [key, label] of [['store', '门店'], ['product', '商品']]) {
    if (draft[key + 'Scope'] === 'SPECIFIED' && !draft[key + 'Ids'].length) {
      throw new Error('请至少选择一个' + label + '。')
    }
  }
  const claimStart = zonedTime(draft.claimStart, original.claimStart)
  const claimEnd = zonedTime(draft.claimEnd, original.claimEnd)
  if (Date.parse(claimEnd) <= Date.parse(claimStart)) throw new Error('领取截止时间须晚于开始时间。')
  const fixed = draft.validity === 'FIXED'
  const validFrom = fixed ? zonedTime(draft.validFrom, original.validFrom) : null
  const validUntil = fixed ? zonedTime(draft.validUntil, original.validUntil) : null
  if (fixed && Date.parse(validUntil) <= Date.parse(validFrom)) throw new Error('有效期结束时间须晚于开始时间。')
  if (fixed && Date.parse(validUntil) < Date.parse(claimEnd)) throw new Error('用券截止时间须覆盖整个领取期。')
  if (!fixed && (!Number.isInteger(draft.validDays) || draft.validDays < 1)) throw new Error('有效天数须为正整数。')
  return {
    name: draft.name.trim(), kind: draft.kind, value, thresholdCents, online: draft.online,
    totalStock: draft.totalStock, ...(original.id != null ? {version: original.version} : {}),
    storeScope: draft.storeScope, storeIds: draft.storeScope === 'ALL' ? [] : draft.storeIds,
    productScope: draft.productScope, productIds: draft.productScope === 'ALL' ? [] : draft.productIds,
    claimStart, claimEnd, validFrom, validUntil, validDays: fixed ? null : draft.validDays
  }
}
