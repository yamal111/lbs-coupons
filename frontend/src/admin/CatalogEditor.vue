<script setup>
import {reactive, ref} from 'vue'
import {api} from '../api.js'
import {reverseGeocode} from '../geocode.js'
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
const locating = ref(false)
const geoNote = ref('')
const geoPhase = ref('')
const suggestedAddress = ref('')

// Store coordinates are the whole point of the LBS feature, so the admin should not have to
// look them up by hand. One tap fills both fields, then resolves them back to an address so
// the operator only has to append a house number. 6 decimals is about 0.1 m, far beyond what
// a phone's GPS actually resolves.
async function resolveAddress(precision) {
  geoPhase.value = 'resolving'
  geoNote.value = ''
  const address = await reverseGeocode(fields.lon, fields.lat)
  if (address && !fields.address.trim()) {
    fields.address = address
    geoNote.value = precision + '，已按定位填入「' + address + '」，可补门牌号。'
  } else if (address) {
    suggestedAddress.value = address
    geoNote.value = precision + '。已有地址，可用建议地址替换。'
  } else {
    geoNote.value = precision + '。未能解析地址，请手动填写。'
  }
  locating.value = false
  geoPhase.value = ''
}

function locate() {
  if (locating.value || busy.value) return
  geoNote.value = ''
  suggestedAddress.value = ''
  error.value = ''
  if (!navigator.geolocation) { geoNote.value = '浏览器未提供定位，可填入演示坐标。'; return }
  locating.value = true
  geoPhase.value = 'locating'
  navigator.geolocation.getCurrentPosition(position => {
    fields.lon = Number(position.coords.longitude.toFixed(6))
    fields.lat = Number(position.coords.latitude.toFixed(6))
    resolveAddress('已定位，精度约 ' + Math.round(position.coords.accuracy) + ' 米')
  }, failure => {
    locating.value = false
    geoPhase.value = ''
    geoNote.value = failure.code === failure.PERMISSION_DENIED
      ? '浏览器拒绝了定位权限。可在地址栏的站点设置中允许定位，或填入演示坐标。'
      : failure.code === failure.TIMEOUT
        ? '定位超时，请重试或填入演示坐标。'
        : '暂时无法获取定位，请检查系统定位服务，或填入演示坐标。'
  }, {enableHighAccuracy: true, timeout: 12000, maximumAge: 0})
}

async function useDemo() {
  if (locating.value || busy.value) return
  suggestedAddress.value = ''
  error.value = ''
  fields.lon = 121.4737
  fields.lat = 31.2304
  locating.value = true
  geoPhase.value = 'resolving'
  await resolveAddress('已填入上海人民广场坐标')
}

function applySuggested() {
  if (!suggestedAddress.value) return
  fields.address = suggestedAddress.value
  geoNote.value = '已填入建议地址，可补充门牌号。'
  suggestedAddress.value = ''
}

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
          <div class="adm-geo-row">
            <button type="button" class="adm-secondary" :disabled="busy || locating" @click="locate">{{ locating ? (geoPhase === 'resolving' ? '正在解析地址…' : '正在获取定位…') : '使用我的当前位置' }}</button>
            <button type="button" class="adm-link" :disabled="busy || locating" @click="useDemo">填入演示坐标</button>
          </div>
          <p v-if="geoNote" class="adm-geo-note" role="status">{{ geoNote }}<button v-if="suggestedAddress" type="button" class="adm-link" @click="applySuggested">填入建议地址</button></p>
          <div class="adm-grid">
            <label class="adm-field">经度<input type="number" step="any" min="-180" max="180" required placeholder="121.4737" v-model.number="fields.lon"></label>
            <label class="adm-field">纬度<input type="number" step="any" min="-90" max="90" required placeholder="31.2304" v-model.number="fields.lat"></label>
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
