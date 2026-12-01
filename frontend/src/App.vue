<script setup>
import {computed, nextTick, onMounted, onUnmounted, ref} from 'vue'
import {api} from './api.js'
import Consumer from './Consumer.vue'
import Admin from './Admin.vue'

const user = ref({role:'GUEST'})
const ready = ref(false)
const hash = ref(location.hash)
const admin = computed(() => hash.value === '#/admin')
const dialog = ref(null)
const accountField = ref(null)
const mode = ref('login')
const username = ref('')
const password = ref('')
const pending = ref(false)
const message = ref('')
const appError = ref('')
const syncRoute = () => { hash.value = location.hash; window.scrollTo(0,0) }
function expire() { user.value = {role:'GUEST'} }
async function restore() {
  appError.value = ''
  try { user.value = await api('/me'); ready.value = true }
  catch (e) { appError.value = e.message }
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
async function openLogin() {
  mode.value = 'login'; message.value = ''; password.value = ''
  if (!dialog.value.open) dialog.value.showModal()
  await nextTick(); accountField.value?.focus()
}
async function submit() {
  if (pending.value) return
  pending.value = true; message.value = ''
  try {
    user.value = await api('/'+mode.value,{username:username.value,password:password.value})
    password.value = ''; dialog.value.close()
  } catch (e) { message.value = e.message }
  finally { pending.value = false }
}
async function logout() {
  try { await api('/logout',{}); expire(); appError.value = '' }
  catch (e) { appError.value = e.message }
}
</script>

<template>
  <header class="sitebar"><div class="sitebar-inner">
    <a class="brand" href="#/"><span class="ticket-logo" aria-hidden="true"><i></i></span>附近有券</a>
    <nav aria-label="站点导航">
      <a :href="admin?'#/':'#/admin'">{{admin?'消费者首页':'运营后台'}}</a>
      <button v-if="user.role==='GUEST'" @click="openLogin">登录</button>
      <template v-else><span class="account-name">{{user.username}}</span><button @click="logout">退出</button></template>
    </nav>
  </div></header>
  <div v-if="appError" class="site-note" role="alert">{{appError}} <button @click="restore">重试</button></div>
  <template v-if="ready">
    <Consumer v-if="!admin" :user="user" @login="openLogin"/>
    <Admin v-else-if="user.role==='ADMIN'"/>
    <main v-else class="admin-gate"><h1>运营后台</h1><p>使用管理员账号登录，管理门店、商品和发券活动。</p><button @click="openLogin">管理员登录</button></main>
  </template>
  <dialog ref="dialog" class="login-box" @cancel="password=''">
    <form @submit.prevent="submit">
      <button type="button" class="login-close" aria-label="关闭" @click="dialog.close()">×</button>
      <h2>{{mode==='login'?'登录':'注册账号'}}</h2>
      <label>账号<input ref="accountField" required v-model.trim="username" autocomplete="username" minlength="3" maxlength="40" pattern="[A-Za-z0-9_]{3,40}" placeholder="字母、数字或下划线"></label>
      <label>密码<input required v-model="password" type="password" minlength="8" :autocomplete="mode==='login'?'current-password':'new-password'" placeholder="至少 8 个字符"></label>
      <p role="alert" v-if="message">{{message}}</p>
      <button class="login-submit" :disabled="pending">{{pending?'处理中…':mode==='login'?'登录':'注册并登录'}}</button>
      <button class="login-switch" type="button" :disabled="pending" @click="mode=mode==='login'?'register':'login';message=''">{{mode==='login'?'创建消费者账号':'已有账号，去登录'}}</button>
    </form>
  </dialog>
</template>

<style>
:root{font-family:"DM Sans","Microsoft YaHei",system-ui,sans-serif;color:#202641;background:#f8f9fc;font-synthesis:none}
*{box-sizing:border-box}body{margin:0}button,input,select,textarea{font:inherit}button{cursor:pointer}button:disabled{cursor:default}
:focus-visible{outline:3px solid #4861be;outline-offset:3px}
.sitebar{background:white;border-bottom:1px solid #dee2ed}.sitebar-inner{max-width:1220px;padding:0 clamp(16px,4vw,54px);margin:auto;min-height:66px;display:flex;align-items:center;justify-content:space-between;gap:12px}
.brand{font-weight:850;font-size:21px;letter-spacing:.02em;color:#202950;text-decoration:none;display:flex;gap:10px;align-items:center;white-space:nowrap}
.ticket-logo{position:relative;width:31px;height:22px;border-radius:5px;background:#3444a4;transform:rotate(-9deg);display:inline-block}.ticket-logo:before,.ticket-logo:after{content:"";background:white;border-radius:50%;width:7px;height:7px;position:absolute;top:8px}.ticket-logo:before{left:-4px}.ticket-logo:after{right:-4px}.ticket-logo i{position:absolute;left:20px;top:4px;bottom:4px;border-left:2px dashed #c6d0ff}
.sitebar nav{display:flex;gap:16px;align-items:center;font-size:14px}.sitebar nav a{color:#49526a;text-decoration:none}.sitebar nav button,.admin-gate button,.site-note button{color:#303e85;background:#eff2fc;border:0;border-radius:8px;padding:8px 14px;font-weight:650}
.account-name{max-width:14ch;text-overflow:ellipsis;overflow:hidden;white-space:nowrap}
.admin-gate,.site-note{max-width:680px;margin:8vh auto;padding:30px;background:white;border-radius:16px}.admin-gate p{line-height:1.7}
.login-box{border:0;border-radius:18px;padding:30px;width:min(390px,calc(100% - 36px));color:#202641;box-shadow:0 20px 70px #19264930}.login-box::backdrop{background:#101b3b66}.login-box form{display:grid;gap:14px}.login-box h2{margin:4px 0 10px;font-size:26px}.login-box label{display:grid;gap:7px;font-size:14px;font-weight:650}.login-box input{min-height:45px;padding:9px 12px;background:white;color:#202641;border:1px solid #b8c1d2;border-radius:8px}.login-close{position:absolute;right:15px;top:13px;border:0;background:transparent;font-size:24px;color:#586277}.login-submit{background:#303d92;color:white;border:0;border-radius:9px;padding:12px;font-weight:650}.login-switch{border:0;background:transparent;color:#303d92}.login-box p{margin:0;color:#983d25}
@media(max-width:540px){.sitebar-inner{min-height:54px}.sitebar nav{gap:10px}.account-name{display:none}.brand{font-size:18px}}
</style>
