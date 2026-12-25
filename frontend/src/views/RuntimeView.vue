<script setup lang="ts">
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
const data = ref<Snapshot>(), loading = ref(false), auto = ref(true), updated = ref('')
const pod = ref(''), container = ref(''), previous = ref(false), lines = ref(500)
const log = ref(''), query = ref(''), output = ref<HTMLElement>(), follow = ref(true)
const selected = computed(() => data.value?.pods.find(p => p.name === pod.value))
const scope = computed(() => environments.value.find(e => e.id === env.value))
const filtered = computed(() => log.value.split('\n').filter(l => l.toLowerCase().includes(query.value.toLowerCase())))
const cards = computed(() => [
  ['工作负载', data.value?.workloads.length, 'workloads'],
  ['就绪实例', data.value?.pods.filter(p => p.ready).length, 'pods'],
  ['未就绪实例', data.value?.pods.filter(p => !p.ready).length, 'pods'],
  ['警告事件', data.value?.events.filter(e => e.type === 'Warning').length, 'events']
] as const)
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
  env.value = list.records[0]?.id ?? ''
})
watch(env, () => {
  version++
  data.value = undefined
  pod.value = container.value = query.value = log.value = updated.value = ''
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
    if (tab.value === 'logs' && pod.value && container.value) {
      const params = new URLSearchParams({pod:pod.value,container:container.value,
        previous:String(previous.value),lines:String(lines.value)})
      const text = await read<string>(url+'/logs?'+params)
      if (request === version) log.value = text
    } else {
      const snapshot = await read<Snapshot>(url)
      if (request !== version) return
      data.value = snapshot
      if (!selected.value || !selected.value.containers.includes(container.value)) {
        choose(snapshot.pods[0])
      }
    }
    if (request === version) updated.value = new Date().toLocaleTimeString()
  } catch {
    if (request === version) {
      updated.value = '读取失败'
      log.value = ''
      if (tab.value !== 'logs') data.value = undefined
    }
  } finally {
    if (request === version) loading.value = false
  }
}
function choose(row?:Pod) {
  pod.value = row?.name ?? ''
  container.value = row?.containers[0] ?? ''
  previous.value = false
}
watch([tab,pod,container,previous,lines], ([page], [old]) => {
  log.value = ''
  if (page === 'logs' || old === 'logs') refresh()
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
onMounted(async () => {
  timer = window.setInterval(() => {
    if (auto.value && !document.hidden && !loading.value && data.value?.mode !== 'disabled') refresh()
  },30000)
  projects.value = (await fetchProjects({size:100,status:'ACTIVE'})).records
  project.value = projects.value[0]?.id ?? ''
})
onUnmounted(() => { version++; clearInterval(timer) })
</script>
<template>
  <section class="page-section">
    <div class="page-heading">
      <div><p class="eyebrow">KUBERNETES · READ ONLY</p><h1>运行管理</h1></div>
      <div class="bar">
        <small>{{updated}}</small><el-switch v-model="auto" active-text="每 30 秒刷新"/>
        <el-button :disabled="!env" :loading="loading" @click="refresh">刷新</el-button>
      </div>
    </div>
    <div class="bar">
      <el-select v-model="project" filterable placeholder="选择项目">
        <el-option v-for="p in projects" :key="p.id" :value="p.id" :label="p.name"/>
      </el-select>
      <el-select v-model="env" placeholder="选择环境">
        <el-option v-for="e in environments" :key="e.id" :value="e.id" :label="e.name"/>
      </el-select>
      <el-tag v-if="data?.mode==='mock'" type="warning">模拟数据 · 未连接集群</el-tag>
      <small v-else-if="scope">{{scope.clusterName}} / {{scope.namespace}}</small>
    </div>
    <el-empty v-if="!env" description="暂无可用环境"/>
    <el-empty v-else-if="data?.mode==='disabled'" description="运行监控未开启，请联系管理员配置"/>
    <el-empty v-else-if="!data" :description="loading?'正在读取…':'读取失败，请检查权限和环境绑定'"/>
    <template v-else>
      <div class="stat-grid">
        <button v-for="[label,count,page] in cards" :key="label" @click="tab=page">
          {{label}}<strong>{{count}}</strong>
        </button>
      </div>
      <el-card shadow="never">
        <el-tabs v-model="tab">
          <el-tab-pane label="工作负载" name="workloads">
            <el-table :data="data.workloads">
              <el-table-column label="Deployment" prop="name"/>
              <el-table-column label="镜像" prop="image" min-width="200"/>
              <el-table-column label="就绪 / 期望"><template #default="{row}">
                <el-tag :type="row.ready>=row.desired?'success':'warning'">{{row.ready}} / {{row.desired}}</el-tag>
              </template></el-table-column>
            </el-table>
          </el-tab-pane>
          <el-tab-pane label="容器实例" name="pods">
            <el-table :data="data.pods">
              <el-table-column label="Pod" prop="name" min-width="180"/>
              <el-table-column label="状态" min-width="155"><template #default="{row}">
                <el-tag :type="row.ready?'success':'warning'">{{row.phase}}</el-tag>
              </template></el-table-column>
              <el-table-column label="重启次数" prop="restarts"/>
              <el-table-column label="排查"><template #default="{row}">
                <el-button type="primary" link @click="choose(row);tab='logs'">查看日志</el-button>
              </template></el-table-column>
            </el-table>
          </el-tab-pane>
          <el-tab-pane label="容器日志" name="logs">
            <div class="bar">
              <el-select v-model="pod" filterable placeholder="Pod" @change="choose(selected)">
                <el-option v-for="p in data.pods" :key="p.name" :value="p.name"/>
              </el-select>
              <el-select v-model="container" placeholder="容器">
                <el-option v-for="c in selected?.containers" :key="c" :value="c"/>
              </el-select>
              <el-select v-model="lines" style="width:120px">
                <el-option v-for="n in [100,500,1000,2000]" :key="n" :value="n" :label="n+' 行'"/>
              </el-select>
              <el-checkbox v-model="previous">上次退出</el-checkbox>
              <el-checkbox v-model="follow">自动滚动</el-checkbox>
              <el-input v-model="query" clearable placeholder="过滤关键字"/>
              <el-button :disabled="!log" @click="download">下载本次日志</el-button>
            </div>
            <div ref="output" class="console">
              <div v-if="!log || !filtered.length">暂无匹配日志</div>
              <div v-for="(line,i) in filtered" :key="i" :class="{error:line.includes('ERROR'),warn:line.includes('WARN')}">{{line}}</div>
            </div>
          </el-tab-pane>
          <el-tab-pane label="集群事件" name="events">
            <el-table :data="data.events">
              <el-table-column label="时间" prop="time" width="200"/>
              <el-table-column label="类型" prop="type"/>
              <el-table-column label="对象" prop="target"/>
              <el-table-column label="原因" prop="reason"/>
              <el-table-column label="消息" prop="message" min-width="200"/>
            </el-table>
          </el-tab-pane>
        </el-tabs>
      </el-card>
    </template>
  </section>
</template>
<style scoped>
.bar { display:flex; align-items:center; gap:12px; flex-wrap:wrap }
.bar :is(.el-select,.el-input) { width:185px }
small {color:#667892}
.stat-grid {margin:20px 0}
button:not(.el-button) { text-align:left; border:1px solid #dee5ef; background:white; border-radius:12px; padding:18px; cursor:pointer; color:#52637a }
button:hover {border-color:#5687cf}
strong {display:block; font-size:30px; color:#162e52; margin-top:8px}
.console {background:#101c30; color:#d2e5fb; height:320px; padding:18px; margin-top:16px; overflow:auto; white-space:pre-wrap; overflow-wrap:anywhere; font:14px/1.7 monospace; border-radius:8px}
.warn {color:#ffca69}
.error {color:#ff9090}
</style>
