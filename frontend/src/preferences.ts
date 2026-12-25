import { ref, watchEffect } from 'vue'
import { createI18n } from 'vue-i18n'
import en from './en-US.json'
import zh from './zh-CN.json'
import dayjs from 'dayjs'
import 'dayjs/locale/zh-cn'

const i18n = createI18n({
  legacy: false,
  locale: localStorage.getItem('workbench.locale') === 'en-US' ? 'en-US' : 'zh-CN',
  messages: { 'zh-CN': zh, 'en-US': en }
})
export const { locale, t } = i18n.global
export const dark = ref(document.documentElement.classList.contains('dark'))
watchEffect(() => {
  document.documentElement.lang = locale.value
  dayjs.locale(locale.value === 'zh-CN' ? 'zh-cn' : 'en')
  localStorage.setItem('workbench.locale', locale.value)
})
watchEffect(() => {
  document.documentElement.classList.toggle('dark', dark.value)
  localStorage.setItem('workbench.theme', dark.value ? 'dark' : 'light')
})
