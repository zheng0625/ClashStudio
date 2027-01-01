import {api} from './api'
import type {Summary, Subscription, History} from './types'
import {t} from './i18n'

export function useSubscriptionActions(
  android:()=>boolean, load:()=>Promise<void>, notify:(s:string,error?:boolean)=>void,
  perform:(key:string,action:()=>Promise<void>)=>Promise<void>, confirm:(question:string)=>Promise<boolean>
){
  async function update(profile:Summary,request:()=>Promise<Subscription>){
    await perform('refresh',async()=>{
      let result:Subscription
      try {result=await request()}
      catch(error){
        // The backend increments revision even when it only records a failed refresh.
        try{await load()}catch{ /* preserve the original error */ }
        throw error
      }
      await load()
      notify(result.last_error||t('订阅已更新，请检查预览后应用'),!!result.last_error)
    })
  }
  function refreshSource(profile:Summary,yaml?:string){
    return update(profile,()=>api('/api/subscriptions/'+profile.id+'/refresh','POST',{
      revision:profile.revision,...(yaml===undefined?{}:{yaml})
    }))
  }
  async function refreshProfile(profile:Summary){
    if(profile.source_type!=='file')return refreshSource(profile)
    if(android()){notify(t('本地文件请重新导入更新。'));return}
    const input=document.createElement('input')
    input.type='file'
    input.accept='.yaml,.yml,text/yaml'
    input.onchange=async()=>{
      const file=input.files?.[0]
      if(!file)return
      if(file.size>8*1024*1024){notify(t('文件不能超过 8 MB'),true);return}
      try{await refreshSource(profile,await file.text())}
      catch(error){notify((error as Error).message,true)}
    }
    input.click()
  }
  async function recover(profile:Summary,reset:boolean){
    const base='/api/subscriptions/'+profile.id
    const question=reset?'清除此订阅的历史编辑并重新校验当前来源？分流模块不受影响。':'恢复最近一次成功发布的订阅快照？当前来源和历史编辑将被该快照替换。'
    if(!await confirm(t(question)))return
    await update(profile,async()=>{
      if(reset)return api<Subscription>(base+'/edits','PUT',{revision:profile.revision,edits:{
        proxy_renames:{},excluded_proxies:[],group_overrides:{},deleted_groups:[],new_groups:[],
        removed_rules:[],added_rules:[],rule_order:[],ai_routing:null
      }})
      const [snapshot]=await api<History[]>(base+'/history')
      if(!snapshot)throw new Error(t('没有可用快照，请重新刷新订阅'))
      return api<Subscription>(base+'/history/'+snapshot.id+'/restore','POST',{revision:profile.revision})
    })
  }
  return {refreshProfile,recover}
}
