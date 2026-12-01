<script setup>
import {reactive, ref} from 'vue'
import {api} from '../api.js'
import {draftCampaign, campaignPayload} from './campaign.mjs'
import AdminDialog from './AdminDialog.vue'

const props = defineProps({row:{type:Object, default:()=>({})}, stores:Array, products:Array})
const emit = defineEmits(['close','saved'])
const original = ref(props.row)
const form = reactive(draftCampaign(props.row))
const busy = ref(false)
const error = ref('')
const conflict = ref(false)
const timezone = Intl.DateTimeFormat().resolvedOptions().timeZone
const scopes = [{key:'store', name:'门店'}, {key:'product', name:'商品'}]

async function save() {
  if (busy.value || conflict.value) return
  error.value = ''
  busy.value = true
  try {
    const body = campaignPayload(form,original.value)
    await api('/admin/campaigns' + (original.value.id != null ? '/' + original.value.id : ''), body)
    emit('saved',original.value.id != null ? '活动已更新。' : '活动已创建。')
  } catch (e) {
    conflict.value = e.status === 409 && original.value.id != null
    error.value = conflict.value ? '活动已被其他操作更新。载入最新版本后可重新编辑。' : e.message
  } finally { busy.value = false }
}

async function reloadLatest() {
  busy.value = true
  try {
    const latest = (await api('/admin/campaigns')).find(item => item.id === original.value.id)
    if (!latest) throw new Error('此活动已不存在。')
    original.value = latest
    Object.assign(form,draftCampaign(latest))
    conflict.value = false
    error.value = ''
  } catch (e) { error.value = e.message }
  finally { busy.value = false }
}
</script>

<template>
  <AdminDialog :title="original.id != null ? '编辑活动' : '新建活动'" :busy="busy" @close="emit('close')">
    <form class="adm-form" @submit.prevent="save">
      <div class="adm-form-body">
        <label class="adm-field">活动名称<input v-model.trim="form.name" required maxlength="100" placeholder="例如，周末咖啡满减券"></label>
        <fieldset>
          <legend>优惠规则</legend>
          <div class="adm-grid">
            <label class="adm-field">券种<select v-model="form.kind" @change="form.value = ''"><option value="AMOUNT">满减券</option><option value="PERCENT">折扣券</option></select></label>
            <label class="adm-field" v-if="form.kind === 'AMOUNT'">面额（元）<input v-model.number="form.value" type="number" min="0.01" step="0.01" required></label>
            <label class="adm-field" v-else>折扣（折）<input v-model.number="form.value" type="number" min="0.1" max="9.9" step="0.1" placeholder="例如 8.5" required></label>
            <label class="adm-field">消费门槛（元）<input v-model.number="form.threshold" type="number" min="0" step="0.01" required></label>
            <label class="adm-field" v-if="original.id == null">发行库存（张）<input v-model.number="form.totalStock" type="number" min="0" step="1" required></label>
          </div>
        </fieldset>
        <fieldset v-for="scope in scopes" :key="scope.key">
          <legend>适用{{ scope.name }}</legend>
          <div class="adm-choice">
            <label><input type="radio" v-model="form[scope.key+'Scope']" :name="scope.key" value="ALL">全部{{ scope.name }}</label>
            <label><input type="radio" v-model="form[scope.key+'Scope']" :name="scope.key" value="SPECIFIED">指定{{ scope.name }}</label>
          </div>
          <div v-if="form[scope.key+'Scope']==='SPECIFIED'" class="adm-scope-list">
            <label v-for="item in (scope.key==='store' ? stores : products)" :key="item.id"><input type="checkbox" :value="item.id" v-model="form[scope.key+'Ids']">{{ item.name }}<small v-if="!item.active">已停用</small></label>
            <span v-if="!(scope.key==='store' ? stores : products).length">请先在后台添加{{ scope.name }}。</span>
          </div>
        </fieldset>
        <fieldset>
          <legend>领取时段</legend>
          <p class="adm-hint">以下时间均使用本地时区 {{ timezone }}。</p>
          <div class="adm-grid">
            <label class="adm-field">开始领取<input v-model="form.claimStart" type="datetime-local" step="any" required></label>
            <label class="adm-field">截止领取<input v-model="form.claimEnd" type="datetime-local" step="any" required></label>
          </div>
        </fieldset>
        <fieldset>
          <legend>使用有效期</legend>
          <div class="adm-choice">
            <label><input type="radio" v-model="form.validity" value="DAYS" name="validity">领取后生效</label>
            <label><input type="radio" v-model="form.validity" value="FIXED" name="validity">固定期限</label>
          </div>
          <label class="adm-field adm-half" v-if="form.validity === 'DAYS'">领取后有效天数<input type="number" min="1" max="36500" step="1" v-model.number="form.validDays" required></label>
          <div class="adm-grid" v-else>
            <label class="adm-field">有效期开始<input v-model="form.validFrom" type="datetime-local" step="any" required></label>
            <label class="adm-field">有效期结束<input v-model="form.validUntil" type="datetime-local" step="any" required></label>
          </div>
        </fieldset>
        <label class="adm-choice" v-if="original.id == null"><input v-model="form.online" type="checkbox">创建后立即上架</label>
      </div>
      <div class="adm-modal-foot">
        <p v-if="error" class="adm-error" role="alert">{{ error }}</p>
        <div class="adm-actions">
          <button type="button" class="adm-secondary" :disabled="busy" @click="emit('close')">取消</button>
          <button v-if="conflict" type="button" class="adm-primary" :disabled="busy" @click="reloadLatest">载入最新版本</button>
          <button v-else type="submit" class="adm-primary" :disabled="busy">{{ busy ? '正在保存…' : '保存活动' }}</button>
        </div>
      </div>
    </form>
  </AdminDialog>
</template>
