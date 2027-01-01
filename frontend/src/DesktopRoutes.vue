<script setup lang="ts">
import {computed,ref} from 'vue'
import {ArrowDown,ArrowUp,ArrowRight,Globe2,GitFork,Pencil,Sparkles,Play,Code2,Trash2} from 'lucide-vue-next'
import {t} from './i18n'
type Module={id:string;name:string;target:string;strict:boolean;matches:{kind:string;value:string}[]}
const props=defineProps<{
 advanced:boolean;modules:Module[];enabled:string[];fallback:string;proxies:Record<string,{now?:string}>;disabled:boolean;busy:boolean
}>()
const emit=defineEmits<{edit:[module:Module];delete:[id:string];toggle:[id:string];move:[id:string,offset:number];target:[name:string]}>()
const query=ref('')
const host=computed(()=>query.value.trim().toLowerCase().replace(/\.$/,''))
const valid=computed(()=>!!host.value&&host.value.length<=253&&host.value.split('.').every(s=>/^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/i.test(s)))
const hit=computed(()=>valid.value?props.modules.find(m=>props.enabled.includes(m.id)&&m.matches.some(rule=>{
 const value=rule.value.trim().toLowerCase().replace(/^\./,'').replace(/\.$/,'')
 return rule.kind==='DOMAIN'?host.value===value:rule.kind==='DOMAIN-SUFFIX'&&!!value&&(host.value===value||host.value.endsWith('.'+value))
})):undefined)
const target=computed(()=>hit.value?.target||props.fallback)
</script>
<template>
  <section class="studio-routes">
    <article class="desk-card" v-if="modules.length">
      <div v-for="(m,i) in modules" :key="m.id" class="branch17" :class="{inactive:!enabled.includes(m.id)}">
        <span class="symbol17"><component :is="[Sparkles,Play,Code2,GitFork][i%4]" :size="16"/></span>
        <button class="origin17" :title="m.matches.map(r=>r.kind+' · '+r.value).join('\n')" @click="emit('edit',m)">
          <b>{{m.name}}</b><small>{{m.matches.length}} {{t('条规则')}} · {{t(m.strict?'严格审查':'普通分流')}}</small>
        </button>
        <i class="trace17"/>
        <button class="dest17" :title="m.target" @click="emit('target',m.target)">{{m.target}}<small>{{proxies[m.target]?.now}}</small></button>
        <div class="route-actions17">
          <button :aria-label="t('编辑')+' '+m.name" @click="emit('edit',m)"><Pencil :size="15"/></button>
          <button :aria-label="t('上移模块')" :disabled="disabled||i===0||i>=enabled.length" @click="emit('move',m.id,-1)"><ArrowUp :size="15"/></button>
          <button v-if="advanced" :aria-label="t('下移模块')" :disabled="disabled||i>=enabled.length-1" @click="emit('move',m.id,1)"><ArrowDown :size="15"/></button>
          <button v-if="advanced" class="danger" :aria-label="t('删除模块')+' '+m.name" :disabled="busy" @click="emit('delete',m.id)"><Trash2 :size="15"/></button>
          <button class="switch44" role="switch" :aria-checked="enabled.includes(m.id)" :aria-label="m.name" :disabled="disabled" @click="emit('toggle',m.id)"><i/></button>
        </div>
      </div>
    </article>
    <h2>{{t('匹配预览')}}</h2>
    <div class="probe17">
      <label class="find17"><Globe2 :size="16"/><input v-model="query" type="search" :aria-label="t('测试匹配域名')" placeholder="example.com"/></label>
      <output v-if="valid"><span>{{hit?.name||t('未匹配')}}</span><ArrowRight :size="15"/><span>{{target?(proxies[target]?.now||target):t('保留源订阅默认规则')}}</span></output>
      <small v-else>{{t(query?'请输入不带协议和路径的域名':'仅预览已启用模块的域名规则')}}</small>
    </div>
  </section>
</template>
