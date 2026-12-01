<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { api } from './api.js'
import { coordinates, couponAction, scopeNames, useLabels, yuan } from './consumer-model.mjs'
import CouponValue from './CouponValue.vue'
import Checkout from './ConsumerCheckout.vue'
import Icon from './ConsumerIcon.vue'
import './consumer.css'

const props = defineProps({ user: Object })
const emit = defineEmits(['login'])
const signedIn = computed(() => !!props.user?.id && props.user?.role !== 'GUEST')
const catalog = ref({ stores: [], products: [], points: [] })
const catalogProblem = ref('')
const point = ref(null)
const nearby = ref([])
const pageSize = 12
const hasMore = ref(false)
const loadingMore = ref(false)
let nextOffset = 0
const wallet = ref([])
const tab = ref('nearby')
const filter = ref('ALL')
const walletFilter = ref('ALL')
const nearbyBusy = ref(true)
const walletBusy = ref(false)
const nearbyProblem = ref('')
const walletProblem = ref('')
const toast = ref('')
let toastTimer
let nearbyRequest = 0
let walletRequest = 0
const panel = ref('')
const dialog = ref(null)
const selection = ref(null)
const selectedVoucher = ref(null)
const checkoutBusy = ref(false)
const claiming = ref(null)
const panelProblem = ref('')
const locationQuery = ref('')
const manualLon = ref('')
const manualLat = ref('')
const locating = ref(false)
let geoRequest = 0
const claimedBy = c => !!c.voucherId || c.claimStatus === 'CLAIMED'
// Claimable coupons stay in distance order; the ones this user already holds sink to the end
// so the list can answer "what can I claim here" without hiding what they own.
const nearbyVisible = computed(() => {
  const rows = nearby.value.filter(c => filter.value === 'ALL' || c.kind === filter.value)
  return [...rows.filter(c => !claimedBy(c)), ...rows.filter(c => claimedBy(c))]
})
const nearbyClaimable = computed(() => nearbyVisible.value.filter(c => !claimedBy(c)).length)
const walletVisible = computed(() => wallet.value.filter(v => walletFilter.value === 'ALL' || v.useStatus === walletFilter.value))
const filters = [{ value: 'ALL', name: '全部' }, { value: 'AMOUNT', name: '满减券' }, { value: 'PERCENT', name: '折扣券' }]
const walletFilters = [{ value: 'ALL', name: '全部' }, ...Object.entries(useLabels).map(([value,name]) => ({ value, name }))]
const locations = computed(() => {
  const options = [
    ...catalog.value.points.map(p => ({ ...p, type: '演示位置', address: '' })),
    ...catalog.value.stores.filter(s => s.active).map(s => ({ ...s, type: '门店位置' }))
  ]
  const q = locationQuery.value.trim().toLowerCase()
  return options.filter(p => (p.name + ' ' + (p.address || '')).toLowerCase().includes(q))
})
const claimedVoucher = computed(() => selectedVoucher.value || wallet.value.find(v => String(v.voucherId) === String(selection.value?.voucherId)))
const detail = computed(() => claimedVoucher.value?.campaign || selection.value)
const dateFormat = new Intl.DateTimeFormat('zh-CN', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false })
const date = raw => raw && Number.isFinite(Date.parse(raw)) ? dateFormat.format(new Date(raw)) : '—'
const distance = meters => Number(meters) < 1000 ? Math.round(meters) + ' 米' : Number((meters / 1000).toFixed(2)) + ' 公里'
const kindName = c => c.kind === 'PERCENT' ? '折扣券' : '满减券'
const names = (c, noun) => noun === '门店' ? scopeNames(c.storeScope, c.storeIds, catalog.value.stores, noun) : scopeNames(c.productScope, c.productIds, catalog.value.products, noun)
const validWindow = (c, v) => !v && c.validDays != null ? '领取后 ' + c.validDays + ' 天有效' : date(v?.validFrom || c.validFrom) + ' 至 ' + date(v?.validUntil || c.validUntil)

function notify(message) {
  toast.value = message
  clearTimeout(toastTimer)
  toastTimer = setTimeout(() => { toast.value = '' }, 3200)
}
watch(filter, () => refreshNearby())
async function refreshNearby(append = false) {
  if (!point.value) return
  append = append === true
  const seq = ++nearbyRequest
  const p = point.value
  nearbyBusy.value = !append
  loadingMore.value = append
  if (!append) { nextOffset = 0; hasMore.value = false }
  nearbyProblem.value = ''
  try {
    const offset = nextOffset
    const result = await api('/nearby?' + new URLSearchParams({ lon: p.lon, lat: p.lat, kind:filter.value, limit:pageSize + 1, offset }))
    if (seq !== nearbyRequest) return
    const batch = result.slice(0,pageSize)
    const rows = append ? [...nearby.value,...batch] : batch
    nearby.value = [...new Map(rows.map(row => [row.id,row])).values()]
    nextOffset = offset + batch.length
    hasMore.value = result.length > pageSize
  } catch (e) {
    if (seq === nearbyRequest) { nearbyProblem.value = e.message; nearby.value = [] }
  } finally { if (seq === nearbyRequest) { nearbyBusy.value = false; loadingMore.value = false } }
}
async function refreshWallet() {
  const seq = ++walletRequest
  walletProblem.value = ''
  walletBusy.value = false
  if (!signedIn.value) { wallet.value = []; return }
  walletBusy.value = true
  try {
    const data = await api('/wallet')
    if (seq === walletRequest) wallet.value = data
  } catch (e) {
    if (seq === walletRequest) { walletProblem.value = e.message; wallet.value = [] }
  } finally { if (seq === walletRequest) walletBusy.value = false }
}
async function loadCatalog() {
  catalogProblem.value = ''
  nearbyBusy.value = true
  try {
    catalog.value = await api('/catalog')
    if (!point.value) {
      let saved
      try { saved = JSON.parse(sessionStorage.getItem('nearby.location')) } catch { /* Use the first demo location. */ }
      const first = catalog.value.points[0]
      if (saved?.name && coordinates(saved.lon, saved.lat)) point.value = saved
      else if (first) point.value = { ...first, type: '演示位置' }
      else point.value = { name: '上海人民广场', lon: 121.4737, lat: 31.2304, type: '演示位置' }
      if (!saved || saved.type === '当前位置') {
        navigator.permissions?.query({ name: 'geolocation' }).then(result => {
          if (result.state === 'granted' && !panel.value) locate(true)
        }).catch(() => {})
      }
    }
    await refreshNearby()
  } catch (e) { catalogProblem.value = e.message; nearbyBusy.value = false }
}
function setPoint(p, close = true) {
  geoRequest++
  locating.value = false
  point.value = { name: p.name, lon: Number(p.lon), lat: Number(p.lat), type: p.type }
  try { sessionStorage.setItem('nearby.location', JSON.stringify(point.value)) } catch { /* The current view retains the selection. */ }
  if (close) closePanel()
  refreshNearby()
}
function locate(background = false) {
  if (!navigator.geolocation) { if (!background) panelProblem.value = '浏览器未提供定位。请搜索地点或输入经纬度。'; return }
  const seq = ++geoRequest
  locating.value = true
  panelProblem.value = ''
  navigator.geolocation.getCurrentPosition(position => {
    if (seq !== geoRequest) return
    setPoint({ name: '我的位置', type: '当前位置', lon: position.coords.longitude, lat: position.coords.latitude }, !background)
  }, () => {
    if (seq !== geoRequest) return
    locating.value = false
    if (!background) panelProblem.value = '暂时无法获取定位。可在浏览器中允许定位，或选择下方地点。'
  }, { enableHighAccuracy: true, maximumAge: 60000, timeout: 10000 })
}
function applyCoords() {
  const pos = coordinates(manualLon.value, manualLat.value)
  if (!pos) { panelProblem.value = '请输入有效经纬度，经度范围 −180 至 180，纬度范围 −90 至 90。'; return }
  setPoint({ ...pos, name: '自选坐标', type: '手动位置' })
}
async function openPanel(name) {
  panelProblem.value = ''
  panel.value = name
  await nextTick()
  if (dialog.value && !dialog.value.open) dialog.value.showModal()
}
function closePanel() { if (!checkoutBusy.value && claiming.value == null) dialog.value?.close() }
function onClosed() {
  if (panel.value === 'location') { geoRequest++; locating.value = false }
  panel.value = ''
  panelProblem.value = ''
  checkoutBusy.value = false
}
function openLocation() {
  locationQuery.value = ''
  manualLon.value = point.value?.lon ?? ''
  manualLat.value = point.value?.lat ?? ''
  openPanel('location')
}
function openDetail(c, v = null) {
  selection.value = c
  selectedVoucher.value = v
  openPanel('detail')
}
function showWallet() {
  closePanel()
  tab.value = 'wallet'
  refreshWallet()
}
async function claim(c) {
  if (!signedIn.value) { closePanel(); emit('login'); return }
  if (claiming.value != null) return
  claiming.value = c.id
  const owner = props.user?.id
  try {
    const { voucherId } = await api('/campaigns/' + c.id + '/claim', {})
    if (owner !== props.user?.id) return
    Object.assign(c, { claimStatus: 'CLAIMED', voucherId })
    await Promise.all([refreshNearby(), refreshWallet()])
    if (owner !== props.user?.id) return
    selectedVoucher.value = wallet.value.find(v => String(v.voucherId) === String(voucherId)) || null
    notify('已领取，可在我的卡包查看')
  } catch (e) {
    if (panel.value) panelProblem.value = e.message
    else notify(e.message)
    await refreshNearby()
  } finally { claiming.value = null }
}
function cardAction(c) {
  if (c.voucherId || c.claimStatus === 'CLAIMED') openDetail(c)
  else claim(c)
}
function checkOut(v) {
  selectedVoucher.value = v
  openPanel('checkout')
}
function redeemed() { refreshWallet(); refreshNearby() }
function changeTab(name) {
  tab.value = name
  if (name === 'wallet') refreshWallet()
  else refreshNearby()
}
watch(() => props.user?.id, () => {
  wallet.value = []
  selectedVoucher.value = null
  selection.value = null
  if (dialog.value?.open) dialog.value.close()
  refreshWallet()
  refreshNearby()
})
onMounted(() => { loadCatalog(); refreshWallet() })
onUnmounted(() => { clearTimeout(toastTimer); geoRequest++; nearbyRequest++; walletRequest++ })
</script>
<template>
  <main class="nc">
    <section class="nc-hero" aria-labelledby="nc-title">
      <div class="nc-hero-copy">
        <h1 id="nc-title">家门口的好券</h1>
        <p>发现附近 5 公里内可领取的门店优惠。</p>
        <button type="button" class="nc-location" @click="openLocation"><Icon name="pin" :size="18"/><span><small>{{ point?.type || '位置' }}</small><strong>{{ point?.name || '选择位置' }}</strong></span><Icon name="down" :size="15"/></button>
      </div>
      <div class="nc-map" aria-hidden="true">
        <div class="nc-streets"><i v-for="i in 16" :key="i"></i></div><div class="nc-river"></div><div class="nc-radius"></div>
        <div class="nc-map-route"></div><i class="nc-map-dot dot-a"></i><i class="nc-map-dot dot-b"></i>
        <div class="nc-map-shop"><i class="nc-shop-roof"></i><i class="nc-shop-wall"></i><i class="nc-shop-awning"></i><i class="nc-shop-door"></i><i class="nc-shop-window"></i></div>
        <div class="nc-map-pin"><i></i></div><div class="nc-map-scale">5 km</div>
      </div>
    </section>
    <nav class="nc-tabs" aria-label="优惠券导航">
      <button type="button" :class="{ active: tab === 'nearby' }" :aria-current="tab === 'nearby' ? 'page' : undefined" @click="changeTab('nearby')"><Icon name="ticket"/>附近好券</button>
      <button type="button" :class="{ active: tab === 'wallet' }" :aria-current="tab === 'wallet' ? 'page' : undefined" @click="changeTab('wallet')"><Icon name="wallet"/>我的卡包</button>
    </nav>
    <section v-if="tab === 'nearby'" class="nc-section" aria-label="附近优惠券">
      <div class="nc-section-head"><div><h2>附近优惠<span v-if="!nearbyBusy && !nearbyProblem && !catalogProblem">{{ nearbyClaimable }}</span></h2><p>按最近适用门店距离排序{{ nearbyVisible.length > nearbyClaimable ? '，已领取的排在后面' : '' }}</p></div>
        <div class="nc-filters" aria-label="优惠类型"><button v-for="f in filters" :key="f.value" type="button" :aria-pressed="filter === f.value" @click="filter = f.value">{{ f.name }}</button></div>
      </div>
      <div v-if="catalogProblem || nearbyProblem" class="nc-empty"><Icon name="locate" :size="32"/><h3>附近优惠加载失败</h3><p>{{ catalogProblem || nearbyProblem }}</p><button class="nc-alt-btn" @click="catalogProblem ? loadCatalog() : refreshNearby()">重新加载</button></div>
      <div v-else-if="nearbyBusy && !nearbyVisible.length" class="nc-grid" role="status" aria-busy="true">
        <article v-for="i in 6" :key="i" class="nc-card nc-skeleton">
          <div class="nc-value nc-sk-value" aria-hidden="true"></div>
          <div class="nc-card-body" aria-hidden="true">
            <span class="nc-sk-line" style="width:42%"></span><span class="nc-sk-line nc-sk-lg" style="width:78%"></span><span class="nc-sk-line" style="width:55%"></span><span class="nc-sk-line nc-sk-btn"></span>
          </div>
        </article>
        <span class="nc-sr">正在查找附近优惠…</span>
      </div>
      <div v-else-if="!nearbyVisible.length" class="nc-empty"><Icon name="locate" :size="32"/><h3>附近暂无{{ filter === 'ALL' ? '优惠券' : filters.find(f => f.value === filter)?.name }}</h3><p>可以切换位置，看看其他门店的优惠。</p><button class="nc-alt-btn" @click="openLocation">切换位置</button></div>
      <div v-else class="nc-grid" :class="{ 'nc-refreshing': nearbyBusy }" :aria-busy="nearbyBusy">
        <article v-for="c in nearbyVisible" :key="c.id" class="nc-card">
          <CouponValue :campaign="c"/>
          <div class="nc-card-body">
            <div class="nc-card-meta"><span class="nc-tag" :class="{ percent: c.kind === 'PERCENT' }">{{ kindName(c) }}</span><span>{{ distance(c.distanceMeters) }}</span></div>
            <h3><button type="button" @click="openDetail(c)">{{ c.name }}</button></h3>
            <p class="nc-store"><Icon name="shop" :size="15"/>{{ c.storeName }}</p>
            <div class="nc-card-foot"><button class="nc-detail-link" type="button" @click="openDetail(c)">使用规则<Icon name="chevron" :size="13"/></button>
              <button type="button" class="nc-claim" :class="{ owned: c.voucherId || c.claimStatus === 'CLAIMED' }" :disabled="(!c.voucherId && c.claimStatus === 'SOLD_OUT') || claiming != null" @click="cardAction(c)">{{ claiming === c.id ? '领取中…' : couponAction(c) }}</button></div>
          </div>
        </article>
      </div>
      <button v-if="hasMore && !nearbyProblem" class="nc-alt-btn" type="button" :disabled="loadingMore" @click="refreshNearby(true)">{{loadingMore ? '加载中…' : '加载更多附近优惠'}}</button>
    </section>
    <section v-else class="nc-section" aria-label="我的优惠券">
      <div class="nc-section-head"><div><h2>我的卡包<span v-if="signedIn && !walletBusy && !walletProblem">{{ walletVisible.length }}</span></h2><p>查看已领优惠券和使用记录</p></div>
        <div v-if="signedIn" class="nc-filters" aria-label="使用状态"><button v-for="f in walletFilters" :key="f.value" type="button" :aria-pressed="walletFilter === f.value" @click="walletFilter = f.value">{{ f.name }}</button></div>
      </div>
      <div v-if="!signedIn" class="nc-empty"><Icon name="wallet" :size="34"/><h3>登录查看我的卡包</h3><p>已领取的优惠券可在这里查看和使用。</p><button class="nc-main-btn" @click="$emit('login')">登录</button></div>
      <div v-else-if="walletProblem" class="nc-empty"><h3>卡包加载失败</h3><p>{{ walletProblem }}</p><button class="nc-alt-btn" @click="refreshWallet">重新加载</button></div>
      <div v-else-if="walletBusy" class="nc-grid" role="status" aria-busy="true">
        <article v-for="i in 4" :key="i" class="nc-card nc-skeleton">
          <div class="nc-value nc-sk-value" aria-hidden="true"></div>
          <div class="nc-card-body" aria-hidden="true">
            <span class="nc-sk-line" style="width:42%"></span><span class="nc-sk-line nc-sk-lg" style="width:78%"></span><span class="nc-sk-line" style="width:55%"></span><span class="nc-sk-line nc-sk-btn"></span>
          </div>
        </article>
        <span class="nc-sr">正在加载卡包…</span>
      </div>
      <div v-else-if="!walletVisible.length" class="nc-empty"><Icon name="wallet" :size="34"/><h3>{{ wallet.length ? '暂无此状态的优惠券' : '卡包还是空的' }}</h3><button class="nc-alt-btn" @click="changeTab('nearby')">看看附近好券</button></div>
      <div v-else class="nc-grid">
        <article v-for="v in walletVisible" :key="v.voucherId" class="nc-card" :class="{ 'nc-past': ['USED','EXPIRED'].includes(v.useStatus) }">
          <CouponValue :campaign="v.campaign"/>
          <div class="nc-card-body"><div class="nc-card-meta"><span class="nc-tag">{{ useLabels[v.useStatus] }}</span><span>{{ kindName(v.campaign) }}</span></div><h3><button @click="openDetail(v.campaign, v)">{{ v.campaign.name }}</button></h3><p class="nc-store"><Icon name="clock" :size="15"/>至 {{ date(v.validUntil) }}</p>
            <div class="nc-card-foot"><button class="nc-detail-link" @click="openDetail(v.campaign, v)">使用规则<Icon name="chevron" :size="13"/></button>
              <button v-if="v.useStatus === 'READY'" class="nc-claim" @click="selection = null; checkOut(v)">去使用</button></div>
          </div>
        </article>
      </div>
    </section>
    <dialog ref="dialog" class="nc-dialog" aria-labelledby="nc-dialog-title" @close="onClosed" @cancel="(checkoutBusy || claiming != null) && $event.preventDefault()" @click="$event.target === dialog && closePanel()">
      <div class="nc-dialog-inner">
        <header class="nc-dialog-head"><h2 id="nc-dialog-title">{{ panel === 'location' ? '切换位置' : panel === 'checkout' ? '模拟结账' : '优惠券详情' }}</h2><button type="button" class="nc-icon-btn" aria-label="关闭弹窗" :disabled="checkoutBusy || claiming != null" @click="closePanel"><Icon name="close"/></button></header>
        <template v-if="panel === 'location'">
          <button class="nc-geo-btn" type="button" :disabled="locating" @click="locate()"><Icon name="locate"/> {{ locating ? '正在获取位置…' : '使用我的当前位置' }}</button>
          <label class="nc-search"><Icon name="search"/><input v-model="locationQuery" type="search" placeholder="搜索地点、门店或地址" aria-label="搜索地点、门店或地址"/></label>
          <div class="nc-places"><button v-for="p in locations" :key="p.type + p.name + p.lon" type="button" @click="setPoint(p)"><Icon name="pin"/><span><strong>{{ p.name }}</strong><small>{{ p.address || p.type }}</small></span><Icon name="chevron" :size="16"/></button><p v-if="!locations.length" class="nc-muted">没有找到匹配地点，可输入经纬度。</p></div>
          <details class="nc-coords"><summary>输入经纬度（WGS84）</summary><form @submit.prevent="applyCoords"><label class="nc-field">经度<input v-model="manualLon" type="number" step="any" min="-180" max="180" required /></label><label class="nc-field">纬度<input v-model="manualLat" type="number" step="any" min="-90" max="90" required /></label><button class="nc-main-btn" type="submit">使用坐标</button></form></details>
        </template>
        <template v-if="panel === 'detail' && detail">
          <div class="nc-detail-top"><CouponValue :campaign="detail"/><div><span class="nc-tag">{{ kindName(detail) }}</span><h3>{{ detail.name }}</h3></div></div>
          <dl class="nc-facts">
            <div v-if="claimedVoucher"><dt>卡券状态</dt><dd>{{ useLabels[claimedVoucher.useStatus] }}</dd></div>
            <div v-if="selection?.storeName"><dt>最近门店</dt><dd>{{ selection.storeName }} · {{ distance(selection.distanceMeters) }}</dd></div>
            <div><dt>适用门店</dt><dd>{{ names(detail, '门店') }}</dd></div><div><dt>适用商品</dt><dd>{{ names(detail, '商品') }}</dd></div>
            <div><dt>用券门槛</dt><dd>{{ detail.thresholdCents ? '适用商品合计满 ' + yuan(detail.thresholdCents) + ' 元' : '无门槛' }}</dd></div>
            <div v-if="!claimedVoucher"><dt>领取时间</dt><dd>{{ date(detail.claimStart) }} 至 {{ date(detail.claimEnd) }}</dd></div>
            <div><dt>使用时间</dt><dd>{{ validWindow(detail, claimedVoucher) }}</dd></div>
            <div v-if="!claimedVoucher && detail.remainStock != null"><dt>剩余数量</dt><dd>{{ detail.remainStock }} 张</dd></div>
          </dl>
          <p class="nc-note">时间为北京时间。位置用于发现附近好券，使用时按适用门店和商品核算。</p>
          <button v-if="claimedVoucher?.useStatus === 'READY'" class="nc-main-btn nc-block" @click="checkOut(claimedVoucher)">去使用</button>
          <button v-else-if="claimedVoucher || selection?.voucherId" class="nc-alt-btn nc-block" @click="showWallet">查看我的卡包</button>
          <button v-else class="nc-main-btn nc-block" :disabled="claiming != null || detail.claimStatus === 'SOLD_OUT'" @click="claim(selection)">{{ claiming != null ? '领取中…' : couponAction(detail) }}</button>
        </template>
        <Checkout v-if="panel === 'checkout' && selectedVoucher" :key="selectedVoucher.voucherId" :voucher="selectedVoucher" :user-id="user?.id" :catalog="catalog" :preferred-store="selection?.storeId" @busy="checkoutBusy = $event" @redeemed="redeemed" @finish="showWallet"/>
        <p v-if="panelProblem" role="alert" class="nc-error">{{ panelProblem }}</p>
      </div>
    </dialog>
    <div v-if="toast" class="nc-toast" role="status"><Icon name="check" :size="16"/>{{ toast }}</div>
  </main>
</template>
