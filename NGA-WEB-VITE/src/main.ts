import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import App from './App.vue'
import router from './router'
import './styles/theme.css'
import { ensureForumReputationCacheReady } from './utils/forumPrivilege'

const app = createApp(App)
app.use(createPinia())
app.use(router)
// 组件库统一中文：分页「条/页」、日期面板、空状态、确认框按钮等文案都取 zh-cn
app.use(ElementPlus, { locale: zhCn })
app.mount('#app')
// 预热版面声望门槛本地覆盖层（压缩存储）；失败不影响启动
void ensureForumReputationCacheReady()
