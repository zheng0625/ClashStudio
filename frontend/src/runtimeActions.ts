import type {Ref} from 'vue'
import {lifecycle} from './api'
import {t} from './i18n'
import type {Runtime,Preview} from './runtimeTypes'

type Context = {
  runtime:Ref<Runtime>
  runtimeReady:Ref<boolean>
  editorDirty:Ref<boolean>
  selected:Ref<string>
  mixedPort:Ref<number>
  applyFailed:Ref<boolean>
  tunStack:Ref<string>
  effectiveProxyMode:Readonly<Ref<string>>
  needsApply:Readonly<Ref<boolean>>
  runtimeError:Ref<string>
  actualMode:Readonly<Ref<string>>
  isAndroid:Readonly<Ref<boolean>>
  perform:(name:string,fn:()=>Promise<void>)=>Promise<void>
  notify:(text:string,error?:boolean)=>void
  poll:()=>Promise<void>
  refreshPreview:()=>Promise<Preview|undefined>
  syncMode:()=>void
}

export function useRuntimeActions(c:Context){
  let generation=0
  async function apply(){
    if(!c.runtimeReady.value){c.notify(t('请等待运行状态读取完成'),true);return}
    await c.perform('apply',async()=>{
      const ticket=++generation
      const id=c.selected.value
      c.applyFailed.value=false
      try {
        if(c.editorDirty.value)throw new Error(t('有未保存的修改'))
        const preview=await c.refreshPreview()
        if(ticket!==generation||id!==c.selected.value)return
        if(!preview||preview.errors.length)throw new Error(preview?.errors.join('；')||t('请先选择订阅'))
        if(preview.published_conflict)throw new Error(t('请在订阅页处理更新冲突'))
        const mode=c.effectiveProxyMode.value
        const state=await lifecycle<Runtime>('/api/client/runtime/apply',{
          profile_id:id,profile_revision:preview.profile_revision,workspace_revision:preview.workspace_revision,
          mixed_port:c.mixedPort.value,tun:mode==='tun',tun_stack:c.tunStack.value,proxy_mode:mode
        })
        if(ticket!==generation)return
        c.runtime.value=state
        if(!state.running||state.active?.profile_id!==id||state.active.revision!==preview.profile_revision||
           state.active.workspace_revision!==preview.workspace_revision)throw new Error(t('后端尚未确认配置生效，请刷新状态后重试'))
        localStorage.setItem('clash-desk-port',String(c.mixedPort.value))
        c.syncMode()
        await c.poll()
        if(ticket!==generation)return
        if(c.runtimeError.value)throw new Error(c.runtimeError.value)
        if(!c.runtime.value.running||c.needsApply.value)throw new Error(t('后端尚未确认配置生效，请刷新状态后重试'))
        c.notify(t('配置已应用，当前使用')+c.actualMode.value)
      } catch(error) {
        if(ticket!==generation)return
        c.applyFailed.value=true
        await c.poll()
        throw error
      }
    })
  }
  async function stop(){
    await c.perform('stop',async()=>{
      ++generation
      c.applyFailed.value=false
      try {
        c.runtime.value=await lifecycle<Runtime>('/api/client/runtime/stop',{})
        await c.poll()
        if(c.runtimeError.value||c.runtime.value.running)throw new Error(c.runtimeError.value||t('运行状态待确认'))
        c.notify(c.isAndroid.value?t('内核已停止'):t('内核已停止，已尝试恢复系统代理'))
      } catch(error){await c.poll();throw error}
    })
  }
  return {apply,stop}
}
