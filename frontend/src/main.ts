import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import './styles/index.css'

// Trip Designer 前端入口文件。
// 初始化 Vue 3 应用，注册 Element Plus、Pinia 状态管理和 Vue Router。

const app = createApp(App)
app.use(createPinia())
app.use(router)
app.mount('#app')
