<script setup lang="ts">
import { Folder, Box, Layers, User, Container, Server, ClipboardCheck } from '@lucide/vue'
const icons = { project: Folder, service: Box, environment: Layers, user: User, pod: Container, workload: Server, review: ClipboardCheck }
defineProps<{kind:keyof typeof icons; label:string; active?:boolean}>()
</script>
<template>
  <button :class="{active}" :title="label" :aria-pressed="active"><component :is="icons[kind]"/><span>{{label}}</span></button>
</template>
