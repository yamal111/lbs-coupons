import { test } from 'node:test'
import assert from 'node:assert/strict'
import { existsSync } from 'node:fs'

const url = new URL('./consumer-model.mjs', import.meta.url)
const model = existsSync(url) ? await import(url) : {}

test('an owned coupon keeps its used status after the campaign sells out', () => {
  const card = { claimStatus: 'CLAIMED', remainStock: 0, useStatus: 'USED', voucherId: 7 }
  assert.equal(model.couponAction?.(card), '已使用')
  assert.equal(model.couponAction?.({ claimStatus: 'SOLD_OUT', remainStock: 0 }), '已领完')
  assert.equal(model.couponAction?.({ claimStatus: 'AVAILABLE', remainStock: 2 }), '立即领取')
})

test('amounts use yuan and a payable percentage shows the Chinese discount', () => {
  assert.deepEqual(model.denomination?.({ kind: 'AMOUNT', value: 1250 }), { prefix: '¥', value: '12.5', suffix: '' })
  assert.deepEqual(model.denomination?.({ kind: 'PERCENT', value: 85 }), { prefix: '', value: '8.5', suffix: '折' })
})

test('manual coordinates accept zero and reject blanks or out-of-range locations', () => {
  assert.deepEqual(model.coordinates?.('0','0'), { lon: 0, lat: 0 })
  for (const [lon, lat] of [[' ', '31'], ['22', ''], ['181', '31'], ['88', '-91']]) {
    assert.equal(model.coordinates(lon, lat), null)
  }
})

test('scope text identifies the specified stores and products', () => {
  const records = [{ id: 9, name: '南窗书屋' }, { id: 11, name: '梧桐面包房' }]
  assert.equal(model.scopeNames?.('SPECIFIED', [11], records, '门店'), '梧桐面包房')
  assert.equal(model.scopeNames('ALL', [], records, '门店'), '全部门店')
})

test('retrying identical cart contents reuses the order key, while an edit creates a new order', () => {
  let count = 0
  const makeKey = () => 'test-' + ++count
  const make = (quantities, previous, storeId = 1) => model.orderFor?.(33, storeId, quantities, previous, makeKey)
  const first = make({ 2: 3, 12: 0 })
  assert.deepEqual(first, { voucherId: 33, storeId: 1, items: [{ productId: 2, quantity: 3 }], orderKey: 'test-1' })
  assert.deepEqual(make({ 12: 0, 2: 3 }, first), first)
  assert.equal(make({ 2: 4 }, first).orderKey, 'test-2')
  assert.equal(make({ 2: 3 }, first, 12).orderKey, 'test-3')
})
