<script setup lang="ts">
import { inactive } from './desktopIdle'
import { watch, computed, onMounted, onUnmounted, shallowRef, ref } from 'vue'
import { api } from './api'
import { t } from './i18n'
import type { MemorySample as Sample } from './memory-types'
import ResourceMemoryView from './ResourceMemoryView.vue'
const props=defineProps<{collapsed?:boolean}>()
const sample=shallowRef<Sample|null>(null),failed=ref(false)
const privateLabel=computed(()=>sample.value?.private_method==='private_commit_sum'?t('私有提交合计'):t('匿名驻留合计'))
const privateWorking=computed(()=>sample.value?.ram_method==='private_working_set_sum')
const pss=computed(()=>sample.value?.ram_method==='pss_sum'||sample.value?.method==='pss_sum')
const ramBytes=computed(()=>privateWorking.value?sample.value?.private_working_set_total_bytes:sample.value?.total_bytes)
const ramStatus=computed(()=>privateWorking.value?sample.value?.private_working_set_status:sample.value?.status)
const emit=defineEmits<{reading:[value:string]}>()
watch([ramBytes,ramStatus,failed],([bytes,status,error])=>{
 emit('reading',error||bytes==null?'—':(status==='partial'?'≈ ':'')+(bytes/1048576).toFixed(1)+' MiB')
},{immediate:true})
let disposed=false,pending=false,timer:ReturnType<typeof setTimeout>|undefined
async function read(){
  if(disposed||inactive()||pending)return
  pending=true
  try{const value=await api<Sample>('/api/client/resources/memory');if(!disposed){sample.value=value;failed.value=(value.ram_method==='private_working_set_sum'?value.private_working_set_status:value.status)==='unavailable'}}
  catch{if(!disposed){sample.value=null;failed.value=true}}
  finally{pending=false;clearTimeout(timer);if(!disposed&&!inactive())timer=setTimeout(read,props.collapsed?15000:5000)}
}
function resume(){clearTimeout(timer);if(!inactive())void read()}
watch(()=>props.collapsed,collapsed=>{
 clearTimeout(timer)
 if(!collapsed)void read()
 else if(!pending&&!inactive())timer=setTimeout(read,15000)
})
onMounted(()=>{void read();document.addEventListener('visibilitychange',resume);document.addEventListener('studio-visibility',resume)})
onUnmounted(()=>{disposed=true;clearTimeout(timer);document.removeEventListener('visibilitychange',resume);document.removeEventListener('studio-visibility',resume)})
</script>
<template><ResourceMemoryView v-if="!collapsed" :sample="sample" :failed="failed" :private-label="privateLabel" :private-working="privateWorking" :pss="pss" :ram-bytes="ramBytes" :ram-status="ramStatus" @retry="read"/></template>
