<script setup>
import {computed, onMounted, ref} from 'vue'
import {api} from './api.js'
import CampaignEditor from './admin/CampaignEditor.vue'
import CatalogEditor from './admin/CatalogEditor.vue'
import StockEditor from './admin/StockEditor.vue'
import './admin.css'

const tabs = [
  {id:'campaigns',title:'券活动'}, {id:'stores',title:'门店管理'},
  {id:'products',title:'商品管理'}, {id:'claims',title:'领取记录'}
]
const selected = ref('campaigns')
const catalog = ref({stores:[], products:[]})
const campaigns = ref([])
const claims = ref([])
const modal = ref(null)
const loading = ref(true)
const error = ref('')
const notice = ref('')
const query = ref('')
const onlineBusy = ref(null)
let loadNumber = 0
const pendingKey = 'nearby-coupons.admin.stock-pending'
function readPending() {
  try { return JSON.parse(sessionStorage.getItem(pendingKey)) || {} } catch { return {} }
}
const pendingStocks = ref(readPending())

const rows = computed(() => {
  const list = selected.value === 'campaigns' ? campaigns.value : selected.value === 'claims' ? claims.value : catalog.value[selected.value]
  const q = query.value.trim().toLocaleLowerCase()
  if (!q) return list
  return list.filter(row => [row.name, row.address, row.campaignName, row.username, row.voucherId]
    .some(value => value != null && String(value).toLocaleLowerCase().includes(q)))
})
const currentTab = computed(()=>tabs.find(tab => tab.id === selected.value))
const addLabel = computed(()=>({campaigns:'新建活动', stores:'新增门店', products:'新增商品'}[selected.value]))
const searchLabel = computed(()=>({campaigns:'搜索活动名称', stores:'搜索门店或地址', products:'搜索商品名称',claims:'搜索活动、用户或券编号'}[selected.value]))

async function load() {
  const number = ++loadNumber
  const tab = selected.value
  error.value = ''
  loading.value = true
  try {
    if (tab === 'campaigns') {
      const [items, inventory] = await Promise.all([api('/admin/campaigns'), api('/catalog')])
      if (number === loadNumber) { campaigns.value = items; catalog.value = inventory }
    } else if (tab === 'claims') {
      const items = await api('/admin/claims')
      if (number === loadNumber) claims.value = items
    } else {
      const inventory = await api('/catalog')
      if (number === loadNumber) catalog.value = inventory
    }
  } catch (e) { if (number === loadNumber) error.value = e.message }
  finally { if (number === loadNumber) loading.value = false }
}
function switchTab(id) {
  if (selected.value === id) return
  selected.value = id
  query.value = ''
  notice.value = ''
  load()
}
function open(type,row = {}) {
  notice.value = ''
  modal.value = {type,row}
}
function saved(message) {
  modal.value = null
  notice.value = message
  load()
}
function setPending(value) {
  const id = modal.value.row.id
  if (value) pendingStocks.value[id] = value
  else delete pendingStocks.value[id]
  try { sessionStorage.setItem(pendingKey,JSON.stringify(pendingStocks.value)) } catch { /* Keep this tab's in-memory retry key. */ }
}
async function toggleOnline(row) {
  if (onlineBusy.value !== null) return
  const tab = selected.value
  onlineBusy.value = row.id
  notice.value = ''
  error.value = ''
  try {
    await api('/admin/campaigns/' + row.id + '/online',{online:!row.online})
    if (selected.value === tab) {
      notice.value = row.online ? '活动已下架。' : '活动已上架。'
      await load()
    }
  } catch (e) { if (selected.value === tab) error.value = e.message }
  finally { onlineBusy.value = null }
}
function money(cents) { return new Intl.NumberFormat('zh-CN',{maximumFractionDigits:2}).format(cents / 100) }
function date(iso) {
  if (!iso) return '—'
  const value = new Date(iso)
  if (!Number.isFinite(value.getTime())) return '时间无效'
  return value.toLocaleString('zh-CN',{year:'numeric',month:'2-digit', day:'2-digit', hour:'2-digit', minute:'2-digit',hour12:false})
}
onMounted(load)
</script>

<template>
  <main class="adm">
    <header class="adm-header">
      <div class="adm-title"><span class="adm-brand-ticket" aria-hidden="true">券</span><h1>商户工作台</h1></div>
      <nav aria-label="后台模块" class="adm-tabs">
        <button v-for="tab in tabs" :key="tab.id" type="button" :aria-current="selected === tab.id ? 'page' : undefined" :class="{active:selected===tab.id}" @click="switchTab(tab.id)">{{ tab.title }}</button>
      </nav>
    </header>
    <section class="adm-section">
      <div class="adm-toolbar">
        <div class="adm-section-title"><h2>{{ currentTab.title }}</h2><span v-if="!loading && !error">{{ rows.length }} {{ selected==='stores' ? '家' : selected==='products' ? '件' : selected==='claims' ? '条' : '个' }}</span></div>
        <div class="adm-tools">
          <label class="adm-search"><i aria-hidden="true"></i><input v-model="query" type="search" :aria-label="searchLabel" :placeholder="searchLabel"></label>
          <button type="button" class="adm-secondary" :disabled="loading" @click="load">刷新</button>
          <button type="button" class="adm-primary" v-if="addLabel" :disabled="loading || !!error" @click="open(selected)"><span aria-hidden="true">＋</span>{{ addLabel }}</button>
        </div>
      </div>
      <p v-if="notice" class="adm-notice" role="status">{{ notice }}</p>
      <p v-if="error" class="adm-error adm-list-error" role="alert">{{ error }} <button type="button" class="adm-link" @click="load">重新加载</button></p>
      <p v-if="loading" class="adm-empty" role="status">正在加载…</p>
      <p v-else-if="!rows.length && !error" class="adm-empty">{{ query ? '没有匹配的结果。' : selected==='claims' ? '还没有用户领取优惠券。' : '暂无数据，可点击「' + addLabel + '」添加。' }}</p>
      <div v-if="!loading && rows.length" class="adm-table-wrap">
        <table v-if="selected==='campaigns'" class="adm-table adm-campaign-table">
          <thead><tr><th>活动 / 优惠</th><th>领取时段</th><th>剩余 / 总库存</th><th>状态</th><th>操作</th></tr></thead>
          <tbody><tr v-for="row in rows" :key="row.id">
            <td class="adm-campaign-cell" data-label="活动"><div class="adm-campaign">
              <span class="adm-face" :class="{percent:row.kind==='PERCENT'}">{{ row.kind==='AMOUNT' ? '¥' + money(row.value) : row.value / 10 + '折' }}</span>
              <div><strong>{{ row.name }}</strong><small>{{ row.thresholdCents ? '满 ' + money(row.thresholdCents) + ' 元可用' : '无消费门槛' }}</small></div>
            </div></td>
            <td data-label="领取时段" class="adm-dates"><span>{{ date(row.claimStart) }}</span><small>至 {{ date(row.claimEnd) }}</small></td>
            <td data-label="库存"><strong class="adm-stock-count">{{ row.remainStock }}</strong><span class="adm-muted"> / {{ row.totalStock }}</span></td>
            <td data-label="状态"><span class="adm-state" :class="{live:row.online}">{{ row.online ? '已上架' : '已下架' }}</span></td>
            <td data-label="操作"><div class="adm-row-actions"><button class="adm-link" @click="open('campaigns',row)">编辑</button><button class="adm-link" @click="open('stock',row)">调库存</button><button class="adm-link" :disabled="onlineBusy!==null" @click="toggleOnline(row)">{{row.online ? '下架' : '上架'}}</button></div></td>
          </tr></tbody>
        </table>
        <table v-else-if="selected==='claims'" class="adm-table">
          <thead><tr><th>活动名称</th><th>领取用户</th><th>券编号</th><th>领取时间</th></tr></thead>
          <tbody><tr v-for="row in rows" :key="row.voucherId"><td data-label="活动"><strong>{{row.campaignName}}</strong></td><td data-label="领取用户">{{row.username}}</td><td data-label="券编号">{{row.voucherId}}</td><td data-label="领取时间">{{date(row.claimedAt)}}</td></tr></tbody>
        </table>
        <table v-else class="adm-table">
          <thead><tr><th>{{ selected==='stores' ? '门店名称' : '商品名称' }}</th><th>{{ selected==='stores' ? '地址' : '单价' }}</th><th v-if="selected==='stores'">经度 / 纬度</th><th>状态</th><th>操作</th></tr></thead>
          <tbody><tr v-for="row in rows" :key="row.id"><td data-label="名称"><strong>{{row.name}}</strong></td>
            <td :data-label="selected==='stores' ? '地址' : '单价'">{{ selected==='stores' ? row.address : '¥' + money(row.priceCents) }}</td>
            <td v-if="selected==='stores'" data-label="经度 / 纬度" class="adm-coords">{{row.lon}} / {{row.lat}}</td>
            <td data-label="状态"><span class="adm-state" :class="{live:row.active}">{{ selected==='stores' ? row.active ? '营业中' : '已停业' : row.active ? '在售' : '已停售' }}</span></td>
            <td data-label="操作"><button type="button" class="adm-link" @click="open(selected,row)">编辑</button></td>
          </tr></tbody>
        </table>
      </div>
    </section>
    <CampaignEditor v-if="modal?.type==='campaigns'" :row="modal.row" :stores="catalog.stores" :products="catalog.products" @close="modal=null" @saved="saved"/>
    <StockEditor v-else-if="modal?.type==='stock'" :row="modal.row" :pending="pendingStocks[modal.row.id]" @pending="setPending" @close="modal=null" @saved="saved"/>
    <CatalogEditor v-else-if="modal" :type="modal.type" :row="modal.row" @close="modal=null" @saved="saved"/>
  </main>
</template>
