<script setup lang="ts">
import { ref, watch, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { runInfo, runAction, type RunDetails, type PipelineRun, type ConsoleData } from '../api/releaseExecution'
import { useAuthStore } from '../stores/auth'

const props = defineProps<{ selected: PipelineRun; environment: string }>()
const emit = defineEmits<{ close: []; refresh: [] }>()
const admin = useAuthStore().user?.role === 'ADMIN'
const detail = ref<RunDetails>()
const output = ref<ConsoleData>()
const live = ref(false)
const acting = ref(false)
const visible = ref(true)
const error = ref(false)
const states: Record<string,string> = { PENDING:'等待执行', RUNNING:'运行中', SUCCESS:'成功', FAILED:'失败', CANCELED:'已取消' }
let timer: number | undefined
let serial = 0
const active = (r: PipelineRun) => ['PENDING','RUNNING'].includes(r.status)
async function load() {
  const request = ++serial
  window.clearTimeout(timer)
  try {
    const data = await runInfo<RunDetails>(props.selected,'details')
    if (request !== serial) return
    detail.value = data
    const run = data.run
    if (admin && run.jenkinsJobName && run.jenkinsBuildNumber) {
      const logs = await runInfo<ConsoleData>(run,'console')
      if (request !== serial) return
      output.value = logs
    }
    error.value = false
    if (active(run) && live.value) timer = window.setTimeout(load,5000)
    if (!active(run)) live.value = false
  } catch {
    if (request === serial) { error.value = true; live.value = false }
  }
}
watch(live, enabled => { if (enabled) load(); else window.clearTimeout(timer) })
onBeforeUnmount(() => { serial++; window.clearTimeout(timer) })
load()

async function act(action: 'retry'|'cancel'|'sync') {
  if (!detail.value || acting.value) return
  const run = detail.value.run
  acting.value = true
  try {
    if (action !== 'sync') {
      const message = action === 'retry' ? '沿用原分支、提交号和参数快照创建新构建。未记录提交号时使用当前分支最新代码。' : '确认向 Jenkins 请求取消该构建？'
      if (!await ElMessageBox.confirm(message, '确认操作', {confirmButtonText:'确认',cancelButtonText:'返回'}).catch(() => false)) return
    }
    const result = await runAction(run,action)
    ElMessage.success(typeof result === 'string' ? result : '重试已提交')
    emit('refresh')
    if (action === 'retry') emit('close')
    else await load()
  } finally { acting.value = false }
}
function download() {
  if (!output.value) return
  const link = document.createElement('a')
  link.href = URL.createObjectURL(new Blob([output.value.text], {type:'text/plain;charset=utf-8'}))
  link.download = 'build-' + props.selected.id + '.log'
  link.click()
  URL.revokeObjectURL(link.href)
}
</script>
<template>
  <el-drawer v-model="visible" title="构建详情" size="min(820px, 96vw)" @closed="emit('close')">
    <el-alert v-if="error" title="加载未完成，自动刷新已暂停" type="warning" />
    <div v-if="detail" class="details">
      <div class="tools">
        <el-tag :type="detail.run.status === 'FAILED' ? 'danger' : 'primary'">{{states[detail.run.status]}}</el-tag>
        <strong>{{detail.run.jenkinsJobName || '平台任务'}} {{detail.run.jenkinsBuildNumber ? '#' + detail.run.jenkinsBuildNumber : ''}}</strong>
        <span class="spacer" />
        <template v-if="admin && active(detail.run) && detail.run.jenkinsJobName">
          <el-button :disabled="acting" @click="act('sync')">核对状态</el-button>
          <el-button type="danger" plain :disabled="acting" @click="act('cancel')">取消构建</el-button>
        </template>
        <el-button v-if="admin && ['FAILED','CANCELED'].includes(detail.run.status)" :disabled="acting" type="primary" @click="act('retry')">重新构建</el-button>
      </div>
      <el-alert v-if="detail.overdue || detail.run.failureSummary" :title="detail.run.failureSummary || '已超过 90 分钟，请核对 Jenkins 实际状态'" type="warning" />
      <dl>
        <dt>构建 ID</dt><dd>{{detail.run.id}}</dd><dt>运行环境</dt><dd>{{environment}}</dd>
        <dt>Git 分支</dt><dd>{{detail.run.gitRef}}</dd><dt>触发方式</dt><dd>{{detail.run.triggerType}}</dd>
        <dt>Commit</dt><dd>{{detail.run.commitSha || '未指定'}}</dd><dt>耗时</dt><dd>{{detail.seconds}} 秒</dd>
        <dt>来源构建</dt><dd>{{detail.parent || '—'}}</dd><dt>核对结果</dt><dd>{{detail.note || '未核对'}}</dd>
      </dl>
      <el-alert v-if="detail.cancellation && active(detail.run)" title="已请求取消，等待 Jenkins 确认" type="info" />
      <details><summary>构建参数快照</summary><code>{{detail.run.parameterSnapshot}}</code></details>
      <div v-if="output" class="stages">{{output.stages}}</div>
      <div class="tools"><strong>控制台日志</strong><span class="spacer"/>
        <el-switch v-if="active(detail.run)" v-model="live" active-text="每 5 秒刷新" />
        <el-button text @click="load">刷新</el-button>
        <el-button :disabled="!output" @click="download">下载日志</el-button>
      </div>
      <pre>{{ output?.text || (admin ? '暂无可用日志，等待 Jenkins 分配构建编号。' : '仅管理员可查看构建日志。') }}</pre>
    </div>
  </el-drawer>
</template>
<style scoped>
.details { display:grid; gap:18px; font-size:14px; color:#263751 }
.tools { display:flex; align-items:center; gap:10px; flex-wrap:wrap }
.spacer { flex:1 }
dl { margin:0; display:grid; grid-template-columns:78px 1.2fr 78px 1fr; gap:14px; background:#f5f8fc; padding:18px; border-radius:8px }
dt { color:#667892 } dd { margin:0; overflow-wrap:anywhere }
summary { cursor:pointer } code { overflow-wrap:anywhere }
.stages { color:#156451; font:13px/1.6 monospace; border-left:3px solid #35ad86; padding-left:12px }
pre { margin:0; padding:18px; background:#101c2e; color:#d5e7f7; font:13px/1.65 monospace; white-space:pre-wrap; overflow-wrap:anywhere; border-radius:8px; max-height:48vh; overflow:auto }
@media(max-width:660px){dl { grid-template-columns:80px 1fr }}
</style>
