<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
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
const history = ref<DeploymentRecord[]>([])
const busy = ref(false)
const loading = ref(false)
const policy = computed(() => config.value?.environmentPolicies.find(p => p.environmentId === environment.value))
const ready = computed(() => policy.value?.helmChartPath && policy.value.helmReleaseName)
const published = computed(() => artifacts.value.filter(a => a.status === 'PUBLISHED'))
const targetHistory = computed(() => history.value.filter(d => d.environmentId === environment.value))
const label = (id: string) => config.value?.environmentPolicies.find(p => p.environmentId === id)?.environmentName ?? id
const image = (id: string) => artifacts.value.find(a => a.id === id)
const states: Record<string,string> = { PENDING: '等待执行', RUNNING: '执行中', SUCCESS: '成功', FAILED: '失败', CANCELED: '已取消' }
let version = 0

onMounted(async () => {
  projects.value = (await fetchProjects({size: 100})).records
  project.value = projects.value[0]?.id ?? ''
})
watch(project, async p => {
  ++version
  services.value = []
  service.value = ''
  if (!p) return
  const page = await fetchMicroservices(p, {size: 100})
  if (p !== project.value) return
  services.value = page.records
  service.value = services.value[0]?.id ?? ''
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
      environment.value = c.environmentPolicies.find(e => e.status === 'ACTIVE')?.environmentId ?? ''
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
  const action = prior ? '回滚' : artifact ? '部署' : '构建'
  const detail = artifact ? artifact.imageRepository + '@' + artifact.imageDigest + ' → ' + policy.value.helmReleaseName : branch.value
  busy.value = true
  try {
    const ok = await ElMessageBox.confirm(detail, action + ' · ' + policy.value.environmentName,
      { confirmButtonText: '确认' + action, cancelButtonText: '取消' }).catch(() => false)
    if (!ok) return
    if (artifact) await promote(p,s,e,artifact.id,crypto.randomUUID(),prior?.id)
    else await triggerBuild(p,s,e,branch.value.replace(/^refs\/heads\//, ''))
    ElMessage.success(action + '请求已登记，请查看执行状态')
    await refresh()
  } finally { busy.value = false }
}
</script>

<template>
  <section class="page-section delivery">
    <div class="page-heading">
      <div><p class="eyebrow">{{ cd ? 'CONTINUOUS DELIVERY' : 'CONTINUOUS INTEGRATION' }}</p>
        <h1>{{ cd ? '持续部署' : '持续集成' }}</h1></div>
      <el-button :loading="loading" :disabled="!service || busy" @click="refresh">刷新记录</el-button>
    </div>
    <el-card shadow="never">
      <el-form label-position="top" :disabled="busy" class="selectors">
        <el-form-item label="项目"><el-select v-model="project" filterable>
          <el-option v-for="p in projects" :key="p.id" :label="p.name" :value="p.id" />
        </el-select></el-form-item>
        <el-form-item label="微服务"><el-select v-model="service" filterable>
          <el-option v-for="s in services" :key="s.id" :label="s.serviceName" :value="s.id" />
        </el-select></el-form-item>
        <el-form-item :label="cd ? '部署目标' : '构建来源环境'"><el-select v-model="environment">
          <el-option v-for="e in config?.environmentPolicies" :key="e.environmentId" :label="e.environmentName"
            :value="e.environmentId" :disabled="e.status !== 'ACTIVE'" />
        </el-select></el-form-item>
        <el-form-item v-if="!cd" label="Git 分支"><el-input v-model.trim="branch" /></el-form-item>
        <el-button v-if="!cd && auth.user?.role === 'ADMIN'" type="primary"
          :disabled="loading || !policy || !branch || config?.buildType !== 'MAVEN'" @click="submit()">发起构建</el-button>
      </el-form>
      <small>{{ cd ? ready ? 'Helm · ' + policy?.helmChartPath + ' → ' + policy?.helmReleaseName : '请先在微服务构建配置中填写 Chart 和 Release'
        : '手动构建仅生成制品，当前模板支持 Maven。' }} 未接入执行器时，请求将保持等待状态。</small>
    </el-card>
    <div v-loading="loading">
      <template v-if="cd">
        <h3>可发布制品</h3>
        <el-table :data="published" empty-text="暂无已发布制品">
          <el-table-column prop="imageRepository" label="镜像仓库" min-width="170" />
          <el-table-column prop="imageTag" label="标签" min-width="120" />
          <el-table-column prop="imageDigest" label="Digest" show-overflow-tooltip min-width="190" />
          <el-table-column prop="pipelineRunId" label="来源构建" width="200" />
          <el-table-column v-if="auth.user?.role === 'ADMIN'" label="操作" width="100">
            <template #default="{row}"><el-button link type="primary" :disabled="busy || !ready" @click="submit(row)">部署</el-button></template>
          </el-table-column>
        </el-table>
      </template>
      <h3>{{ cd ? '目标环境发布历史' : '服务构建记录' }}</h3>
      <el-table :key="route.path" :data="cd ? targetHistory : runs" empty-text="暂无执行记录">
        <el-table-column prop="createdAt" label="创建时间" min-width="180" />
        <el-table-column v-if="cd" label="操作 / 版本" min-width="150">
          <template #default="{row}">{{ row.operationType === 'ROLLBACK' ? '回滚' : '部署' }} · {{ image(row.imageArtifactId)?.imageTag ?? row.imageArtifactId }}</template>
        </el-table-column>
        <el-table-column v-else prop="gitRef" label="分支" min-width="150" />
        <el-table-column label="环境"><template #default="{row}">{{ label(row.environmentId) }}</template></el-table-column>
        <el-table-column label="状态" width="112"><template #default="{row}">
          <el-tag :type="row.status === 'FAILED' ? 'danger' : row.status === 'SUCCESS' ? 'success' : 'info'">{{states[row.status]}}</el-tag>
        </template></el-table-column>
        <el-table-column prop="failureSummary" label="失败原因" min-width="150" />
        <el-table-column v-if="!cd" prop="id" label="构建 ID" width="200" />
        <el-table-column v-if="cd && auth.user?.role === 'ADMIN'" label="操作" width="130">
          <template #default="{row}"><el-button v-if="row.status === 'SUCCESS'" link type="primary"
            :disabled="busy || !ready || !image(row.imageArtifactId) || row.helmReleaseName !== policy?.helmReleaseName"
            @click="submit(image(row.imageArtifactId),row)">回滚到此版本</el-button></template>
        </el-table-column>
      </el-table>
    </div>
  </section>
</template>

<style scoped>
.selectors { display: flex; flex-wrap: wrap; gap: 12px; align-items: end; margin-bottom: 12px }
.selectors :deep(.el-form-item) { flex: 1 1 155px; margin: 0 }
.delivery h3 { margin: 24px 0 12px; font-size: 16px }
.delivery small { color: var(--el-text-color-secondary); line-height: 1.6 }
</style>
