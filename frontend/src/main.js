import { createApp } from 'vue'
import App from './App.vue'
createApp(App).mount('#app')

// After a deploy the cached HTML can reference chunks that were replaced. Instead of a
// dead page, reload once to pick up the new index.html.
window.addEventListener('vite:preloadError', event => {
  event.preventDefault()
  window.location.reload()
})