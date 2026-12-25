<script setup lang="ts">
import { t, locale } from '../preferences'

import { useContext } from '../context'
import { useResourceName } from '../context'
import TreeNode from '../TreeNode.vue'
import { computed, onMounted, ref, watch } from 'vue'
import BuildDrawer from './BuildDrawer.vue'
import { envPath, read } from '../api/review'
import { events } from '../api/releaseExecution'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '../stores/auth'
import { fetchProjects, type Project } from '../api/project'
import { fetchMicroservices, fetchReleaseConfiguration, type Microservice, type ReleaseConfiguration } from '../api/microservice'
import { fetchDeploymentRecords, fetchImageArtifacts, fetchPipelineRuns, promote, triggerBuild,
  type PipelineRun, type ImageArtifact, type DeploymentRecord } from '../api/releaseExecution'

const route = useRoute()
const cd = computed(() => route.name === 'deployments')
const auth = useAuthStore()
const projects = ref<Project[]>([])
const services = ref<Microservice[]>([])
const project = ref('')
const service = ref('')
const environment = ref('')
const branch = ref('')
const config = ref<ReleaseConfiguration>()
const runs = ref<PipelineRun[]>([])
const artifacts = ref<ImageArtifact[]>([])
const canRequest = ref(false)
watch([project,environment], async ([p,e]) => {
  canRequest.value=false
  if (!p || !e) return
  const result = await read<{request:boolean}>(envPath(p,e)+'/rights')
  if (p===project.value && e===environment.value) canRequest.value=result.request
})
const history = ref<DeploymentRecord[]>([])
const busy = ref(false)
const loading = ref(false)
const policy = computed(() => config.value?.environmentPolicies.find(p => p.environmentId === environment.value))
const ready = computed(() => policy.value?.helmChartPath && policy.value.helmReleaseName)
const published = computed(() => artifacts.value.filter(a => a.status === 'PUBLISHED'))
const targetHistory = computed(() => history.value.filter(d => d.environmentId === environment.value))
const label = (id: string) => config.value?.environmentPolicies.find(p => p.environmentId === id)?.environmentName ?? id
const image = (id: string) => artifacts.value.find(a => a.id === id)
const states = computed<Record<string,string>>(() => ({ PENDING: t('等待执行'), RUNNING: t('执行中'), SUCCESS: t('成功'), FAILED: t('失败'), CANCELED: t('已取消') }))
const formatTime = (value: string) => value ? new Date(value).toLocaleString(locale.value) : '—'
const actions = computed<Record<string,string>>(() => ({
  BUILD:t('提交构建'), CANCEL:t('取消构建'), RETRY:t('重试构建'), SYNC:t('状态核对'), DEPLOY:t('部署'), ROLLBACK:t('回滚'),
  CREATED:t('匹配构建'), IGNORED:t('未匹配策略'), REJECTED:t('请求未通过校验'), PROCESS_FAILED:t('处理失败'), INVALID_PAYLOAD:t('内容格式错误'),
}))
const selected = ref<PipelineRun>()
const panel = ref(false)
const webhook = ref(false)
const records = ref<Record<string,string>[]>([])
async function showEvents(isWebhook: boolean) {
  webhook.value = isWebhook
  records.value = []
  panel.value = true
  records.value = await events(project.value,service.value,isWebhook)
}
watch(() => route.path, () => { selected.value = undefined; panel.value = false })
let version = 0

const restore = useContext({project,service,environment})
onMounted(async () => {
  projects.value = (await fetchProjects({size: 100})).records
  project.value = restore('project', projects.value)
})
watch(project, async p => {
  ++version
  services.value = []
  service.value = ''
  if (!p) return
  const page = await fetchMicroservices(p, {size: 100})
  if (p !== project.value) return
  services.value = page.records
  service.value = restore('service',services.value)
})
const artifactDetail = ref<ImageArtifact>()
const artifactOpen = ref(false)
watch([project, service, environment], () => {
  selected.value = undefined
  panel.value = artifactOpen.value = false
})
watch(service, () => {
  config.value = undefined
  environment.value = branch.value = ''
  runs.value = []; artifacts.value = []; history.value = []
  refresh()
})
async function refresh() {
  const v = ++version
  const p = project.value, s = service.value
  loading.value = !!s
  if (!s) return
  try {
    const [c, r, a, h] = await Promise.all([fetchReleaseConfiguration(p,s), fetchPipelineRuns(p,s),
      fetchImageArtifacts(p,s), fetchDeploymentRecords(p,s)])
    if (v !== version) return
    config.value = c
    if (!c.environmentPolicies.some(e => e.environmentId === environment.value && e.status === 'ACTIVE'))
      environment.value = restore('environment',c.environmentPolicies.filter(e=>e.status==='ACTIVE').map(e=>({id:e.environmentId})))
    if (!branch.value) branch.value = c.defaultBranch.replace(/^refs\/heads\//, '')
    runs.value = r
    artifacts.value = a
    history.value = h
  } finally {
    if (v === version) loading.value = false
  }
}
async function submit(artifact?: ImageArtifact, prior?: DeploymentRecord) {
  if (busy.value || !policy.value) return
  const p = project.value, s = service.value, e = environment.value
  const action = prior ? t('回滚') : artifact ? t('部署') : t('构建')
  const detail = artifact ? artifact.imageRepository + '@' + artifact.imageDigest + ' → ' + policy.value.helmReleaseName : branch.value
  busy.value = true
  try {
    const ok = await ElMessageBox.confirm(detail, action + ' · ' + policy.value.environmentName,
      { confirmButtonText: t('确认') + ' ' + action, cancelButtonText: t('取消') }).catch(() => false)
    if (!ok) return
    if (artifact) await promote(p,s,e,artifact.id,crypto.randomUUID(),prior?.id)
    else await triggerBuild(p,s,e,branch.value.replace(/^refs\/heads\//, ''))
    ElMessage.success(artifact && policy.value?.approvalRequired ? t('已提交平台审批') : action + ' ' + t('请求已登记，请查看执行状态'))
    await refresh()
  } finally { busy.value = false }
}
useResourceName(()=>services.value.find(s=>s.id===service.value)?.serviceName)
</script>

<template>
  <Teleport to="#resources">
      <template v-for="p in projects" :key="p.id">
        <TreeNode kind="project" :label="p.name" :active="p.id===project" @click="project=p.id" :disabled="busy"/>
        <div v-if="p.id===project" class="branch">
          <template v-for="item in services" :key="item.id">
            <TreeNode kind="service" :label="item.serviceName" :active="item.id===service" :disabled="busy" @click="service=item.id"/>
            <div v-if="item.id===service" class="branch">
              <TreeNode v-for="e in config?.environmentPolicies" :key="e.environmentId" kind="environment" :label="e.environmentName" :active="environment===e.environmentId" :disabled="busy||e.status!=='ACTIVE'" @click="environment=e.environmentId"/>
            </div>
          </template>
        </div>
      </template>
      <small v-if="!projects.length">{{ t('暂无可用项目') }}</small>
  </Teleport>
  <Teleport defer to="#selection">{{projects.find(p=>p.id===project)?.name}} / {{services.find(s=>s.id===service)?.serviceName}} / {{policy?.environmentName}}</Teleport>
  <section class="page-section delivery">
    <div class="page-heading">
      <div><p class="eyebrow">{{ cd ? 'CONTINUOUS DELIVERY' : 'CONTINUOUS INTEGRATION' }}</p>
        <h1>{{ cd ? t('持续部署') : t('持续集成') }}</h1></div>
      <div>
        <el-button v-if="cd" @click="$router.push('/reviews')">{{ t('发布审批') }}</el-button>
        <template v-if="auth.user?.role === 'ADMIN'">
          <el-button v-if="!cd" @click="showEvents(true)">{{ t('Webhook 事件') }}</el-button>
          <el-button :disabled="!service" @click="showEvents(false)">{{ t('操作审计') }}</el-button>
        </template>
      <el-button :loading="loading" :disabled="!service || busy" @click="refresh">{{ t('刷新记录') }}</el-button></div>
    </div>
    <el-card shadow="never">
      <el-form label-position="top" :disabled="busy" class="selectors">
        <el-form-item :label="t('项目')"><el-select v-model="project" filterable>
          <el-option v-for="p in projects" :key="p.id" :label="p.name" :value="p.id" />
        </el-select></el-form-item>
        <el-form-item :label="t('微服务')"><el-select v-model="service" filterable>
          <el-option v-for="s in services" :key="s.id" :label="s.serviceName" :value="s.id" />
        </el-select></el-form-item>
        <el-form-item :label="cd ? t('部署目标') : t('构建来源环境')"><el-select v-model="environment">
          <el-option v-for="e in config?.environmentPolicies" :key="e.environmentId" :label="e.environmentName"
            :value="e.environmentId" :disabled="e.status !== 'ACTIVE'" />
        </el-select></el-form-item>
        <el-form-item v-if="!cd" :label="t('Git 分支')"><el-input v-model.trim="branch" /></el-form-item>
        <el-button v-if="!cd && auth.user?.role === 'ADMIN'" type="primary"
          :disabled="loading || !policy || !branch || config?.buildType !== 'MAVEN'" @click="submit()">{{ t('发起构建') }}</el-button>
      </el-form>
      <small>{{ cd ? ready ? 'Helm · ' + policy?.helmChartPath + ' → ' + policy?.helmReleaseName : t('请先在微服务构建配置中填写 Chart 和 Release')
        : t('手动构建仅生成制品，当前模板支持 Maven。') }} {{cd && policy?.approvalRequired ? t('提交后需由其他授权成员审批。') : ""}} {{ t('未接入执行器时，请求将保持等待状态。') }}</small>
    </el-card>
    <div v-loading="loading">
      <template v-if="cd">
        <h3>{{ t('可发布制品') }}</h3>
        <el-table @row-click="(row:ImageArtifact)=>{artifactDetail=row;artifactOpen=true}" :data="published" :empty-text="t('暂无已发布制品')">
          <el-table-column class-name="technical" prop="imageRepository" :label="t('镜像仓库')" min-width="170" />
          <el-table-column class-name="technical" prop="imageTag" :label="t('标签')" min-width="120" />
          <el-table-column class-name="technical" prop="imageDigest" label="Digest" show-overflow-tooltip min-width="190" />
          <el-table-column class-name="technical" prop="pipelineRunId" :label="t('来源构建')" width="200" />
          <el-table-column v-if="canRequest" :label="t('操作')" width="100">
            <template #default="{row}"><el-button link type="primary" :disabled="busy || !ready" @click.stop="submit(row)">{{ t('部署') }}</el-button></template>
          </el-table-column>
        </el-table>
      </template>
      <div v-if="!cd" class="metrics">
        <div v-for="key in ['RUNNING','PENDING','SUCCESS','FAILED','CANCELED']" :key="key">
          <span>{{states[key]}}</span><b>{{runs.filter(r=>r.status===key).length}}</b>
        </div>
      </div>
      <h3>{{ cd ? t('目标环境发布历史') : t('服务构建记录') }}</h3>
      <el-table :key="route.path" :data="cd ? targetHistory : runs" :empty-text="t('暂无执行记录')">
        <el-table-column :label="t('创建时间')" min-width="180"><template #default="{row}">{{formatTime(row.createdAt)}}</template></el-table-column>
        <el-table-column v-if="cd" :label="t('操作 / 版本')" min-width="150">
          <template #default="{row}">{{ row.operationType === 'ROLLBACK' ? t('回滚') : t('部署') }} · {{ image(row.imageArtifactId)?.imageTag ?? row.imageArtifactId }}</template>
        </el-table-column>
        <el-table-column v-else prop="gitRef" :label="t('分支')" min-width="150" />
        <el-table-column :label="t('环境')" min-width="120"><template #default="{row}">{{ label(row.environmentId) }}</template></el-table-column>
        <el-table-column :label="t('状态')" width="136"><template #default="{row}">
          <el-tag :type="row.status === 'FAILED' ? 'danger' : row.status === 'SUCCESS' ? 'success' : row.status === 'RUNNING' ? 'primary' : 'info'">{{states[row.status]}}</el-tag>
        </template></el-table-column>
        <el-table-column prop="failureSummary" :label="t('失败原因')" min-width="150" />
        <el-table-column v-if="!cd" prop="id" :label="t('构建 ID')" width="200" />
        <el-table-column v-if="!cd" :label="t('操作')" width="120" fixed="right">
          <template #default="{row}"><el-button type="primary" link @click="selected=row">{{ t('详情与日志') }}</el-button></template>
        </el-table-column>
        <el-table-column v-if="cd && canRequest" :label="t('操作')" width="130">
          <template #default="{row}"><el-button v-if="row.status === 'SUCCESS'" link type="primary"
            :disabled="busy || !ready || !image(row.imageArtifactId) || row.helmReleaseName !== policy?.helmReleaseName"
            @click="submit(image(row.imageArtifactId),row)">{{ t('回滚到此版本') }}</el-button></template>
        </el-table-column>
      </el-table>
    </div>
    <el-drawer v-model="artifactOpen" resizable append-to-body :title="t('制品详情')" size="460px">
      <h3>{{artifactDetail?.imageTag}}</h3>
      <code>{{artifactDetail?.imageRepository}}@{{artifactDetail?.imageDigest}}</code>
      <p>{{ t('来源构建 ·') }} {{artifactDetail?.pipelineRunId}}</p>
      <p>{{policy?.environmentName}} → {{policy?.helmReleaseName}}</p>
    </el-drawer>
    <BuildDrawer v-if="selected" :selected="selected" :environment="label(selected.environmentId)" @close="selected=undefined" @refresh="refresh" />
    <el-drawer resizable append-to-body v-model="panel" size="min(1000px,96vw)" :title="webhook ? t('GitHub Webhook 事件 · 全平台') : t('操作审计 · 当前服务')">
      <el-table :data="records" :empty-text="t('暂无事件')">
        <el-table-column :label="t('时间')" width="185"><template #default="{row}">{{formatTime(row.created_at)}}</template></el-table-column>
        <el-table-column :prop="webhook?'repository_key':'actor'" :label="webhook?t('仓库'):t('操作人')" />
        <el-table-column :label="webhook?t('事件 ID'):t('操作')" show-overflow-tooltip>
          <template #default="{row}">{{ webhook ? row.delivery_id : actions[row.action] || row.action }}</template>
        </el-table-column>
        <el-table-column :prop="webhook?'matched_runs':'target'" :label="webhook?t('匹配构建'):t('目标 ID')" min-width="200" />
        <el-table-column :label="t('处理结果')" min-width="170">
          <template #default="{row}">{{actions[row.outcome] || row.outcome}}</template>
        </el-table-column>
      </el-table>
    </el-drawer>
  </section>
</template>

<style scoped>
.metrics { display:grid; grid-template-columns:repeat(auto-fit,minmax(124px,1fr)); gap:14px; margin-top:20px }
.metrics div { display:flex; justify-content:space-between; align-items:center; padding:16px 18px; border:1px solid var(--line); background:var(--surface); border-radius:8px; color:var(--muted); font-size:14px }
.metrics b { font-size:24px; color:var(--ink) }
.metrics div:first-child b { color:var(--accent) }
.metrics div:nth-child(3) b { color:var(--success) }
.metrics div:nth-child(4) b { color:var(--danger) }
.selectors { display: flex; flex-wrap: wrap; gap: 12px; align-items: end; margin-bottom: 12px }
.selectors :deep(.el-form-item) { flex: 1 1 155px; margin: 0 }
.delivery h3 { margin: 24px 0 12px; font-size: 16px }
.delivery small { color: var(--el-text-color-secondary); line-height: 1.6 }
</style>
