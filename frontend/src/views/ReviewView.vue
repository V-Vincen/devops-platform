<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '../stores/auth'
import { fetchProjects, type Project } from '../api/project'
import { fetchEnvironments, type Environment } from '../api/environment'
import { read, decide, envPath, saveGrant, type Review, type Grant, type Change } from '../api/review'

const admin = useAuthStore().user?.role === 'ADMIN'
const projects = ref<Project[]>([])
const envs = ref<Environment[]>([])
const rows = ref<Review[]>([])
const grants = ref<Grant[]>([])
const changes = ref<Change[]>([])
const selected = ref<Review>()
const opened = ref(false)
const project = ref('')
const env = ref('')
const tab = ref('WAITING')
const busy = ref(false)
const titles:Record<string,string> = {WAITING:'待审批',APPROVED:'已批准',REJECTED:'已拒绝',EXEMPT:'免审批'}
const filtered = computed(() => rows.value.filter(r => r.review_state === tab.value))
const time = (s:string) => s?.slice(0,19).replace('T',' ') || '—'
const pretty = (s:string) => s ? JSON.stringify(JSON.parse(s),null,2) : '首次配置'
let version = 0
async function load() {
  const p=project.value, request=++version
  if (!p) return
  const result=await read<Review[]>('projects/'+p+'/reviews')
  if (request===version) rows.value=result
  if (admin) {
    const audit=await read<Change[]>('projects/'+p+'/configuration-audit')
    if (request===version) changes.value=audit
  }
}
async function members() {
  const p=project.value,e=env.value
  grants.value=[]
  if (!p || !e) return
  const result=await read<Grant[]>(envPath(p,e)+'/grants')
  if (p===project.value && e===env.value) grants.value=result
}
watch(project, async p => {
  rows.value=[]; changes.value=[]; envs.value=[]; env.value=''; opened.value=false
  await load()
  if (!admin || project.value!==p || !p) return
  const result=await fetchEnvironments(p,{size:100})
  if (project.value===p) { envs.value=result.records; env.value=envs.value[0]?.id ?? '' }
})
watch(env,members)
onMounted(async () => {
  projects.value=(await fetchProjects({size:100})).records
  project.value=projects.value[0]?.id ?? ''
})
async function vote(row:Review,yes:boolean) {
  const answer=await ElMessageBox.prompt(yes?'批准后将按快照提交发布任务，审批意见可选。':'请说明拒绝原因。',
    yes?'批准发布':'拒绝发布',{confirmButtonText:'确定',cancelButtonText:'取消',inputType:'textarea',
    inputValidator:(v:string) => (!yes && !v?.trim()) ? '拒绝原因不能为空' : (v?.length>500 ? '最多 500 字' : true)}).catch(()=>null)
  if (!answer) return
  busy.value=true
  try {
    await decide(project.value,row.id,yes,answer.value || '')
    opened.value=false
    tab.value=yes?'APPROVED':'REJECTED'
    ElMessage.success(yes?'已批准，请在持续部署查看执行结果':'已拒绝')
    await load()
  } finally { busy.value=false }
}
async function save(g:Grant) {
  busy.value=true
  try {
    await saveGrant(project.value,env.value,g)
    ElMessage.success('环境授权已保存')
    await load()
  } finally { busy.value=false; await members() }
}
</script>
<template>
  <section class="page-section">
    <div class="page-heading">
      <div><p class="eyebrow">RELEASE APPROVALS</p><h1>发布审批</h1></div>
      <div><el-select v-model="project" style="width:220px" filterable placeholder="选择项目" :disabled="busy">
        <el-option v-for="p in projects" :key="p.id" :value="p.id" :label="p.name" />
      </el-select> <el-button @click="load();members()">刷新</el-button></div>
    </div>
    <el-card shadow="never">
      <el-tabs v-model="tab">
        <el-tab-pane v-for="(title,key) in titles" :key="key" :name="key" :label="title+' · '+rows.filter(r=>r.review_state===key).length" />
        <el-tab-pane v-if="admin" name="permissions" label="环境授权" />
        <el-tab-pane v-if="admin" name="audit" label="配置审计" />
      </el-tabs>
      <template v-if="tab==='permissions'">
        <el-select v-model="env" style="width:220px" :disabled="busy">
          <el-option v-for="e in envs" :key="e.id" :label="e.name" :value="e.id" />
        </el-select>
        <p>仅列出已授权本项目的开发者。管理员可审核他人的申请，任何人均不能自批。</p>
        <el-table :data="grants" empty-text="请先为开发者授予项目访问权限">
          <el-table-column prop="display_name" label="成员" /><el-table-column prop="username" label="账号"/>
          <el-table-column label="申请发布与回滚"><template #default="{row}"><el-switch v-model="row.request"/></template></el-table-column>
          <el-table-column label="审批发布"><template #default="{row}"><el-switch v-model="row.review"/></template></el-table-column>
          <el-table-column label="操作"><template #default="{row}"><el-button :disabled="busy" type="primary" link @click="save(row)">保存授权</el-button></template></el-table-column>
        </el-table>
      </template>
      <el-table v-else-if="tab==='audit'" :data="changes" empty-text="暂无配置变更">
        <el-table-column type="expand"><template #default="{row}"><div class="diff">
          <div>变更前<pre>{{pretty(row.previous)}}</pre></div><div>变更后<pre>{{pretty(row.current)}}</pre></div>
        </div></template></el-table-column>
        <el-table-column label="时间"><template #default="{row}">{{time(row.created_at)}}</template></el-table-column>
        <el-table-column prop="actor" label="操作人"/><el-table-column prop="action" label="操作"/>
        <el-table-column prop="target" label="目标 ID"/>
      </el-table>
      <el-table v-else :data="filtered" empty-text="当前项目没有此类记录">
        <el-table-column label="申请时间" width="185"><template #default="{row}">{{time(row.created_at)}}</template></el-table-column>
        <el-table-column prop="service" label="服务"/><el-table-column prop="environment" label="环境"/>
        <el-table-column label="类型"><template #default="{row}">{{row.operation_type==='ROLLBACK'?'回滚':'部署'}}</template></el-table-column>
        <el-table-column prop="tag" label="镜像标签" show-overflow-tooltip/>
        <el-table-column prop="requested_by" label="申请人"/><el-table-column prop="reviewed_by" label="审批人"/>
        <el-table-column label="操作"><template #default="{row}">
          <el-button link type="primary" @click="selected=row;opened=true">{{row.actionable?'审批':'查看快照'}}</el-button>
        </template></el-table-column>
      </el-table>
    </el-card>
    <el-drawer v-model="opened" title="发布快照" size="min(640px,96vw)">
      <template v-if="selected">
        <h2>{{selected.service}} · {{selected.environment}}</h2>
        <el-descriptions :column="1" border>
          <el-descriptions-item label="申请人">{{selected.requested_by}}</el-descriptions-item>
          <el-descriptions-item label="版本">{{selected.repository}}:{{selected.tag}}</el-descriptions-item>
          <el-descriptions-item label="Digest"><code>{{selected.digest}}</code></el-descriptions-item>
          <el-descriptions-item label="Chart">{{selected.chart_path}} · {{selected.ref}}</el-descriptions-item>
          <el-descriptions-item label="命名空间">{{selected.target_namespace}}</el-descriptions-item>
          <el-descriptions-item label="Release">{{selected.helm_release_name}}</el-descriptions-item>
          <el-descriptions-item label="策略">{{selected.policy}}</el-descriptions-item>
          <el-descriptions-item label="审批结果">{{titles[selected.review_state]}} {{selected.reviewed_by}} {{time(selected.reviewed_at)}}</el-descriptions-item>
          <el-descriptions-item label="意见">{{selected.review_note || '—'}}</el-descriptions-item>
        </el-descriptions>
        <p v-if="selected.actionable"><el-button type="primary" :disabled="busy" @click="vote(selected,true)">批准发布</el-button>
          <el-button type="danger" plain :disabled="busy" @click="vote(selected,false)">拒绝发布</el-button></p>
        <p v-else-if="selected.review_state==='WAITING'">等待其他有权限的成员审核。</p>
      </template>
    </el-drawer>
  </section>
</template>
<style scoped>
.diff {display:grid;grid-template-columns:1fr 1fr;gap:20px;padding:16px}
pre,code {white-space:pre-wrap;overflow-wrap:anywhere}
p {color:#52647c;font-size:14px;margin:18px 0}
</style>
