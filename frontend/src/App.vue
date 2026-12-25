<script setup lang="ts">
import { resourceNameKey } from './context'
import { useProjectStore } from './stores/project'
import { provide, computed, ref, watch, nextTick } from 'vue'
import { House, Folder, Workflow, Rocket, ClipboardCheck, Boxes, Settings, Moon, Sun, LogOut, ArrowLeft, ArrowRight, X, PanelLeft, Layers } from '@lucide/vue'
import { useRoute, useRouter } from 'vue-router'
import zh from 'element-plus/es/locale/lang/zh-cn'
import en from 'element-plus/es/locale/lang/en'
import { useAuthStore } from './stores/auth'
import { locale, dark, t } from './preferences'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const login = computed(() => route.name === 'login')
const modules = [
  ['/dashboard','主页', House], ['/projects','项目',Folder], ['/pipelines','CI',Workflow],
  ['/deployments','CD',Rocket], ['/reviews','审批',ClipboardCheck], ['/runtime','运行',Boxes],
  ['/settings/users','设置',Settings]
] as const
const pages = [['/projects','项目列表'],['/environments','环境管理'],['/microservices','微服务管理']]
const category = computed(() => route.path.endsWith('/services') ? '/microservices' :
  route.path.endsWith('/environments') ? '/environments' : route.path)
const active = computed(() => pages.some(([p]) => p === category.value) ? '/projects' : category.value)
const showTree = computed(() => active.value !== '/dashboard')
const collapsed = ref(matchMedia('(max-width: 850px)').matches)
const tabs = ref<{path:string; url:string; label:string; resource?:string}[]>([{path:'/dashboard', url:'/dashboard', label:'工作台'}])
provide(resourceNameKey, resource=>{
  const tab=tabs.value.find(item=>item.path===route.path)
  if (tab) tab.resource=resource
})
const current = ref<HTMLElement>()
const caption = computed(() => pages.find(([p]) => p === category.value)?.[1] ||
  ({'/dashboard':'工作台','/runtime':'运行管理','/pipelines':'持续集成','/deployments':'持续部署',
    '/reviews':'发布审批','/settings/users':'用户与权限'} as Record<string,string>)[route.path])
watch(() => route.fullPath, async () => {
  if (login.value) { tabs.value.splice(1); return }
  if (!caption.value) return
  const entry = {path:route.path, url:route.fullPath, label:caption.value}
  const existing = tabs.value.find(x => x.path === route.path)
  if (existing) Object.assign(existing, entry)
  else tabs.value.push(entry)
  await nextTick()
  current.value?.querySelector('.active')?.scrollIntoView({block:'nearest',inline:'nearest'})
}, { immediate:true })
watch(() => route.path, () => { if(matchMedia('(max-width: 850px)').matches) collapsed.value = true })
function matchMediaSmall() { if (matchMedia("(max-width: 850px)").matches) collapsed.value = true }
function close(index:number) {
  const [removed] = tabs.value.splice(index,1)
  if (removed.path === route.path) router.replace(tabs.value[index-1].url)
}
async function signOut() {
  const projects = useProjectStore()
  try { await auth.signOut() } finally { projects.$reset(); await router.replace('/login') }
}
</script>

<template>
  <el-config-provider :locale="locale === 'zh-CN' ? zh : en">
    <div class="desk" :class="{login}">
      <header class="top">
        <Layers class="logo" /><b>DevOps</b>
        <template v-if="!login">
          <button v-if="showTree" :aria-expanded="!collapsed" :title="t('资源栏')" :aria-label="t('资源栏')" @click="collapsed=!collapsed"><PanelLeft/></button>
          <button :title="t('返回')" :aria-label="t('返回')" @click="router.back()"><ArrowLeft/></button>
          <button :title="t('前进')" :aria-label="t('前进')" @click="router.forward()"><ArrowRight/></button>
          <div ref="current" class="tabs">
            <div v-for="(item,i) in tabs" :key="item.path" :class="{active:item.path===route.path}">
              <router-link :to="item.url" :title="item.url">{{ t(item.label) }}<small v-if="item.resource"> · {{item.resource}}</small></router-link>
              <button v-if="i" :aria-label="t('关闭')+' '+t(item.label)" :title="t('关闭')" @click="close(i)"><X/></button>
            </div>
          </div>
          <span id="mode"></span>
        </template>
        <button class="language" @click="locale=locale==='zh-CN'?'en-US':'zh-CN'">{{locale==='zh-CN'?'English':'中文'}}</button>
        <button :title="t('切换主题')" :aria-label="t('切换主题')" @click="dark=!dark"><Sun v-if="dark"/><Moon v-else/></button>
        <template v-if="!login">
          <span class="account">{{auth.user?.displayName || auth.user?.username}}</span>
          <button :title="t('退出登录')" :aria-label="t('退出登录')" @click="signOut"><LogOut/></button>
        </template>
      </header>
      <router-view v-if="login"/>
      <template v-else>
        <div class="workspace">
          <nav class="rail">
            <template v-for="[path,name,icon] in modules" :key="path">
              <router-link v-if="path!=='/settings/users'||auth.user?.role==='ADMIN'" :to="path" :class="{active:active===path}">
                <component :is="icon"/>{{['CI','CD'].includes(name)?name:t(name)}}
              </router-link>
            </template>
          </nav>
          <aside v-show="showTree && !collapsed" class="tree" @click="($event.target as Element).closest('button,a') && matchMediaSmall()">
            <strong>{{t(caption || '工作台')}}</strong>
            <template v-if="active==='/projects'">
              <router-link v-for="[path,name] in pages" :key="path" :to="path" :class="{active:path===category}">{{t(name)}}</router-link>
              <hr>
            </template>
            <div id="resources"></div>
          </aside>
          <main class="pane"><router-view :key="route.path"/></main>
        </div>
        <footer class="status"><Layers/> DevOps / {{t(caption || '工作台')}} <span id="selection"></span></footer>
      </template>
    </div>
  </el-config-provider>
</template>
