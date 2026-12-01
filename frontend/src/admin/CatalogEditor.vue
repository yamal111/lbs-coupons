<script setup>
import {reactive, ref} from 'vue'
import {api} from '../api.js'
import AdminDialog from './AdminDialog.vue'

const props = defineProps({type:String,row:{type:Object,default:()=>({})}})
const emit = defineEmits(['close','saved'])
const store = props.type === 'stores'
const noun = store ? '门店' : '商品'
const fields = reactive({
  name:props.row.name || '', address:props.row.address || '',
  lon:props.row.lon ?? '', lat:props.row.lat ?? '',
  price:props.row.priceCents == null ? '' : props.row.priceCents / 100,
  active:props.row.active ?? true
})
const busy = ref(false)
const error = ref('')

async function save() {
  if (busy.value) return
  error.value = ''
  busy.value = true
  try {
    if (!fields.name.trim() || (store && !fields.address.trim())) throw new Error('请填写完整信息。')
    const details = store
      ? {address:fields.address.trim(),lon:fields.lon,lat:fields.lat}
      : {priceCents:Math.round(fields.price*100)}
    await api('/admin/' + props.type, {
      ...(props.row.id != null ? {id:props.row.id} : {}), name:fields.name.trim(),
      active:fields.active, ...details
    })
    emit('saved',noun + '已保存。')
  } catch (e) { error.value = e.message }
  finally { busy.value = false }
}
</script>

<template>
  <AdminDialog :title="(row.id != null ? '编辑' : '新增') + noun" :busy="busy" @close="emit('close')">
    <form class="adm-form" @submit.prevent="save">
      <div class="adm-form-body">
        <label class="adm-field">{{ noun }}名称<input v-model.trim="fields.name" required maxlength="100"></label>
        <template v-if="store">
          <label class="adm-field">门店地址<input v-model.trim="fields.address" required maxlength="250"></label>
          <div class="adm-grid">
            <label class="adm-field">经度<input type="number" step="any" min="-180" max="180" required v-model.number="fields.lon"></label>
            <label class="adm-field">纬度<input type="number" step="any" min="-90" max="90" required v-model.number="fields.lat"></label>
          </div>
        </template>
        <label v-else class="adm-field">商品单价（元）<input type="number" min="0" step="0.01" required v-model.number="fields.price"></label>
        <label class="adm-choice"><input type="checkbox" v-model="fields.active">{{ store ? '门店营业中' : '商品在售' }}</label>
      </div>
      <div class="adm-modal-foot">
        <p v-if="error" class="adm-error" role="alert">{{error}}</p>
        <div class="adm-actions">
          <button type="button" class="adm-secondary" :disabled="busy" @click="emit('close')">取消</button>
          <button type="submit" class="adm-primary" :disabled="busy">{{ busy ? '正在保存…' : '保存' + noun }}</button>
        </div>
      </div>
    </form>
  </AdminDialog>
</template>
