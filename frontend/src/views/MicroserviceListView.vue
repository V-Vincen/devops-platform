<script setup lang="ts">
import { t, locale } from '../preferences'

import { History, Settings2 } from '@lucide/vue'
import { useResourceName } from '../context'
import TreeNode from '../TreeNode.vue'
import { useAuthStore } from '../stores/auth'
const auth = useAuthStore()
import { computed, onMounted, reactive, ref, watch } from 'vue'
import {
  Delete,
  EditPen,
  Plus,
  RefreshLeft,
  Search,
  SwitchButton,
  View,
} from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createMicroservice,
  deleteMicroservices,
  fetchMicroservice,
  fetchMicroserviceEnvironmentBindings,
  fetchMicroserviceEnvironmentOptions,
  fetchReleaseConfiguration,
  updateMicroservice,
  updateReleaseConfiguration,
  updateMicroserviceStatus,
  type Microservice,
  type MicroserviceEnvironmentBinding,
  type MicroserviceEnvironmentOption,
  type MicroserviceStatus,
  type ReleaseConfiguration,
} from '../api/microservice'
import {
  fetchDeploymentRecords,
  fetchImageArtifacts,
  fetchPipelineRuns,
  type DeploymentRecord,
  type ImageArtifact,
  type PipelineRun,
} from '../api/releaseExecution'

type MicroserviceRow = MicroserviceEnvironmentBinding

const route = useRoute()
const records = ref<MicroserviceRow[]>([])
const environmentOptions = ref<MicroserviceEnvironmentOption[]>([])
const loading = ref(false)
const optionLoading = ref(false)
const submitting = ref(false)
const detailLoading = ref(false)
const batchDeleting = ref(false)
const actionLoadingId = ref<string | null>(null)
const selectedBindingKeys = ref<string[]>([])
const keyword = ref('')
const status = ref<'' | MicroserviceStatus>('')
const current = ref(1)
const size = ref(10)
const total = ref(0)
const createVisible = ref(false)
const editVisible = ref(false)
const detailVisible = ref(false)
const createFormRef = ref()
const editFormRef = ref()
const detailService = ref<Microservice | null>(null)
const releaseVisible = ref(false)
const releaseLoading = ref(false)
const releaseSubmitting = ref(false)
const releaseFormRef = ref()
const releaseTarget = ref<MicroserviceRow | null>(null)
const releaseForm = reactive({
  repositoryKey: '', provider: 'GITHUB' as 'GITHUB' | 'GITEE', cloneUrl: '', defaultBranch: 'main', credentialReference: '',
  sourceRoot: '/', changePathRules: '["/**"]', buildWorkdir: '.', buildType: 'MAVEN', buildCommand: '',
  dockerfilePath: 'Dockerfile', dockerContextPath: '.', imageRepository: '', environmentPolicies: [] as ReleaseConfiguration['environmentPolicies'],
})
const executionVisible = ref(false)
const executionLoading = ref(false)
const executionTarget = ref<MicroserviceRow | null>(null)
const activeExecutionTab = ref('pipeline-runs')
const pipelineRuns = ref<PipelineRun[]>([])
const imageArtifacts = ref<ImageArtifact[]>([])
const deploymentRecords = ref<DeploymentRecord[]>([])
let executionRequestVersion = 0

const createForm = reactive({
  serviceCode: '',
  serviceName: '',
  repositoryUrl: '',
  branchName: 'main',
  buildType: 'MAVEN',
  imageRepository: '',
  port: 8080,
  replicas: 1,
  cpuLimit: '',
  memoryLimit: '',
  description: '',
  environmentIds: [] as string[],
})

const editForm = reactive({
  id: '',
  projectId: '',
  serviceCode: '',
  serviceName: '',
  repositoryUrl: '',
  branchName: 'main',
  buildType: 'MAVEN',
  imageRepository: '',
  port: 8080,
  replicas: 1,
  cpuLimit: '',
  memoryLimit: '',
  description: '',
})

const rules = {
  serviceCode: [{ required: true, get message() { return t('请输入微服务编码') }, trigger: 'blur' }],
  serviceName: [{ required: true, get message() { return t('请输入微服务名称') }, trigger: 'blur' }],
  repositoryUrl: [{ required: true, get message() { return t('请输入代码仓库地址') }, trigger: 'blur' }],
  branchName: [{ required: true, get message() { return t('请输入构建分支') }, trigger: 'blur' }],
  buildType: [{ required: true, get message() { return t('请选择构建类型') }, trigger: 'change' }],
  imageRepository: [{ required: true, get message() { return t('请输入镜像仓库地址') }, trigger: 'blur' }],
  port: [{ required: true, get message() { return t('请输入服务端口') }, trigger: 'change' }],
  replicas: [{ required: true, get message() { return t('请输入副本数量') }, trigger: 'change' }],
  environmentIds: [{ required: true, type: 'array', min: 1, get message() { return t('请至少选择一个关联环境') }, trigger: 'change' }],
}

const releaseRules = {
  repositoryKey: [{ required: true, get message() { return t('请输入仓库标识') }, trigger: 'blur' }],
  cloneUrl: [{ required: true, get message() { return t('请输入 Git 克隆地址') }, trigger: 'blur' }],
  defaultBranch: [{ required: true, get message() { return t('请输入默认分支') }, trigger: 'blur' }],
  sourceRoot: [{ required: true, get message() { return t('请输入源码根目录') }, trigger: 'blur' }],
  changePathRules: [{ required: true, get message() { return t('请输入变更路径规则') }, trigger: 'blur' }],
  buildWorkdir: [{ required: true, get message() { return t('请输入构建工作目录') }, trigger: 'blur' }],
  buildType: [{ required: true, get message() { return t('请选择构建类型') }, trigger: 'change' }],
  dockerfilePath: [{ required: true, get message() { return t('请输入 Dockerfile 路径') }, trigger: 'blur' }],
  dockerContextPath: [{ required: true, get message() { return t('请输入 Docker 构建上下文') }, trigger: 'blur' }],
  imageRepository: [{ required: true, get message() { return t('请输入镜像仓库') }, trigger: 'blur' }],
}

function queryValue(value: unknown) {
  return typeof value === 'string' ? value : ''
}

const fixedProjectId = computed(() => queryValue(route.params.projectId) || queryValue(route.query.projectId))
const fixedEnvironmentId = computed(() => queryValue(route.params.environmentId) || queryValue(route.query.environmentId))
const selectedRows = computed(() => records.value.filter((row) => selectedBindingKeys.value.includes(bindingKey(row))))
const selectedServices = computed(() => {
  const services = new Map<string, MicroserviceRow>()
  selectedRows.value.forEach((row) => services.set(row.id, row))
  return [...services.values()]
})
const isAllSelected = computed(
  () => records.value.length > 0 && records.value.every((row) => selectedBindingKeys.value.includes(bindingKey(row))),
)
const isAllIndeterminate = computed(
  () => selectedRows.value.length > 0 && selectedRows.value.length < records.value.length,
)
const projectRanges = computed(() => createRanges((row) => row.projectId))
const environmentRanges = computed(() => createRanges(environmentGroupKey))
const selectedEnvironmentProjectId = computed(() => {
  const selected = environmentOptions.value.find((option) => createForm.environmentIds.includes(option.id))
  return selected?.projectId ?? ''
})

/** 每个服务环境关系拥有独立选择键，未关联环境的服务也能被安全选择。 */
function bindingKey(row: MicroserviceRow) {
  return row.bindingId || `unbound-${row.id}`
}

/** 未关联环境的服务各自独立成组，防止全部未关联服务被错误合并。 */
function environmentGroupKey(row: MicroserviceRow) {
  return `${row.projectId}:${row.environmentId || `unbound-${row.id}`}`
}

function createRanges(keyOf: (row: MicroserviceRow) => string) {
  const ranges = new Map<number, number>()
  let start = 0
  while (start < records.value.length) {
    const key = keyOf(records.value[start])
    let end = start + 1
    while (end < records.value.length && keyOf(records.value[end]) === key) {
      end += 1
    }
    ranges.set(start, end - start)
    start = end
  }
  return ranges
}

/** 服务端完成筛选、权限范围和分页，前端只对当前页执行分组合并与选择。 */
async function loadPage() {
  loading.value = true
  try {
    const page = await fetchMicroserviceEnvironmentBindings({
      projectId: fixedProjectId.value || undefined,
      environmentId: fixedEnvironmentId.value || undefined,
      keyword: keyword.value || undefined,
      status: status.value || undefined,
      current: current.value,
      size: size.value,
    })
    records.value = page.records
    current.value = page.current
    size.value = page.size
    total.value = page.total
    selectedBindingKeys.value = []
  } finally {
    loading.value = false
  }
}

/** 下拉选项由后端一次性返回，避免为每个项目、环境重复发起浏览器请求。 */
async function loadEnvironmentOptions() {
  optionLoading.value = true
  try {
    environmentOptions.value = await fetchMicroserviceEnvironmentOptions()
  } finally {
    optionLoading.value = false
  }
}

async function openCreate() {
  await loadEnvironmentOptions()
  createVisible.value = true
}

async function search() {
  current.value = 1
  await loadPage()
}

async function resetSearch() {
  keyword.value = ''
  status.value = ''
  current.value = 1
  await loadPage()
}

async function changePageSize() {
  current.value = 1
  await loadPage()
}

function rowsOfEnvironment(groupKey: string) {
  return records.value.filter((row) => environmentGroupKey(row) === groupKey)
}

function isEnvironmentChecked(groupKey: string) {
  const rows = rowsOfEnvironment(groupKey)
  return rows.length > 0 && rows.every((row) => selectedBindingKeys.value.includes(bindingKey(row)))
}

function isEnvironmentIndeterminate(groupKey: string) {
  const rows = rowsOfEnvironment(groupKey)
  const selectedCount = rows.filter((row) => selectedBindingKeys.value.includes(bindingKey(row))).length
  return selectedCount > 0 && selectedCount < rows.length
}

/** 环境组复选框只选择该环境下的微服务关系，批量删除时会由服务编号去重。 */
function toggleEnvironmentSelection(groupKey: string, checked: boolean) {
  const keys = rowsOfEnvironment(groupKey).map(bindingKey)
  const selected = new Set(selectedBindingKeys.value)
  if (checked) {
    keys.forEach((key) => selected.add(key))
  } else {
    keys.forEach((key) => selected.delete(key))
  }
  selectedBindingKeys.value = [...selected]
}

/** 表头全选仅作用于当前分页数据，防止跨页误删。 */
function toggleAllSelection(checked: boolean) {
  selectedBindingKeys.value = checked ? records.value.map(bindingKey) : []
}

/** 第一列和环境列按环境分组合并，项目列按项目分组合并。 */
function tableSpanMethod({ rowIndex, columnIndex }: { rowIndex: number; columnIndex: number }) {
  if (columnIndex === 0 || columnIndex === 2) {
    const groupSize = environmentRanges.value.get(rowIndex)
    return groupSize ? [groupSize, 1] : [0, 0]
  }
  if (columnIndex === 1) {
    const groupSize = projectRanges.value.get(rowIndex)
    return groupSize ? [groupSize, 1] : [0, 0]
  }
  return [1, 1]
}

function environmentLabel(option: MicroserviceEnvironmentOption) {
  return `${option.projectName}（${option.projectCode}）/ ${option.name}（${option.code}）`
}

/** 选择首个环境后，其他项目选项禁用；服务端仍会再次校验项目归属。 */
function isEnvironmentDisabled(option: MicroserviceEnvironmentOption) {
  return Boolean(selectedEnvironmentProjectId.value) && selectedEnvironmentProjectId.value !== option.projectId
}

function resetCreateForm() {
  Object.assign(createForm, {
    serviceCode: '', serviceName: '', repositoryUrl: '', branchName: 'main', buildType: 'MAVEN',
    imageRepository: '', port: 8080, replicas: 1, cpuLimit: '', memoryLimit: '', description: '', environmentIds: [],
  })
}

function resetEditForm() {
  Object.assign(editForm, {
    id: '', projectId: '', serviceCode: '', serviceName: '', repositoryUrl: '', branchName: 'main',
    buildType: 'MAVEN', imageRepository: '', port: 8080, replicas: 1, cpuLimit: '', memoryLimit: '', description: '',
  })
}

function buildRequest(form: typeof createForm) {
  return {
    serviceCode: form.serviceCode,
    serviceName: form.serviceName,
    repositoryUrl: form.repositoryUrl,
    branchName: form.branchName,
    buildType: form.buildType,
    imageRepository: form.imageRepository,
    port: form.port,
    replicas: form.replicas,
    cpuLimit: form.cpuLimit || undefined,
    memoryLimit: form.memoryLimit || undefined,
    description: form.description || undefined,
    environmentIds: form.environmentIds,
  }
}

async function submitCreate() {
  await createFormRef.value.validate()
  const selectedOptions = environmentOptions.value.filter((option) => createForm.environmentIds.includes(option.id))
  const projectIds = new Set(selectedOptions.map((option) => option.projectId))
  if (selectedOptions.length !== createForm.environmentIds.length || projectIds.size !== 1) {
    ElMessage.warning(t('关联环境必须全部属于同一个项目，请重新选择'))
    return
  }

  submitting.value = true
  try {
    await createMicroservice(selectedOptions[0].projectId, buildRequest(createForm))
    createVisible.value = false
    resetCreateForm()
    current.value = 1
    await loadPage()
    ElMessage.success(t('微服务创建并关联环境成功'))
  } finally {
    submitting.value = false
  }
}

function openEdit(row: MicroserviceRow) {
  Object.assign(editForm, {
    id: row.id,
    projectId: row.projectId,
    serviceCode: row.serviceCode,
    serviceName: row.serviceName,
    repositoryUrl: row.repositoryUrl,
    branchName: row.branchName,
    buildType: row.buildType,
    imageRepository: row.imageRepository,
    port: row.port,
    replicas: row.replicas,
    cpuLimit: row.cpuLimit ?? '',
    memoryLimit: row.memoryLimit ?? '',
    description: row.description ?? '',
  })
  editVisible.value = true
}

function openSelectedEdit() {
  if (selectedServices.value.length === 1) {
    openEdit(selectedServices.value[0])
  }
}

async function submitEdit() {
  await editFormRef.value.validate()
  submitting.value = true
  try {
    await updateMicroservice(editForm.projectId, editForm.id, {
      serviceName: editForm.serviceName,
      repositoryUrl: editForm.repositoryUrl,
      branchName: editForm.branchName,
      buildType: editForm.buildType,
      imageRepository: editForm.imageRepository,
      port: editForm.port,
      replicas: editForm.replicas,
      cpuLimit: editForm.cpuLimit || undefined,
      memoryLimit: editForm.memoryLimit || undefined,
      description: editForm.description || undefined,
    })
    editVisible.value = false
    resetEditForm()
    await loadPage()
    ElMessage.success(t('微服务修改成功'))
  } finally {
    submitting.value = false
  }
}

async function openDetail(row: MicroserviceRow) {
  detailVisible.value = true
  detailLoading.value = true
  try {
    detailService.value = await fetchMicroservice(row.projectId, row.id)
  } finally {
    detailLoading.value = false
  }
}

async function openReleaseConfiguration(row: MicroserviceRow) {
  releaseTarget.value = row
  releaseVisible.value = true
  releaseLoading.value = true
  try {
    const configuration = await fetchReleaseConfiguration(row.projectId, row.id)
    Object.assign(releaseForm, configuration, {
      credentialReference: configuration.credentialReference || '',
      buildCommand: configuration.buildCommand || '',
      environmentPolicies: configuration.environmentPolicies.map((policy) => ({ ...policy })),
    })
  } finally {
    releaseLoading.value = false
  }
}

async function submitReleaseConfiguration() {
  await releaseFormRef.value.validate()
  if (!releaseTarget.value) return
  releaseSubmitting.value = true
  try {
    await updateReleaseConfiguration(releaseTarget.value.projectId, releaseTarget.value.id, {
      repositoryKey: releaseForm.repositoryKey, provider: releaseForm.provider, cloneUrl: releaseForm.cloneUrl,
      defaultBranch: releaseForm.defaultBranch, credentialReference: releaseForm.credentialReference || null,
      sourceRoot: releaseForm.sourceRoot, changePathRules: releaseForm.changePathRules, buildWorkdir: releaseForm.buildWorkdir,
      buildType: releaseForm.buildType, buildCommand: releaseForm.buildCommand || null,
      dockerfilePath: releaseForm.dockerfilePath, dockerContextPath: releaseForm.dockerContextPath,
      imageRepository: releaseForm.imageRepository,
      environmentPolicies: releaseForm.environmentPolicies.map(policy => ({
        environmentId: policy.environmentId, releasePolicy: policy.releasePolicy, approvalRequired: policy.approvalRequired,
        helmChartPath: policy.helmChartPath?.trim() || null, helmReleaseName: policy.helmReleaseName?.trim() || null,
      })),
    })
    releaseVisible.value = false
    await loadPage()
    ElMessage.success(t('构建与发布配置已保存'))
  } finally {
    releaseSubmitting.value = false
  }
}

/** 同时读取三类只读记录；版本号避免快速切换服务时旧响应覆盖当前抽屉。 */
async function loadReleaseExecutions() {
  const target = executionTarget.value
  if (!target) return
  const requestVersion = ++executionRequestVersion
  executionLoading.value = true
  try {
    const [runs, artifacts, deployments] = await Promise.all([
      fetchPipelineRuns(target.projectId, target.id),
      fetchImageArtifacts(target.projectId, target.id),
      fetchDeploymentRecords(target.projectId, target.id),
    ])
    if (requestVersion !== executionRequestVersion) return
    pipelineRuns.value = runs
    imageArtifacts.value = artifacts
    deploymentRecords.value = deployments
  } finally {
    if (requestVersion === executionRequestVersion) {
      executionLoading.value = false
    }
  }
}

async function openReleaseExecutions(row: MicroserviceRow) {
  executionTarget.value = row
  activeExecutionTab.value = 'pipeline-runs'
  pipelineRuns.value = []
  imageArtifacts.value = []
  deploymentRecords.value = []
  executionVisible.value = true
  await loadReleaseExecutions()
}

function closeReleaseExecutions() {
  executionRequestVersion += 1
  executionTarget.value = null
  executionLoading.value = false
}

function executionStatusType(status: string) {
  return {
    SUCCESS: 'success',
    PUBLISHED: 'success',
    RUNNING: 'primary',
    PENDING: 'warning',
    FAILED: 'danger',
    CANCELED: 'info',
  }[status] as 'success' | 'primary' | 'warning' | 'danger' | 'info' | undefined
}

function executionStatusLabel(status: string) {
  return {
    PENDING: t('等待中'),
    RUNNING: t('执行中'),
    SUCCESS: t('成功'),
    FAILED: t('失败'),
    CANCELED: t('已取消'),
    PUBLISHED: t('已发布'),
  }[status] || status
}

function operationTypeLabel(operationType: DeploymentRecord['operationType']) {
  return operationType === 'ROLLBACK' ? t('回滚') : t('部署')
}

async function toggleStatus(row: MicroserviceRow) {
  const targetStatus: MicroserviceStatus = row.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  const actionText = targetStatus === 'DISABLED' ? t('停用') : t('启用')
  try {
    await ElMessageBox.confirm(t('confirmation408', [actionText, row.serviceName]), t('confirmation409', [actionText]), {
      type: 'warning', confirmButtonText: t('确定'), cancelButtonText: t('取消'),
    })
  } catch {
    return
  }
  actionLoadingId.value = row.id
  try {
    await updateMicroserviceStatus(row.projectId, row.id, targetStatus)
    await loadPage()
    ElMessage.success(t('confirmation410', [actionText]))
  } finally {
    actionLoadingId.value = null
  }
}

/** 删除服务会同步删除服务在全部环境中的关联，重复选中同一服务时仅提交一次编号。 */
async function removeServices(rows: MicroserviceRow[] = selectedServices.value) {
  const uniqueRows = [...new Map(rows.map((row) => [row.id, row])).values()]
  if (uniqueRows.length === 0) {
    ElMessage.warning(t('请先选择需要删除的微服务'))
    return
  }
  if (uniqueRows.some((row) => row.status === 'ACTIVE')) {
    ElMessage.warning(t('选中微服务包含启用状态数据，请先全部停用'))
    return
  }
  try {
    await ElMessageBox.confirm(
      t('confirmation411', [uniqueRows.length]),
      t('批量删除微服务'),
      { type: 'error', confirmButtonText: t('确认删除'), cancelButtonText: t('取消') },
    )
  } catch {
    return
  }
  batchDeleting.value = true
  try {
    await deleteMicroservices(uniqueRows.map((row) => row.id))
    selectedBindingKeys.value = []
    await loadPage()
    ElMessage.success(t('confirmation412', [uniqueRows.length]))
  } finally {
    batchDeleting.value = false
  }
}

function formatDateTime(value?: string | null) {
  return value ? new Date(value).toLocaleString(locale.value, { hour12: false }) : '-'
}

onMounted(loadPage)

/** 同一组件收到项目或环境入口的新查询参数时，重新加载对应的分页范围。 */
watch(() => route.fullPath, async () => {
  current.value = 1
  await loadPage()
})
useResourceName(()=>fixedProjectId.value ? records.value[0]?.projectName : undefined)
</script>

<template>
  <Teleport to="#resources">
      <small>{{ t('当前页 ·') }} {{records.length}}</small>
      <template v-for="(row,i) in records" :key="bindingKey(row)">
        <small v-if="projectRanges.has(i)" :title="row.projectName">{{row.projectName}}</small>
        <small v-if="environmentRanges.has(i)" :title="row.environmentName || ''">↳ {{row.environmentName || t('未关联环境')}}</small>
        <TreeNode kind="service" :label="row.serviceName" @click="openDetail(row)"/>
      </template>
  </Teleport>
  <Teleport defer to="#selection">{{records.length}} {{ t('· 当前页') }}</Teleport>
  <section class="page-section">
    <div class="page-heading compact-page-heading">
      <div>
        <p class="eyebrow">MICROSERVICES</p>
        <div class="page-title-row">
          <h1>{{ t('微服务管理') }}</h1>
          <span class="page-title-divider" />
          <p class="page-description">{{ t('按项目和环境分组维护代码仓库、构建参数、镜像地址与运行资源。') }}</p>
        </div>
      </div>
    </div>

    <el-card shadow="never" class="filter-card">
      <div class="filter-layout">
        <div class="filter-fields">
          <label class="filter-field">
            <span>{{ t('服务关键字') }}</span>
            <el-input v-model="keyword" clearable :placeholder="t('编码、名称或仓库地址')" @keyup.enter="search" />
          </label>
          <label class="filter-field">
            <span>{{ t('服务状态') }}</span>
            <el-select v-model="status" clearable :placeholder="t('全部状态')">
              <el-option :label="t('已启用')" value="ACTIVE" />
              <el-option :label="t('已停用')" value="DISABLED" />
            </el-select>
          </label>
        </div>
        <div class="filter-actions">
          <el-button size="small" class="action-button action-search" :icon="Search" @click="search">{{ t('搜索') }}</el-button>
          <el-button size="small" class="action-button action-reset" :icon="RefreshLeft" @click="resetSearch">{{ t('重置') }}</el-button>
        </div>
      </div>
    </el-card>

    <el-card shadow="never" class="table-card">
      <div class="table-toolbar">
        <div class="table-toolbar-actions">
          <el-button size="small" class="action-button action-create" :icon="Plus" :loading="optionLoading" @click="openCreate">{{ t('新增') }}</el-button>
          <el-button size="small" class="action-button action-edit" :icon="EditPen" :disabled="selectedServices.length !== 1" @click="openSelectedEdit">{{ t('修改') }}</el-button>
          <el-button size="small" class="action-button action-delete" :icon="Delete" :disabled="selectedServices.length === 0" :loading="batchDeleting" @click="removeServices()">{{ t('删除') }}</el-button>
        </div>
      </div>

      <el-table show-overflow-tooltip v-loading="loading" :data="records" :span-method="tableSpanMethod" :row-key="bindingKey" border>
        <el-table-column label="" fixed="left" width="56" align="center" :resizable="false">
          <template #header>
            <el-checkbox :model-value="isAllSelected" :indeterminate="isAllIndeterminate" :aria-label="t('选择当前页全部微服务')" @change="toggleAllSelection(Boolean($event))" />
          </template>
          <template #default="{ row }">
            <el-checkbox :model-value="isEnvironmentChecked(environmentGroupKey(row))" :indeterminate="isEnvironmentIndeterminate(environmentGroupKey(row))" :aria-label="t('confirmation413', [row.environmentName || t('未关联环境')])" @change="toggleEnvironmentSelection(environmentGroupKey(row), Boolean($event))" />
          </template>
        </el-table-column>
        <el-table-column :label="t('项目')" min-width="165">
          <template #default="{ row }"><div class="project-group-cell"><div class="project-group-name">{{ row.projectName }}</div><div class="project-group-code">{{ row.projectCode }}</div></div></template>
        </el-table-column>
        <el-table-column :label="t('环境')" min-width="165">
          <template #default="{ row }"><div class="project-group-cell"><div class="project-group-name">{{ row.environmentName || t('未关联环境') }}</div><div class="project-group-code">{{ row.environmentCode || '-' }}</div></div></template>
        </el-table-column>
        <el-table-column class-name="technical" prop="serviceCode" :label="t('服务编码')" min-width="155" />
        <el-table-column prop="serviceName" :label="t('服务名称')" min-width="165" />
        <el-table-column prop="buildType" :label="t('构建类型')" min-width="110" />
        <el-table-column class-name="technical" prop="branchName" :label="t('分支')" min-width="120" />
        <el-table-column class-name="technical" prop="repositoryUrl" :label="t('代码仓库')" min-width="240" show-overflow-tooltip />
        <el-table-column class-name="technical" prop="imageRepository" :label="t('镜像仓库')" min-width="220" show-overflow-tooltip />
        <el-table-column prop="status" :label="t('状态')" width="100"><template #default="{ row }"><el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'">{{ row.status === 'ACTIVE' ? t('已启用') : t('已停用') }}</el-tag></template></el-table-column>
        <el-table-column prop="createdAt" :label="t('创建时间')" min-width="180"><template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template></el-table-column>
        <el-table-column :label="t('操作')" fixed="right" width="210" :resizable="false" class-name="operation-column">
          <template #default="{ row }">
            <el-button size="small" class="table-action-button action-detail" :icon="View" @click="openDetail(row)" :title="t('详情')" :aria-label="t('详情')"/>
            <el-button size="small" class="table-action-button action-edit" :icon="Settings2" @click="openReleaseConfiguration(row)" :title="t('构建配置')" :aria-label="t('构建配置')"/>
            <el-button size="small" class="table-action-button action-detail" :icon="History" @click="openReleaseExecutions(row)" :title="t('发布记录')" :aria-label="t('发布记录')"/>
            <el-button size="small" class="table-action-button action-edit" :icon="EditPen" @click="openEdit(row)" :title="t('修改')" :aria-label="t('修改')"/>
            <el-button size="small" class="table-action-button" :class="row.status === 'ACTIVE' ? 'action-warning' : 'action-enable'" :icon="SwitchButton" :loading="actionLoadingId === row.id" @click="toggleStatus(row)" :title="row.status === 'ACTIVE' ? t('停用') : t('启用')" :aria-label="row.status === 'ACTIVE' ? t('停用') : t('启用')"/>
            <el-button size="small" class="table-action-button action-delete" :icon="Delete" :disabled="row.status === 'ACTIVE'" :loading="batchDeleting" @click="removeServices([row])" :title="t('删除')" :aria-label="t('删除')"/>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-row">
        <el-pagination v-model:current-page="current" v-model:page-size="size" background layout="total, sizes, prev, pager, next" :total="total" @current-change="loadPage" @size-change="changePageSize" />
      </div>
    </el-card>

    <el-dialog v-model="createVisible" :title="t('新建微服务')" width="680px" @closed="resetCreateForm">
      <el-form ref="createFormRef" :model="createForm" :rules="rules" label-width="112px">
        <el-form-item :label="t('服务编码')" prop="serviceCode"><el-input v-model="createForm.serviceCode" :placeholder="t('例如 order-service')" /></el-form-item>
        <el-form-item :label="t('服务名称')" prop="serviceName"><el-input v-model="createForm.serviceName" :placeholder="t('例如 订单服务')" /></el-form-item>
        <el-form-item :label="t('代码仓库')" prop="repositoryUrl"><el-input v-model="createForm.repositoryUrl" :placeholder="t('例如 https://gitee.com/org/order-service')" /></el-form-item>
        <el-form-item :label="t('构建分支')" class-name="technical" prop="branchName"><el-input v-model="createForm.branchName" :placeholder="t('例如 main')" /></el-form-item>
        <el-form-item :label="t('构建类型')" prop="buildType"><el-select v-model="createForm.buildType" class="form-control"><el-option label="Maven" value="MAVEN" /><el-option label="Node.js" value="NODE_JS" /><el-option label="Gradle" value="GRADLE" /><el-option :label="t('其他')" value="OTHER" /></el-select></el-form-item>
        <el-form-item :label="t('镜像仓库')" prop="imageRepository"><el-input v-model="createForm.imageRepository" :placeholder="t('例如 nexus.local/test/order-service')" /></el-form-item>
        <el-form-item :label="t('服务端口')" prop="port"><el-input-number v-model="createForm.port" :min="1" :max="65535" class="form-control" /></el-form-item>
        <el-form-item :label="t('副本数量')" prop="replicas"><el-input-number v-model="createForm.replicas" :min="1" :max="20" class="form-control" /></el-form-item>
        <el-form-item :label="t('CPU 上限')"><el-input v-model="createForm.cpuLimit" :placeholder="t('例如 500m')" /></el-form-item>
        <el-form-item :label="t('内存上限')"><el-input v-model="createForm.memoryLimit" :placeholder="t('例如 512Mi')" /></el-form-item>
        <el-form-item :label="t('服务描述')"><el-input v-model="createForm.description" type="textarea" :rows="3" /></el-form-item>
        <el-form-item :label="t('关联环境')" prop="environmentIds">
          <el-select v-model="createForm.environmentIds" multiple filterable clearable class="form-control" :placeholder="t('请选择同一项目下的一个或多个环境')">
            <el-option v-for="option in environmentOptions" :key="option.id" :label="environmentLabel(option)" :value="option.id" :disabled="isEnvironmentDisabled(option)" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer><el-button @click="createVisible = false">{{ t('取消') }}</el-button><el-button type="primary" :loading="submitting" @click="submitCreate">{{ t('创建') }}</el-button></template>
    </el-dialog>

    <el-dialog v-model="editVisible" :title="t('编辑微服务')" width="680px" @closed="resetEditForm">
      <el-form ref="editFormRef" :model="editForm" :rules="rules" label-width="112px">
        <el-form-item :label="t('服务编码')"><el-input v-model="editForm.serviceCode" disabled /></el-form-item>
        <el-form-item :label="t('服务名称')" prop="serviceName"><el-input v-model="editForm.serviceName" /></el-form-item>
        <el-form-item :label="t('代码仓库')" prop="repositoryUrl"><el-input v-model="editForm.repositoryUrl" /></el-form-item>
        <el-form-item :label="t('构建分支')" class-name="technical" prop="branchName"><el-input v-model="editForm.branchName" /></el-form-item>
        <el-form-item :label="t('构建类型')" prop="buildType"><el-select v-model="editForm.buildType" class="form-control"><el-option label="Maven" value="MAVEN" /><el-option label="Node.js" value="NODE_JS" /><el-option label="Gradle" value="GRADLE" /><el-option :label="t('其他')" value="OTHER" /></el-select></el-form-item>
        <el-form-item :label="t('镜像仓库')" prop="imageRepository"><el-input v-model="editForm.imageRepository" /></el-form-item>
        <el-form-item :label="t('服务端口')" prop="port"><el-input-number v-model="editForm.port" :min="1" :max="65535" class="form-control" /></el-form-item>
        <el-form-item :label="t('副本数量')" prop="replicas"><el-input-number v-model="editForm.replicas" :min="1" :max="20" class="form-control" /></el-form-item>
        <el-form-item :label="t('CPU 上限')"><el-input v-model="editForm.cpuLimit" /></el-form-item>
        <el-form-item :label="t('内存上限')"><el-input v-model="editForm.memoryLimit" /></el-form-item>
        <el-form-item :label="t('服务描述')"><el-input v-model="editForm.description" type="textarea" :rows="3" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="editVisible = false">{{ t('取消') }}</el-button><el-button type="primary" :loading="submitting" @click="submitEdit">{{ t('保存') }}</el-button></template>
    </el-dialog>

    <el-dialog v-model="releaseVisible" :title="t('构建与发布配置')" width="760px">
      <el-form :disabled="auth.user?.role !== 'ADMIN'" v-loading="releaseLoading" ref="releaseFormRef" :model="releaseForm" :rules="releaseRules" label-width="128px">
        <el-form-item :label="t('仓库标识')" prop="repositoryKey"><el-input v-model="releaseForm.repositoryKey" :placeholder="t('例如 platform-monorepo')" /></el-form-item>
        <el-form-item :label="t('代码平台')"><el-select v-model="releaseForm.provider" class="form-control"><el-option label="GitHub" value="GITHUB" /><el-option label="Gitee" value="GITEE" /></el-select></el-form-item>
        <el-form-item :label="t('Git 克隆地址')" prop="cloneUrl"><el-input v-model="releaseForm.cloneUrl" /></el-form-item>
        <el-form-item :label="t('默认分支')" prop="defaultBranch"><el-input v-model="releaseForm.defaultBranch" /></el-form-item>
        <el-form-item :label="t('凭据引用')"><el-input v-model="releaseForm.credentialReference" :placeholder="t('仅填凭据标识，不填写 Token 或密码')" /></el-form-item>
        <el-form-item :label="t('源码根目录')" prop="sourceRoot"><el-input v-model="releaseForm.sourceRoot" :placeholder="t('独立仓库填 /，单仓库填写模块目录')" /></el-form-item>
        <el-form-item :label="t('变更路径规则')" prop="changePathRules"><el-input v-model="releaseForm.changePathRules" :placeholder="t('pathExample')" /></el-form-item>
        <el-form-item :label="t('构建工作目录')" prop="buildWorkdir"><el-input v-model="releaseForm.buildWorkdir" /></el-form-item>
        <el-form-item :label="t('构建类型')" prop="buildType"><el-select v-model="releaseForm.buildType" class="form-control"><el-option label="Maven" value="MAVEN" /><el-option label="Node.js" value="NODE_JS" /><el-option label="Gradle" value="GRADLE" /><el-option :label="t('其他')" value="OTHER" /></el-select></el-form-item>
        <el-form-item :label="t('构建命令')"><el-input v-model="releaseForm.buildCommand" :placeholder="t('可选；后续由通用 Pipeline 受控执行')" /></el-form-item>
        <el-form-item label="Dockerfile" prop="dockerfilePath"><el-input v-model="releaseForm.dockerfilePath" /></el-form-item>
        <el-form-item :label="t('构建上下文')" prop="dockerContextPath"><el-input v-model="releaseForm.dockerContextPath" /></el-form-item>
        <el-form-item :label="t('镜像仓库')" prop="imageRepository"><el-input v-model="releaseForm.imageRepository" /></el-form-item>
        <el-divider content-position="left">{{ t('环境发布策略') }}</el-divider>
        <div v-for="policy in releaseForm.environmentPolicies" :key="policy.environmentId" class="form-grid">
          <el-form-item :label="`${policy.environmentName}（${policy.environmentCode}）`"><el-select v-model="policy.releasePolicy" class="form-control"><el-option :label="t('仅手动发布')" value="MANUAL_ONLY" /><el-option :label="t('自动构建，手动部署')" value="AUTO_BUILD_MANUAL_DEPLOY" /><el-option :label="t('自动构建并部署')" value="AUTO_BUILD_AUTO_DEPLOY" /></el-select></el-form-item>
          <el-form-item label="Helm Chart"><el-input v-model="policy.helmChartPath" maxlength="500" :placeholder="t('仓库相对路径，如 deploy/chart')" /></el-form-item>
          <el-form-item :label="t('Release 名称')"><el-input v-model="policy.helmReleaseName" maxlength="53" :placeholder="t('如 orders-test')" /></el-form-item>
          <el-form-item :label="t('平台审批')"><el-switch v-model="policy.approvalRequired" :active-text="t('需要')" :inactive-text="t('不需要')" /></el-form-item>
        </div>
      </el-form>
      <template #footer><el-button @click="releaseVisible = false">{{ t('取消') }}</el-button><el-button type="primary" v-if="auth.user?.role === 'ADMIN'" :loading="releaseSubmitting" @click="submitReleaseConfiguration">{{ t('保存') }}</el-button></template>
    </el-dialog>

    <el-drawer resizable append-to-body v-model="executionVisible" :title="t('构建与发布记录')" size="78%" @closed="closeReleaseExecutions">
      <div v-loading="executionLoading" class="execution-drawer">
        <div class="execution-heading">
          <div>
            <div class="execution-service-name">{{ executionTarget?.serviceName || '-' }}</div>
            <div class="execution-service-code">{{ executionTarget?.serviceCode || '-' }}</div>
          </div>
          <el-button size="small" class="action-button action-reset" :icon="RefreshLeft" :loading="executionLoading" @click="loadReleaseExecutions">{{ t('刷新记录') }}</el-button>
        </div>
        <el-tabs v-model="activeExecutionTab">
          <el-tab-pane :label="t('构建记录')" name="pipeline-runs">
            <el-table :data="pipelineRuns" border :empty-text="t('暂无构建记录')">
              <el-table-column class-name="technical" prop="id" :label="t('记录 ID')" min-width="165" show-overflow-tooltip />
              <el-table-column prop="triggerType" :label="t('触发方式')" min-width="100" />
              <el-table-column class-name="technical" prop="gitRef" :label="t('分支')" min-width="150" show-overflow-tooltip />
              <el-table-column class-name="technical" prop="commitSha" :label="t('提交号')" min-width="130" show-overflow-tooltip><template #default="{ row }">{{ row.commitSha || '-' }}</template></el-table-column>
              <el-table-column prop="status" :label="t('状态')" width="100"><template #default="{ row }"><el-tag :type="executionStatusType(row.status)">{{ executionStatusLabel(row.status) }}</el-tag></template></el-table-column>
              <el-table-column label="Jenkins" min-width="170"><template #default="{ row }"><el-link v-if="row.jenkinsBuildUrl" :href="row.jenkinsBuildUrl" target="_blank" type="primary">{{ row.jenkinsJobName || t('查看构建') }} #{{ row.jenkinsBuildNumber ?? '-' }}</el-link><span v-else>{{ row.jenkinsJobName || '-' }}</span></template></el-table-column>
              <el-table-column :label="t('失败原因')" min-width="220" show-overflow-tooltip><template #default="{ row }">{{ row.failureSummary || '-' }}</template></el-table-column>
              <el-table-column :label="t('创建时间')" min-width="170"><template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template></el-table-column>
            </el-table>
          </el-tab-pane>
          <el-tab-pane :label="t('镜像制品')" name="image-artifacts">
            <el-table :data="imageArtifacts" border :empty-text="t('暂无镜像制品')">
              <el-table-column class-name="technical" prop="id" :label="t('制品 ID')" min-width="165" show-overflow-tooltip />
              <el-table-column class-name="technical" prop="imageRepository" :label="t('镜像仓库')" min-width="220" show-overflow-tooltip />
              <el-table-column class-name="technical" prop="imageTag" :label="t('标签')" min-width="150" show-overflow-tooltip />
              <el-table-column class-name="technical" prop="imageDigest" label="Digest" min-width="240" show-overflow-tooltip />
              <el-table-column prop="status" :label="t('状态')" width="100"><template #default="{ row }"><el-tag :type="executionStatusType(row.status)">{{ executionStatusLabel(row.status) }}</el-tag></template></el-table-column>
              <el-table-column :label="t('发布时间')" min-width="170"><template #default="{ row }">{{ formatDateTime(row.publishedAt) }}</template></el-table-column>
            </el-table>
          </el-tab-pane>
          <el-tab-pane :label="t('部署记录')" name="deployments">
            <el-table :data="deploymentRecords" border :empty-text="t('暂无部署记录')">
              <el-table-column class-name="technical" prop="id" :label="t('记录 ID')" min-width="165" show-overflow-tooltip />
              <el-table-column :label="t('操作')" min-width="90"><template #default="{ row }">{{ operationTypeLabel(row.operationType) }}</template></el-table-column>
              <el-table-column prop="helmReleaseName" label="Helm Release" min-width="160" show-overflow-tooltip />
              <el-table-column prop="helmRevision" :label="t('版本')" width="90"><template #default="{ row }">{{ row.helmRevision ?? '-' }}</template></el-table-column>
              <el-table-column prop="status" :label="t('状态')" width="100"><template #default="{ row }"><el-tag :type="executionStatusType(row.status)">{{ executionStatusLabel(row.status) }}</el-tag></template></el-table-column>
              <el-table-column :label="t('失败原因')" min-width="220" show-overflow-tooltip><template #default="{ row }">{{ row.failureSummary || '-' }}</template></el-table-column>
              <el-table-column :label="t('完成时间')" min-width="170"><template #default="{ row }">{{ formatDateTime(row.finishedAt || row.deployedAt || row.createdAt) }}</template></el-table-column>
            </el-table>
          </el-tab-pane>
        </el-tabs>
      </div>
    </el-drawer>

    <el-drawer resizable append-to-body v-model="detailVisible" :title="t('微服务详情')" size="520px">
      <div v-loading="detailLoading">
        <template v-if="detailService">
          <el-descriptions :column="1" border>
            <el-descriptions-item :label="t('服务编码')">{{ detailService.serviceCode }}</el-descriptions-item>
            <el-descriptions-item :label="t('服务名称')">{{ detailService.serviceName }}</el-descriptions-item>
            <el-descriptions-item :label="t('代码仓库')">{{ detailService.repositoryUrl }}</el-descriptions-item>
            <el-descriptions-item :label="t('构建分支')">{{ detailService.branchName }}</el-descriptions-item>
            <el-descriptions-item :label="t('构建类型')">{{ detailService.buildType }}</el-descriptions-item>
            <el-descriptions-item :label="t('镜像仓库')">{{ detailService.imageRepository }}</el-descriptions-item>
            <el-descriptions-item :label="t('端口 / 副本')">{{ detailService.port }} / {{ detailService.replicas }}</el-descriptions-item>
            <el-descriptions-item :label="t('资源限制')">{{ detailService.cpuLimit || '-' }} / {{ detailService.memoryLimit || '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('状态')"><el-tag :type="detailService.status === 'ACTIVE' ? 'success' : 'info'">{{ detailService.status === 'ACTIVE' ? t('启用') : t('停用') }}</el-tag></el-descriptions-item>
            <el-descriptions-item :label="t('描述')">{{ detailService.description || '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('更新时间')">{{ formatDateTime(detailService.updatedAt) }}</el-descriptions-item>
          </el-descriptions>
        </template>
      </div>
    </el-drawer>
  </section>
</template>

<style scoped>
.execution-drawer {
  min-height: 280px;
}

.execution-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.execution-service-name {
  color: var(--ink);
  font-size: 16px;
  font-weight: 700;
}

.execution-service-code {
  margin-top: 4px;
  color: var(--muted);
  font-size: 12px;
}

@media (max-width: 768px) {
  .execution-heading {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>
