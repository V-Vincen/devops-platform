<script setup lang="ts">
import { t, locale } from '../preferences'

import { useContext } from '../context'
import { useResourceName } from '../context'
import TreeNode from '../TreeNode.vue'
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { fetchProjects, type Project } from '../api/project'
import { fetchEnvironments, type Environment } from '../api/environment'
import { envPath, read } from '../api/review'

interface Pod { name:string; phase:string; ready:boolean; restarts:number; containers:string[] }
interface Snapshot {
  mode:'disabled'|'mock'|'kubernetes'
  workloads:{name:string; image:string; ready:number; desired:number}[]
  pods:Pod[]
  events:{time:string; type:string; reason:string; target:string; message:string}[]
}
const projects = ref<Project[]>([])
const environments = ref<Environment[]>([])
const project = ref(''), env = ref(''), tab = ref('workloads')
const data = ref<Snapshot>(), loading = ref(false), auto = ref(true)
const timestamp = ref<Date | null>()
const updated = computed(()=>timestamp.value===null ? t('读取失败') : timestamp.value?.toLocaleTimeString(locale.value))
const pod = ref(''), container = ref(''), previous = ref(false), lines = ref(500)
const log = ref(''), query = ref(''), output = ref<HTMLElement>(), follow = ref(true)
const selected = computed(() => data.value?.pods.find(p => p.name === pod.value))
const scope = computed(() => environments.value.find(e => e.id === env.value))
const filtered = computed(() => log.value.split('\n').filter(l => l.toLowerCase().includes(query.value.toLowerCase())))
const cards = computed(() => [
  [t('工作负载'), data.value?.workloads.length, 'workloads'],
  [t('就绪实例'), data.value?.pods.filter(p => p.ready).length, 'pods'],
  [t('未就绪实例'), data.value?.pods.filter(p => !p.ready).length, 'pods'],
  [t('警告事件'), data.value?.events.filter(e => e.type === 'Warning').length, 'events']
] as const)
const detail = ref(false)
const logTarget = ref<HTMLElement>()
const eventTarget = ref<HTMLElement>()
const side = ref('overview')
const compact = window.matchMedia('(max-width: 1100px)')
const narrow = ref(compact.matches)
function resize() { narrow.value = compact.matches }
compact.addEventListener('change',resize)
onUnmounted(() => compact.removeEventListener('change',resize))
const viewingLogs = computed(() => detail.value ? side.value === 'logs' : tab.value === 'logs')
function showPod(row:Pod, logs=false) {
  choose(row)
  tab.value='pods'
  side.value=logs ? 'logs' : 'overview'
  detail.value=!(logs && narrow.value)
  if (!detail.value) tab.value='logs'
}
const workload = ref('')
const deployment = computed(() => data.value?.workloads.find(w=>w.name===workload.value))
function inspect(name:string) {
  choose()
  side.value='overview'
  workload.value=name
  tab.value='workloads'
  detail.value=true
}
let version = 0, timer = 0
watch(project, async (id, _, cleanup) => {
  let stale = false
  cleanup(() => { stale = true })
  environments.value = []
  env.value = ''
  if (!id) return
  const list = await fetchEnvironments(id,{size:100,status:'ACTIVE'})
  if (stale) return
  environments.value = list.records
  env.value = restore('env',list.records)
})
watch(env, () => {
  detail.value=false
  workload.value=''
  version++
  data.value = undefined
  pod.value = container.value = query.value = log.value = ''
  timestamp.value=undefined
  tab.value = 'workloads'
  loading.value = false
  if (env.value) refresh()
})
async function refresh() {
  if (!env.value) return
  const request = ++version
  const url = envPath(project.value,env.value) + '/runtime'
  loading.value = true
  try {
    if (viewingLogs.value && pod.value && container.value) {
      const params = new URLSearchParams({pod:pod.value,container:container.value,
        previous:String(previous.value),lines:String(lines.value)})
      const text = await read<string>(url+'/logs?'+params)
      if (request === version) log.value = text
    } else {
      const snapshot = await read<Snapshot>(url)
      if (request !== version) return
      data.value = snapshot
      if (workload.value && !deployment.value) { workload.value='';detail.value=false }
      if (!selected.value || !selected.value.containers.includes(container.value)) {
        if (pod.value) { choose(); detail.value=false }
      }
    }
    if (request === version) timestamp.value = new Date()
  } catch {
    if (request === version) {
      timestamp.value = null
      log.value = ''
      if (!viewingLogs.value) data.value = undefined
    }
  } finally {
    if (request === version) loading.value = false
  }
}
function choose(row?:Pod) {
  workload.value = ''
  pod.value = row?.name ?? ''
  container.value = row?.containers[0] ?? ''
  previous.value = false
}
watch(tab, page => {
  if (page==='logs' || page==='events') detail.value=false
})
watch([viewingLogs,pod,container,previous,lines,tab], ([reading], [wasReading]) => {
  log.value = ''
  if (reading || wasReading) refresh()
})
watch([filtered,follow], () => {
  if (follow.value && output.value) output.value.scrollTop = output.value.scrollHeight
}, {flush:'post'})
function download() {
  const a = document.createElement('a')
  a.href = URL.createObjectURL(new Blob([log.value], {type:'text/plain'}))
  a.download = pod.value+'-'+container.value+'.log'
  a.click()
  setTimeout(() => URL.revokeObjectURL(a.href),1000)
}
const restore = useContext({project,env})
onMounted(async () => {
  timer = window.setInterval(() => {
    if (auto.value && !document.hidden && !loading.value && data.value?.mode !== 'disabled') refresh()
  },30000)
  projects.value = (await fetchProjects({size:100,status:'ACTIVE'})).records
  project.value = restore('project', projects.value)
})
onUnmounted(() => { version++; clearInterval(timer) })
useResourceName(()=>scope.value?.name)
</script>
<template>
  <Teleport to="#resources">
      <template v-for="p in projects" :key="p.id">
        <TreeNode kind="project" :label="p.name" :active="p.id===project" @click="project=p.id" />
        <div v-if="p.id===project" class="branch">
          <template v-for="e in environments" :key="e.id">
            <TreeNode kind="environment" :label="e.name" :active="env===e.id" @click="env=e.id"/>
            <div v-if="env===e.id && data && data.mode!=='disabled'" class="branch">
              <small>Deployments · {{data.workloads.length}}</small>
              <TreeNode v-for="w in data.workloads" :key="w.name" kind="workload" :label="w.name" :active="workload===w.name" @click="inspect(w.name)"/>
              <small>Pods · {{data.pods.length}}</small>
              <TreeNode v-for="item in data.pods" :key="item.name" kind="pod" :label="item.name" :active="pod===item.name" @click="showPod(item)"/>
            </div>
          </template>
        </div>
      </template>
      <small v-if="!projects.length">{{ t('暂无可用项目') }}</small>
  </Teleport>
  <Teleport defer to="#selection">{{projects.find(p=>p.id===project)?.name}} / {{scope?.name}} · {{updated}}</Teleport>
  <section class="page-section">
    <div class="page-heading">
      <div><p class="eyebrow">KUBERNETES · READ ONLY</p><h1>{{ t('运行管理') }}</h1></div>
      <div class="bar">
        <small>{{updated}}</small><el-switch v-model="auto" :active-text="t('每 30 秒刷新')"/>
        <el-button :disabled="!env" :loading="loading" @click="refresh">{{ t('刷新') }}</el-button>
      </div>
    </div>
    <div class="bar">
      <el-select v-model="project" filterable :placeholder="t('选择项目')">
        <el-option v-for="p in projects" :key="p.id" :value="p.id" :label="p.name"/>
      </el-select>
      <el-select v-model="env" :placeholder="t('选择环境')">
        <el-option v-for="e in environments" :key="e.id" :value="e.id" :label="e.name"/>
      </el-select>
      <el-tag v-if="data?.mode==='mock'" type="warning">{{ t('模拟数据 · 未连接集群') }}</el-tag>
      <small v-else-if="scope">{{scope.clusterName}} / {{scope.namespace}}</small>
    </div>
    <el-empty v-if="!env" :description="t('暂无可用环境')"/>
    <el-empty v-else-if="data?.mode==='disabled'" :description="t('运行监控未开启，请联系管理员配置')"/>
    <el-empty v-else-if="!data" :description="loading?t('正在读取…'):t('读取失败，请检查权限和环境绑定')"/>
    <template v-else>
      <div class="stat-grid">
        <button v-for="[label,count,page] in cards" :key="label" @click="tab=page">
          {{label}}<strong>{{count}}</strong>
        </button>
      </div>
      <el-splitter class="runtime-split">
        <el-splitter-panel min="34%">
        <el-card shadow="never">
        <el-tabs v-model="tab">
          <el-tab-pane :label="t('工作负载')" name="workloads">
            <el-table row-key="name" :current-row-key="workload" highlight-current-row @row-click="(row:Snapshot['workloads'][number])=>inspect(row.name)" :data="data.workloads">
              <el-table-column label="Deployment" prop="name" min-width="135" show-overflow-tooltip/>
              <el-table-column :label="t('镜像')" class-name="technical" prop="image" min-width="148" show-overflow-tooltip/>
              <el-table-column :label="t('就绪 / 期望')" min-width="125"><template #default="{row}">
                <el-tag :type="row.ready>=row.desired?'success':'warning'">{{row.ready}} / {{row.desired}}</el-tag>
              </template></el-table-column>
              <el-table-column :label="t('状态')" min-width="108"><template #default="{row}">
                <el-tag :type="row.ready>=row.desired?'success':'warning'">{{row.ready>=row.desired?t('正常'):t('未就绪')}}</el-tag>
              </template></el-table-column>
            </el-table>
          </el-tab-pane>
          <el-tab-pane :label="t('容器实例')" name="pods">
            <el-table row-key="name" :current-row-key="pod" highlight-current-row @row-click="(row:Pod)=>showPod(row)" :data="data.pods">
              <el-table-column label="Pod" prop="name" min-width="180"/>
              <el-table-column :label="t('状态')" min-width="155"><template #default="{row}">
                <el-tag :type="row.ready?'success':'warning'">{{row.phase}}</el-tag>
              </template></el-table-column>
              <el-table-column :label="t('重启次数')" prop="restarts"/>
              <el-table-column :label="t('排查')"><template #default="{row}">
                <el-button type="primary" link @click.stop="showPod(row,true)">{{ t('查看日志') }}</el-button>
              </template></el-table-column>
            </el-table>
          </el-tab-pane>
          <el-tab-pane :label="t('容器日志')" name="logs">
            <Teleport :to="logTarget || 'body'" :disabled="!logTarget">
              <div>
            <div class="bar">
              <el-select v-model="pod" filterable placeholder="Pod" @change="choose(selected)">
                <el-option v-for="p in data.pods" :key="p.name" :value="p.name"/>
              </el-select>
              <el-select v-model="container" :placeholder="t('容器')">
                <el-option v-for="c in selected?.containers" :key="c" :value="c"/>
              </el-select>
              <el-select v-model="lines" style="width:120px">
                <el-option v-for="n in [100,500,1000,2000]" :key="n" :value="n" :label="n+t(' 行')"/>
              </el-select>
              <el-checkbox v-model="previous">{{ t('上次退出') }}</el-checkbox>
              <el-checkbox v-model="follow">{{ t('自动滚动') }}</el-checkbox>
              <el-input v-model="query" clearable :placeholder="t('过滤关键字')"/>
              <el-button :disabled="!log" @click="download">{{ t('下载本次日志') }}</el-button>
            </div>
            <div ref="output" class="console">
              <div v-if="!log || !filtered.length">{{ t('暂无匹配日志') }}</div>
              <div v-for="(line,i) in filtered" :key="i" :class="{error:line.includes('ERROR'),warn:line.includes('WARN')}">{{line}}</div>
            </div>
            </div>
            </Teleport>
          </el-tab-pane>
          <el-tab-pane :label="t('集群事件')" name="events">
            <Teleport :to="eventTarget || 'body'" :disabled="!eventTarget">
              <div>
            <el-table :data="data.events">
              <el-table-column :label="t('时间')" prop="time" width="200"/>
              <el-table-column :label="t('类型')" prop="type"/>
              <el-table-column :label="t('对象')" prop="target"/>
              <el-table-column :label="t('原因')" prop="reason"/>
              <el-table-column :label="t('消息')" prop="message" min-width="200"/>
            </el-table>
            </div>
            </Teleport>
          </el-tab-pane>
        </el-tabs>
      </el-card>
        </el-splitter-panel>
        <el-splitter-panel v-if="detail && !narrow" size="42%" min="30%" max="65%">
          <div class="inspector">
            <div class="bar">
              <b>{{deployment?.name || selected?.name}}</b>
              <el-button text :aria-label="t('关闭')" :title="t('关闭')" @click="detail=false">×</el-button>
            </div>
            <el-tabs v-model="side">
              <el-tab-pane name="overview" :label="t('概览')">
      <template v-if="deployment">
        <h3>{{deployment.name}}</h3><code>{{deployment.image}}</code>
        <p>{{ t('就绪 / 期望 ·') }} {{deployment.ready}} / {{deployment.desired}}</p>
      </template>
      <template v-else-if="selected">
        <h3>{{selected.name}}</h3><p>{{selected.phase}} · {{selected.restarts}} {{ t('次重启') }}</p>
        <code>{{selected.containers.join(', ')}}</code>
      </template>
                <p>{{scope?.clusterName}} / {{scope?.namespace}}</p>
              </el-tab-pane>
              <el-tab-pane name="logs" :disabled="!selected" :label="t('容器日志')"><div ref="logTarget"></div></el-tab-pane>
              <el-tab-pane name="events" :label="t('集群事件')"><div ref="eventTarget"></div></el-tab-pane>
            </el-tabs>
          </div>
        </el-splitter-panel>
      </el-splitter>
    </template>
    <Teleport to="#mode"><span>Kubernetes · {{data?.mode || '—'}} {{ t('· 只读') }}</span></Teleport>
    <el-drawer v-if="narrow" v-model="detail" resizable append-to-body size="420px" :title="t('资源详情')">
      <template v-if="deployment">
        <h3>{{deployment.name}}</h3><code>{{deployment.image}}</code>
        <p>{{ t('就绪 / 期望 ·') }} {{deployment.ready}} / {{deployment.desired}}</p>
      </template>
      <template v-else-if="selected">
        <h3>{{selected.name}}</h3><p>{{selected.phase}} · {{selected.restarts}} {{ t('次重启') }}</p>
        <code>{{selected.containers.join(', ')}}</code>
        <p><el-button @click="detail=false;tab='logs'">{{ t('查看日志') }}</el-button></p>
      </template>
      <p>{{scope?.clusterName}} / {{scope?.namespace}}</p>
      <el-button @click="detail=false;tab='events'">{{ t('集群事件') }}</el-button>
    </el-drawer>
  </section>
</template>
<style scoped>
.runtime-split {height:max(470px,calc(100dvh - 315px))}
.inspector {padding:12px;border:1px solid var(--line);border-radius:10px;overflow-wrap:anywhere}
.inspector > .bar {justify-content:space-between;margin-bottom:10px}
.inspector .bar :is(.el-select,.el-input) {flex:1 1 125px}

.bar { display:flex; align-items:center; gap:12px; flex-wrap:wrap }
.bar :is(.el-select,.el-input) { width:185px }
small {color:var(--muted)}
.stat-grid {margin:14px 0}
.stat-grid button { text-align:left; border:1px solid var(--line); background:var(--surface); border-radius:9px; padding:12px; cursor:pointer; color:var(--muted) }
.stat-grid button:hover {border-color:var(--accent)}
.stat-grid strong {display:block; font-size:23px; color:var(--ink); margin-top:8px}
.console {background:var(--console); color:var(--output); height:320px; padding:18px; margin-top:16px; overflow:auto; white-space:pre-wrap; overflow-wrap:anywhere; font:14px/1.7 monospace; border-radius:8px}
.warn {color:var(--warnlog)}
.error {color:var(--errorlog)}
</style>
