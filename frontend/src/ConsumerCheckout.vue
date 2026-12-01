<script setup>
import { computed, ref, watch } from 'vue'
import { api } from './api.js'
import { orderFor, yuan } from './consumer-model.mjs'
import Icon from './ConsumerIcon.vue'

const props = defineProps({ voucher: Object, catalog: Object, userId: [String, Number], preferredStore: [String, Number] })
const emit = defineEmits(['redeemed', 'finish', 'busy'])
const campaign = props.voucher.campaign
const eligible = (scope, ids, id) => scope === 'ALL' || (ids || []).some(value => String(value) === String(id))
const stores = computed(() => props.catalog.stores.filter(store => store.active && eligible(campaign.storeScope, campaign.storeIds, store.id)))
const products = computed(() => props.catalog.products.filter(product => product.active))
const productAllowed = id => eligible(campaign.productScope, campaign.productIds, id)
const storageKey = 'nearby.order.' + props.userId + '.' + props.voucher.voucherId
let previous
try { previous = JSON.parse(sessionStorage.getItem(storageKey)) } catch { /* A new order works with storage disabled. */ }
const storeId = ref((stores.value.find(store => store.id === previous?.storeId) || stores.value.find(store => store.id === props.preferredStore) || stores.value[0])?.id || '')
const quantities = ref(Object.fromEntries((previous?.items || []).filter(item => products.value.some(p => p.id === item.productId)).map(item => [item.productId, item.quantity])))
const busy = ref(false)
const message = ref('')
const quote = ref(null)
const receipt = ref(null)
const selected = computed(() => products.value.filter(p => Number(quantities.value[p.id]) > 0))
watch([storeId, quantities], () => { quote.value = null; message.value = '' }, { deep: true, flush: 'sync' })
watch(busy, value => emit('busy', value), { flush: 'sync' })

function setQuantity(id, value) {
  quantities.value[id] = Math.min(999, Math.max(0, Math.floor(Number(value) || 0)))
}

async function submit(redeem) {
  if (busy.value || !selected.value.length || !storeId.value || (redeem && !quote.value)) return
  const payload = orderFor(props.voucher.voucherId, storeId.value, quantities.value, previous)
  previous = payload
  try { sessionStorage.setItem(storageKey, JSON.stringify(payload)) } catch { /* The key still persists for this open checkout. */ }
  busy.value = true
  message.value = ''
  try {
    const result = await api(redeem ? '/redeem' : '/quote', redeem ? {...payload,expectedQuote:quote.value} : payload)
    if (redeem) {
      receipt.value = result
      try { sessionStorage.removeItem(storageKey) } catch { /* The order has already been confirmed. */ }
      emit('redeemed')
    } else quote.value = result
  } catch (error) {
    if (redeem && error.status === 409) quote.value = null
    message.value = error.message
  } finally { busy.value = false }
}
</script>
<template>
  <template v-if="receipt">
    <div class="nc-receipt">
      <span class="nc-success-icon"><Icon name="check" :size="31"/></span>
      <h3>优惠券已核销</h3><p>{{ campaign.name }}</p>
      <div class="nc-saved">已优惠 <strong>¥{{ yuan(receipt.discountCents) }}</strong></div>
    </div>
    <dl class="nc-facts nc-totals"><div><dt>订单金额</dt><dd>¥{{ yuan(receipt.subtotalCents) }}</dd></div><div><dt>模拟应付</dt><dd>¥{{ yuan(receipt.payableCents) }}</dd></div></dl>
    <button type="button" class="nc-main-btn nc-block" @click="$emit('finish')">返回我的卡包</button>
  </template>
  <form v-else @submit.prevent="submit(!!quote)">
    <p class="nc-check-campaign"><Icon name="ticket"/> {{ campaign.name }}</p>
    <label class="nc-field">使用门店
      <select v-model="storeId" required :disabled="busy"><option v-if="!stores.length" value="">暂无适用的营业门店</option><option v-for="store in stores" :key="store.id" :value="store.id">{{ store.name }}</option></select>
    </label>
    <h3 class="nc-small-title">选择商品</h3>
    <div class="nc-products">
      <div v-for="product in products" :key="product.id" class="nc-product">
        <div><strong>{{ product.name }}</strong><small>¥{{ yuan(product.priceCents) }} <span v-if="!productAllowed(product.id)"> · 不参与抵扣</span></small></div>
        <div class="nc-stepper"><button type="button" :aria-label="'减少' + product.name" :disabled="busy || !quantities[product.id]" @click="setQuantity(product.id, (quantities[product.id] || 0) - 1)"><Icon name="minus" :size="14"/></button>
          <input type="number" inputmode="numeric" :aria-label="product.name + '数量'" min="0" max="999" step="1" :value="quantities[product.id] || 0" :disabled="busy" @input="setQuantity(product.id, $event.target.value); $event.target.value = quantities[product.id]" />
          <button type="button" :aria-label="'增加' + product.name" :disabled="busy || quantities[product.id] >= 999" @click="setQuantity(product.id, Number(quantities[product.id] || 0) + 1)"><Icon name="plus" :size="14"/></button>
        </div>
      </div>
      <p v-if="!products.length" class="nc-muted">暂无在售商品。</p>
    </div>
    <dl v-if="quote" class="nc-facts nc-totals" aria-live="polite"><div><dt>商品合计</dt><dd>¥{{ yuan(quote.subtotalCents) }}</dd></div><div><dt>参与优惠的金额</dt><dd>¥{{ yuan(quote.eligibleCents) }}</dd></div><div><dt>优惠抵扣</dt><dd>−¥{{ yuan(quote.discountCents) }}</dd></div><div><dt>模拟应付</dt><dd><b>¥{{ yuan(quote.payableCents) }}</b></dd></div></dl>
    <p v-if="message" class="nc-error" role="alert">{{ message }}</p>
    <p class="nc-note">试算后可确认核销，整个流程仅模拟结账。</p>
    <button type="submit" class="nc-main-btn nc-block" :disabled="busy || !storeId || !selected.length">{{ busy ? '处理中…' : quote ? '确认模拟核销' : '试算优惠' }}</button>
  </form>
</template>
