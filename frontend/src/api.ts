import { androidRequest } from './android'
export const isDesktop = '__TAURI_INTERNALS__' in window && !/Android/i.test(navigator.userAgent)
export async function restartElevated(){const {invoke}=await import('@tauri-apps/api/core');return invoke('restart_elevated')}
export async function quitDesktop(){const {invoke}=await import('@tauri-apps/api/core');return invoke('quit_app')}
export async function openSubscriptionFolder(){const {invoke}=await import('@tauri-apps/api/core');return invoke('open_subscription_folder')}
export async function closeDesktop(suspend=false,discard=false){const {invoke}=await import('@tauri-apps/api/core');return invoke<boolean>('close_desktop',{suspend,discard})}
export class ApiError extends Error {
  constructor(message:string,public status:number,public code:string,public retryable:boolean,public operationId?:string){super(message)}
}
export async function lifecycle<T>(path:string,body:unknown):Promise<T>{
  type Job={operation_id:string;phase:string;result?:T;error?:{message:string;code:string;retryable:boolean}}
  const deadline=Date.now()+90000
  let operationId:string|undefined
  async function bounded<R>(request:Promise<R>):Promise<R>{
    let timer:ReturnType<typeof setTimeout>|undefined
    try{
      return await Promise.race([request,new Promise<never>((_,reject)=>{
        timer=setTimeout(()=>reject(new ApiError('等待内核操作超时，请刷新运行状态',408,'OPERATION_TIMEOUT',true,operationId)),Math.max(0,deadline-Date.now()))
      })])
    }finally{clearTimeout(timer)}
  }
  let job:Job
  try{
    const value=await bounded(api<T|Job>(path+(window.ClashAndroid?'':'?background=true'),'POST',body))
    if(window.ClashAndroid||!value||typeof value!=='object'||!('operation_id' in value)||!('phase' in value))return value as T
    job=value as Job
    operationId=job.operation_id
    while(job.phase==='queued'||job.phase==='running'){
      await bounded(new Promise<void>(resolve=>setTimeout(resolve,250)))
      job=await bounded(api<Job>('/api/client/operations/'+operationId))
    }
  }catch(error){
    if(operationId&&path.endsWith('/apply')&&error instanceof ApiError&&error.code==='OPERATION_TIMEOUT'){
      void api('/api/client/operations/'+operationId,'DELETE').catch(()=>{})
    }
    throw error
  }
  if(job.phase==='succeeded')return job.result as T
  throw new ApiError(job.error?.message||'操作已取消',409,job.error?.code||'OPERATION_CANCELLED',job.error?.retryable??true,job.operation_id)
}
let pendingWrites=0
export function hasPendingWrites(){return pendingWrites>0}
export async function api<T>(path:string,method='GET',body?:unknown):Promise<T>{
  const writing=isDesktop&&method!=='GET'
  if(writing)pendingWrites++
  try{return await request<T>(path,method,body)}catch(error){throw normalizeApiError(error)}
  finally{if(writing)pendingWrites--}
}
export function normalizeApiError(error:unknown):ApiError{
  if(error instanceof ApiError)return error
  const message=typeof error==='string'?error:error&&typeof error==='object'&&'message' in error&&typeof error.message==='string'?error.message:''
  return new ApiError(message||'本机配置服务暂时无法连接',0,'TRANSPORT_ERROR',true)
}
async function request<T>(path:string,method:string,body?:unknown):Promise<T>{
  let status:number,data:any
  if(window.ClashAndroid){
    const result=await androidRequest(path,method,body)
    status=result.status;data=result.data
  }else if(isDesktop){
    const {invoke}=await import('@tauri-apps/api/core')
    const result=await invoke<{status:number;data:any}>('backend_request',{path,method,body:body??null})
    status=result.status;data=result.data
  }else{
    const response=await fetch(path,{method,headers:{'Content-Type':'application/json','X-Clash-Studio':'1'},body:body===undefined?undefined:JSON.stringify(body)})
    status=response.status;data=await response.json()
  }
  if(status>=400){const detail=data?.detail;throw new ApiError(data?.error?.message||(typeof detail==='string'?detail:detail?.errors?.join('；')||detail?.message||'输入格式无效或操作未完成'),status,data?.error?.code||'LEGACY_ERROR',data?.error?.retryable??false,data?.error?.operation_id)}
  return data
}
