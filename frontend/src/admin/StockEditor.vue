<script setup>
import {ref} from 'vue'
import {api} from '../api.js'
import AdminDialog from './AdminDialog.vue'

const props = defineProps({row:Object,pending:Object})
const emit = defineEmits(['close','saved','pending'])
const direction = ref((props.pending?.delta || 0) < 0 ? -1 : 1)
const quantity = ref(Math.abs(props.pending?.delta || 0) || '')
const request = ref(props.pending)
const busy = ref(false)
const error = ref('')

function newRequestId() {
  if (crypto.randomUUID) return crypto.randomUUID()
  const b = crypto.getRandomValues(new Uint8Array(16))
  b[6] = (b[6] & 15) | 64
  b[8] = (b[8] & 63) | 128
  const h = Array.from(b, v => v.toString(16).padStart(2,'0')).join('')
  return [h.slice(0,8),h.slice(8,12),h.slice(12,16),h.slice(16,20),h.slice(20)].join('-')
}

function keep(value) {
  request.value = value
  emit('pending', value)
}

async function adjust() {
  if (busy.value) return
  error.value = ''
  busy.value = true
  try {
    if (!request.value) keep({delta:direction.value * quantity.value, requestId:newRequestId()})
    await api('/admin/campaigns/' + props.row.id + '/stock', request.value)
    keep(null)
    emit('saved','库存已调整。')
  } catch (e) {
    if (e.status >= 400 && e.status < 500) keep(null)
    error.value = e.message
  } finally { busy.value = false }
}
</script>

<template>
  <AdminDialog title="调整库存" :busy="busy" @close="emit('close')">
    <form class="adm-form" @submit.prevent="adjust">
      <div class="adm-form-body">
        <div class="adm-stock-summary"><strong>{{ row.name }}</strong><span>剩余 {{ row.remainStock }} 张 / 共 {{ row.totalStock }} 张</span></div>
        <div class="adm-grid">
          <label class="adm-field">调整方式<select v-model="direction" :disabled="!!request"><option :value="1">增加库存</option><option :value="-1">减少库存</option></select></label>
          <label class="adm-field">调整数量（张）<input type="number" v-model.number="quantity" min="1" step="1" required :disabled="!!request"></label>
        </div>
        <p class="adm-hint" v-if="request && !busy">上次调整尚未确认，重试将核对同一笔库存操作。</p>
      </div>
      <div class="adm-modal-foot">
        <p v-if="error" class="adm-error" role="alert">{{error}}</p>
        <div class="adm-actions">
          <button type="button" class="adm-secondary" :disabled="busy" @click="emit('close')">关闭</button>
          <button type="submit" class="adm-primary" :disabled="busy">{{ busy ? '正在调整…' : request ? '重试库存调整' : '确认调整' }}</button>
        </div>
      </div>
    </form>
  </AdminDialog>
</template>
