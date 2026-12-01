export const useLabels = { READY: '可使用', USED: '已使用', UPCOMING: '待生效', EXPIRED: '已过期' }

export function couponAction(card) {
  if (card.voucherId || card.claimStatus === 'CLAIMED') return card.useStatus === 'READY' ? '已领取' : useLabels[card.useStatus] || '已领取'
  return card.claimStatus === 'SOLD_OUT' || card.remainStock === 0 ? '已领完' : '立即领取'
}

export const yuan = cents => String(Number(cents) / 100)
export function denomination(campaign) {
  return campaign.kind === 'PERCENT'
    ? { prefix: '', value: String(Number(campaign.value) / 10), suffix: '折' }
    : { prefix: '¥', value: yuan(campaign.value), suffix: '' }
}

export function coordinates(lon, lat) {
  if ([lon, lat].some(value => value == null || String(value).trim() === '')) return null
  lon = Number(lon)
  lat = Number(lat)
  return Number.isFinite(lon) && Number.isFinite(lat) && Math.abs(lon) <= 180 && Math.abs(lat) <= 90 ? { lon, lat } : null
}

export function scopeNames(scope, ids, records, noun) {
  if (scope === 'ALL') return '全部' + noun
  return (ids || []).map(id => records.find(record => String(record.id) === String(id))?.name || noun + ' #' + id).join('、') || '暂无适用' + noun
}

export function createOrderKey() {
  if (globalThis.crypto.randomUUID) return globalThis.crypto.randomUUID()
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6] & 15) | 64
  bytes[8] = (bytes[8] & 63) | 128
  const hex = Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('')
  return [hex.slice(0,8),hex.slice(8,12),hex.slice(12,16),hex.slice(16,20),hex.slice(20)].join('-')
}

export function orderFor(voucherId, storeId, quantities, previous, generate = createOrderKey) {
  const items = Object.entries(quantities)
    .filter(([, value]) => Number.isSafeInteger(Number(value)) && Number(value) > 0)
    .map(([id, value]) => ({ productId: Number(id), quantity: Number(value) }))
    .sort((a, b) => a.productId - b.productId)
  if (previous?.voucherId === voucherId && previous.storeId === storeId && JSON.stringify(previous.items) === JSON.stringify(items)) return previous
  return { voucherId, storeId, items, orderKey: generate() }
}
