import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import App from './App.vue'
import router from './router'
import { registerAuthClearedHandler } from './api/http'
import { useAuthStore } from './stores/auth'
import { useRealtimeStore } from './stores/realtime'
import './style.css'

const app = createApp(App)
const pinia = createPinia()
app.use(pinia)
app.use(router)
app.use(ElementPlus)

registerAuthClearedHandler(() => {
  const auth = useAuthStore(pinia)
  const realtime = useRealtimeStore(pinia)
  realtime.disconnect()
  auth.clearLocalSession()
  if (router.currentRoute.value.meta.requiresAuth) {
    router.push({ name: 'login', query: { redirect: router.currentRoute.value.fullPath } })
  }
})

app.mount('#app')
