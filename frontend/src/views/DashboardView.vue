<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { read } from '../api/review'
const stats = ref<Record<string,number>>({})
const loading = ref(false)
const cards = computed(() => {
  const s=stats.value
  return [
    { label:'可访问项目', value:s.projects, note:'项目管理', path:'/projects' },
    { label:'微服务', value:s.services, note:'服务清单', path:'/microservices' },
    { label:'运行环境', value:s.environments, note:'环境管理', path:'/environments' },
    { label:'待审批发布', value:s.waiting, note:'查看申请', path:'/reviews' },
    { label:'今日构建', value:s.builds, note:'持续集成', path:'/pipelines' },
    { label:'构建成功率', value:s.succeeded+s.failed ? Math.round(100*s.succeeded/(s.succeeded+s.failed))+'%' : '—', note:'仅计算成功和失败任务', path:'/pipelines' },
    { label:'今日构建失败', value:s.failed, note:'查看日志', path:'/pipelines' },
    { label:'今日部署成功', value:s.deployed, note:'持续部署', path:'/deployments' },
  ]
})
async function load() {
  loading.value=true
  try { stats.value=await read<Record<string,number>>('dashboard') }
  finally { loading.value=false }
}
onMounted(load)
</script>
<template>
  <section class="page-section">
    <div class="page-heading">
      <div><p class="eyebrow">OVERVIEW</p><h1>工作台</h1></div>
      <el-button :loading="loading" @click="load">刷新统计</el-button>
    </div>
    <p class="scope">统计范围为有权访问的项目。今日数据按数据库当天创建的任务统计。</p>
    <div v-loading="loading" class="stat-grid">
      <el-card v-for="card in cards" :key="card.label" shadow="hover" class="stat-card">
        <div class="stat-label">{{card.label}}</div>
        <div class="stat-value">{{card.value ?? '—'}}</div>
        <router-link :to="card.path">{{card.note}} →</router-link>
      </el-card>
    </div>
  </section>
</template>
<style scoped>
.scope {color:#60728a; font-size:14px; margin-bottom:22px}
.stat-card a {color:#2861be;text-decoration:none;font-size:13px}
.stat-card .stat-value {font-size:32px;font-weight:650}
</style>
