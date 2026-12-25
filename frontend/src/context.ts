import { inject, type InjectionKey, watch, type Ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

// Only restore IDs after matching them against the authorized result set.
export function useContext(fields:Record<string,Ref<string>>) {
  const route = useRoute()
  const router = useRouter()
  const initial = {...route.query}
  const path = route.path
  watch(Object.values(fields), () => {
    if (route.path !== path) return
    const query = {...route.query}
    for (const [key, field] of Object.entries(fields)) if (field.value) query[key] = field.value; else delete query[key]
    router.replace({path,query})
  }, {flush:'post'})
  return (key:string, rows:{id:string}[]) => {
    const saved = initial[key]
    delete initial[key]
    return rows.find(row => row.id === saved)?.id ?? rows[0]?.id ?? ''
  }
}

export function useResourceName(name:()=>string | undefined) {
  const update = inject(resourceNameKey)
  if (update) watch(name, update, {immediate:true})
}
export const resourceNameKey: InjectionKey<(name?:string)=>void> = Symbol('resourceName')
