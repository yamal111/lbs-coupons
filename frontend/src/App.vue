<script setup>
import {computed, defineAsyncComponent, nextTick, onMounted, onUnmounted, ref, watch} from 'vue'
import {api} from './api.js'
import Consumer from './Consumer.vue'
// The consumer never pays for the operator console: measured 123 kB -> 103 kB entry JS.
const Admin = defineAsyncComponent(() => import('./Admin.vue'))

// Two doors, one session. Nothing is rendered until a door is chosen and entered: the backend
// has a single /api/login and decides the role, the frontend only decides which door you used.
const user = ref({role:'GUEST'})
const ready = ref(false)
const hash = ref(location.hash)
const adminRoute = computed(() => hash.value === '#/admin')
const signedIn = computed(() => user.value.role !== 'GUEST')
const view = computed(() => {
  if (!signedIn.value) return 'entry'
  if (adminRoute.value) return user.value.role === 'ADMIN' ? 'admin' : 'entry'
  return 'consumer'
})
const door = ref('consumer')
const registering = ref(false)
const username = ref('')
const password = ref('')
const pending = ref(false)
const message = ref('')
const appError = ref('')
const accountField = ref(null)
const roleLabel = computed(() => user.value.role === 'ADMIN' ? '管理员' : user.value.role === 'USER' ? '消费者' : '游客')
const formTitle = computed(() => door.value === 'admin' ? '管理员登录' : registering.value ? '创建消费者账号' : '消费者登录')
const submitLabel = computed(() => door.value === 'admin' ? '登录运营后台' : registering.value ? '注册并进入' : '登录并进入')

const syncRoute = () => { hash.value = location.hash; window.scrollTo(0,0) }
function expire() { user.value = {role:'GUEST'} }

async function restore() {
  appError.value = ''
  try {
    user.value = await api('/me')
    // A returning operator belongs in the console, not the coupon list.
    if (user.value.role === 'ADMIN' && !adminRoute.value) { location.hash = '#/admin'; hash.value = '#/admin' }
    ready.value = true
  } catch (e) { appError.value = e.message }
}
onMounted(() => {
  window.addEventListener('hashchange',syncRoute)
  window.addEventListener('session-expired',expire)
  restore()
})
onUnmounted(() => {
  window.removeEventListener('hashchange',syncRoute)
  window.removeEventListener('session-expired',expire)
})
// Arriving at #/admin while signed out should preselect the operator door.
watch([hash,signedIn], () => {
  if (!signedIn.value) door.value = adminRoute.value ? 'admin' : 'consumer'
}, {immediate:true})

async function switchDoor(next) {
  if (door.value === next) return
  door.value = next
  registering.value = false
  message.value = ''
  await nextTick(); accountField.value?.focus()
}
async function submit() {
  if (pending.value) return
  pending.value = true; message.value = ''
  try {
    const action = door.value === 'admin' || !registering.value ? 'login' : 'register'
    const identity = await api('/' + action, {username:username.value, password:password.value})
    if (door.value === 'admin' && identity.role !== 'ADMIN') {
      // Using the operator door with a consumer account must not silently sign them in as a
      // consumer: roll the session back and say what happened.
      await api('/logout', {}).catch(() => {})
      user.value = {role:'GUEST'}
      message.value = '该账号是消费者账号，不能进入运营后台。请使用管理员账号，或改走消费者入口。'
      return
    }
    user.value = identity
    password.value = ''
    const target = identity.role === 'ADMIN' ? '#/admin' : '#/'
    if (location.hash !== target) { location.hash = target }
    hash.value = target
  } catch (e) { message.value = e.message }
  finally { pending.value = false }
}
async function logout() {
  try {
    await api('/logout',{}); expire(); appError.value = ''
    if (location.hash) { location.hash = '' }
    hash.value = ''
  } catch (e) { appError.value = e.message }
}
</script>

<template>
  <header v-if="view !== 'entry'" class="sitebar"><div class="sitebar-inner">
    <a class="brand" href="#/"><span class="ticket-logo" aria-hidden="true"><i></i></span>附近有券</a>
    <div class="sitebar-right">
      <nav class="entry-switch" aria-label="站点入口">
        <a href="#/" :class="{ on: !adminRoute }" :aria-current="adminRoute ? undefined : 'page'">消费者</a>
        <a href="#/admin" :class="{ on: adminRoute }" :aria-current="adminRoute ? 'page' : undefined">运营后台</a>
      </nav>
      <div class="session">
        <span class="account-chip"><i :class="{ adm: user.role==='ADMIN' }">{{ roleLabel }}</i><span class="account-name">{{ user.username }}</span></span>
        <button class="session-button" @click="logout">退出</button>
      </div>
    </div>
  </div></header>

  <div v-if="appError" class="site-note" role="alert">{{appError}} <button @click="restore">重试</button></div>
  <div v-if="!ready && !appError" class="boot" role="status"><i aria-hidden="true"></i>正在加载…</div>

  <main v-if="view === 'entry'" class="entry">
    <div class="entry-brand"><span class="ticket-logo big" aria-hidden="true"><i></i></span><h1>附近有券</h1></div>
    <p class="entry-lede">选择入口并使用对应账号登录。消费者浏览 5 公里内的门店优惠，运营管理负责门店、商品与发券活动。</p>
    <div class="entry-doors" role="tablist" aria-label="选择入口">
      <button type="button" role="tab" class="door" :class="{ on: door==='consumer' }" :aria-selected="door==='consumer'" @click="switchDoor('consumer')">
        <strong>消费者</strong><span>浏览附近好券、领取到卡包、到店核销</span>
      </button>
      <button type="button" role="tab" class="door" :class="{ on: door==='admin' }" :aria-selected="door==='admin'" @click="switchDoor('admin')">
        <strong>运营管理</strong><span>管理门店坐标、商品、券规则与库存</span>
      </button>
    </div>
    <form class="entry-form" @submit.prevent="submit">
      <h2>{{ formTitle }}</h2>
      <p v-if="door==='admin'" class="entry-hint">管理员账号在部署时生成，初始账号 <code>admin</code>，密码见项目 <code>.env</code> 的 <code>ADMIN_PASSWORD</code>。</p>
      <p v-else-if="signedIn" class="entry-hint">当前已以消费者 <strong>{{ user.username }}</strong> 登录。在别的入口登录会替换当前会话，卡包数据仍然保留。</p>
      <label>账号<input ref="accountField" required v-model.trim="username" autocomplete="username" minlength="3" maxlength="40" pattern="[A-Za-z0-9_]{3,40}" placeholder="字母、数字或下划线"></label>
      <label>密码<input required v-model="password" type="password" minlength="8" :autocomplete="registering ? 'new-password' : 'current-password'" placeholder="至少 8 个字符"></label>
      <p role="alert" v-if="message" class="entry-error">{{message}}</p>
      <button class="entry-submit" :disabled="pending">{{pending ? '处理中…' : submitLabel}}</button>
      <button v-if="door==='consumer'" class="entry-switch" type="button" :disabled="pending" @click="registering=!registering;message=''">{{registering ? '已有账号，去登录' : '还没有账号？创建一个'}}</button>
      <p v-else class="entry-hint">消费者请改走「消费者」入口注册或登录。</p>
    </form>
    <p class="entry-foot">演示数据与门店坐标均为虚构，仅用于功能演示。</p>
  </main>

  <template v-if="view === 'consumer'"><Consumer :user="user"/></template>
  <template v-else-if="view === 'admin'"><Admin/></template>
</template>

<style>
:root{font-family:"DM Sans","Microsoft YaHei",system-ui,sans-serif;color:#202641;background:#f8f9fc;font-synthesis:none}
*{box-sizing:border-box}body{margin:0}button,input,select,textarea{font:inherit}button{cursor:pointer}button:disabled{cursor:default}
:focus-visible{outline:3px solid #4861be;outline-offset:3px}
.sitebar{background:white;border-bottom:1px solid #dee2ed}.sitebar-inner{max-width:1220px;padding:0 clamp(16px,4vw,54px);margin:auto;min-height:66px;display:flex;align-items:center;justify-content:space-between;gap:12px}
.brand{font-weight:850;font-size:21px;letter-spacing:.02em;color:#202950;text-decoration:none;display:flex;gap:10px;align-items:center;white-space:nowrap}
.ticket-logo{position:relative;width:31px;height:22px;border-radius:5px;background:#3444a4;transform:rotate(-9deg);display:inline-block}.ticket-logo:before,.ticket-logo:after{content:"";background:white;border-radius:50%;width:7px;height:7px;position:absolute;top:8px}.ticket-logo:before{left:-4px}.ticket-logo:after{right:-4px}.ticket-logo i{position:absolute;left:20px;top:4px;bottom:4px;border-left:2px dashed #c6d0ff}
.ticket-logo.big{width:44px;height:31px;border-radius:7px}.ticket-logo.big:before,.ticket-logo.big:after{width:10px;height:10px;top:11px}.ticket-logo.big:before{left:-5px}.ticket-logo.big:after{right:-5px}.ticket-logo.big i{left:29px;top:5px;bottom:5px}
.sitebar-right{display:flex;align-items:center;gap:18px;min-width:0}
.entry-switch{display:flex;gap:2px;padding:3px;background:#f1f4fa;border-radius:9px}
.entry-switch a{padding:6px 13px;border-radius:7px;color:#4a5570;text-decoration:none;font-weight:650;font-size:13.5px;white-space:nowrap}
.entry-switch a.on{background:white;color:#2c3a86;box-shadow:0 1px 3px #1b2a5020}
.session{display:flex;align-items:center;gap:10px;min-width:0}
.session-button,.site-note button{color:#303e85;background:#eff2fc;border:0;border-radius:8px;padding:8px 14px;font-weight:650;font-size:14px;white-space:nowrap}
.account-chip{display:inline-flex;align-items:center;gap:7px;font-size:13px;color:#3c465e;min-width:0}
.account-chip i{font-style:normal;font-weight:700;font-size:11px;line-height:1;padding:4px 7px;border-radius:5px;background:#eaeefb;color:#3b4b93;white-space:nowrap}
.account-chip i.adm{background:#f2e8fb;color:#6b3fa0}
.account-name{max-width:12ch;text-overflow:ellipsis;overflow:hidden;white-space:nowrap}
.site-note{max-width:680px;margin:8vh auto;padding:30px;background:white;border-radius:16px}
.boot{display:flex;align-items:center;justify-content:center;gap:11px;max-width:680px;margin:12vh auto;padding:30px;color:#596782;font-size:14px}
.boot i{width:17px;height:17px;flex:none;border-radius:50%;border:2px solid #cfd9f5;border-top-color:#3444a4;animation:boot-spin .8s linear infinite}
@keyframes boot-spin{to{transform:rotate(360deg)}}
@media (prefers-reduced-motion:reduce){.boot i{animation-duration:2.4s}}

/* Entry page: the first screen is a door, not a coupon list. */
.entry{max-width:820px;margin:0 auto;padding:clamp(34px,7vh,84px) clamp(18px,4vw,32px) 60px}
.entry-brand{display:flex;align-items:center;gap:14px;justify-content:center}
.entry-brand h1{margin:0;font-size:clamp(28px,4.4vw,38px);font-weight:850;letter-spacing:-.02em;color:#1d2a5e}
.entry-lede{max-width:52ch;margin:16px auto 0;text-align:center;color:#55617e;line-height:1.7;font-size:14.5px}
.entry-doors{display:grid;grid-template-columns:1fr 1fr;gap:14px;margin:30px 0 20px}
.door{display:grid;gap:6px;text-align:left;padding:18px 20px;border:1px solid #d9e0ee;border-radius:14px;background:white;color:#3c465e;transition:border-color .15s,box-shadow .15s,transform .15s}
.door strong{font-size:16.5px;color:#22305f}
.door span{font-size:13px;line-height:1.55;color:#657190}
.door.on{border-color:#4a5cb8;box-shadow:0 8px 26px #2b3a7a1f;transform:translateY(-1px)}
.door.on strong{color:#2b3f9e}
.entry-form{display:grid;gap:13px;padding:24px;background:white;border:1px solid #e1e6f0;border-radius:16px;box-shadow:0 12px 40px #1b2a500f}
.entry-form h2{margin:0;font-size:21px;font-weight:770;letter-spacing:-.02em;color:#202950}
.entry-form label{display:grid;gap:6px;font-size:13.5px;font-weight:650;color:#3c465e}
.entry-form input{min-height:44px;padding:9px 12px;background:white;color:#202641;border:1px solid #b8c1d2;border-radius:8px;font-size:16px}
.entry-form input:focus{border-color:#4a5cb8;outline:none;box-shadow:0 0 0 3px #4a5cb826}
.entry-submit{background:#303d92;color:white;border:0;border-radius:9px;padding:12px;font-weight:650;font-size:15px}
.entry-submit:hover:enabled{background:#28347c}
.entry-switch{border:0;background:transparent;color:#303d92;font-weight:600;font-size:14px}
.entry-error{margin:0;color:#983d25;font-size:13.5px}
.entry-hint{margin:0;color:#5a6580;font-size:13px;line-height:1.65}
.entry-hint code{background:#f1f4fa;border-radius:4px;padding:1px 5px;font-size:12px}
.entry-hint strong{color:#202641}
.entry-foot{margin:22px 0 0;text-align:center;color:#8a93a8;font-size:12.5px}
@media(max-width:620px){
  .entry-doors{grid-template-columns:1fr;gap:10px}
  .entry-form{padding:20px}
  .entry-lede{font-size:13.5px}
  .sitebar-right{gap:10px}.entry-switch a{padding:6px 10px;font-size:13px}.account-name{display:none}.session-button{padding:7px 11px;font-size:13px}
}
</style>