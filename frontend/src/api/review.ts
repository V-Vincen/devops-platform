import { http, type ApiResponse } from './http'

export interface Review {
  id:string; environment:string; service:string; requested_by:string; review_state:string
  reviewed_by:string; review_note:string; reviewed_at:string; created_at:string; status:string
  operation_type:string; chart_path:string; target_namespace:string; helm_release_name:string
  repository:string; digest:string; tag:string; ref:string; policy:string; cluster:string; actionable:boolean
}

export interface Grant {
  id:string; username:string; display_name:string; request:boolean; review:boolean
}

export interface Change {
  actor:string; action:string; target:string; created_at:string; previous:string; current:string
}

export async function read<T>(path:string) {
  return (await http.get<ApiResponse<T>>('/api/v1/' + path)).data.data!
}

export const envPath = (p:string,e:string) => 'projects/' + p + '/environments/' + e
export const decide = (p:string,id:string,approve:boolean,note:string) =>
  http.post('/api/v1/projects/' + p + '/reviews/' + id,{approve,note})
export const saveGrant = (p:string,e:string,g:Grant) =>
  http.put('/api/v1/' + envPath(p,e) + '/grants/' + g.id,{request:g.request, review:g.review})
