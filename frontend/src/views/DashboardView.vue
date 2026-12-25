<script setup lang="ts">
import { t } from '../preferences'

import { computed, onMounted, ref } from 'vue'
import { read } from '../api/review'
const stats = ref<Record<string,number>>({})
const loading = ref(false)
const cards = computed(() => {
  const s=stats.value
  return [
    { label:t('可访问项目'), value:s.projects, note:t('项目管理'), path:'/projects' },
    { label:t('微服务'), value:s.services, note:t('服务清单'), path:'/microservices' },
    { label:t('运行环境'), value:s.environments, note:t('环境管理'), path:'/environments' },
    { label:t('待审批发布'), value:s.waiting, note:t('查看申请'), path:'/reviews' },
    { label:t('今日构建'), value:s.builds, note:t('持续集成'), path:'/pipelines' },
    { label:t('构建成功率'), value:s.succeeded+s.failed ? Math.round(100*s.succeeded/(s.succeeded+s.failed))+'%' : '—', note:t('仅计算成功和失败任务'), path:'/pipelines' },
    { label:t('今日构建失败'), value:s.failed, note:t('查看日志'), path:'/pipelines' },
    { label:t('今日部署成功'), value:s.deployed, note:t('持续部署'), path:'/deployments' },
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
      <div><p class="eyebrow">OVERVIEW</p><h1>{{ t('工作台') }}</h1></div>
      <el-button :loading="loading" @click="load">{{ t('刷新统计') }}</el-button>
    </div>
    <p class="scope">{{ t('统计范围为有权访问的项目。今日数据按数据库当天创建的任务统计。') }}</p>
    <div v-loading="loading" class="stat-grid">
      <el-card v-for="card in cards" :key="card.label" shadow="never" @click="$router.push(card.path)" class="stat-card">
        <div class="stat-label">{{card.label}}</div>
        <div class="stat-value">{{card.value ?? '—'}}</div>
        <router-link @click.stop :to="card.path">{{card.note}} →</router-link>
      </el-card>
    </div>
  </section>
</template>
<style scoped>
.scope {color:var(--muted); font-size:14px; margin-bottom:22px}
.stat-card a {color:var(--accent);text-decoration:none;font-size:13px}
.stat-card .stat-value {font-size:23px;font-weight:600}
</style>
