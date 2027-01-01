<script setup lang="ts">
import {Sparkles,Play,Code2,Globe2,GitFork} from 'lucide-vue-next'
import {computed} from 'vue'
import {ChevronRight,Power,Settings2} from 'lucide-vue-next'
import {t} from './i18n'
import type {Runtime,RoutingMode} from './runtimeTypes'
import type {Summary} from './types'
const props=defineProps<{
  elapsed:string;runtime:Runtime; proxies:Record<string,{now?:string}>;
  current?:Summary; busy:string; ready:boolean; disabled:boolean; mode:string; status:string; label:string; needApply:boolean
  modules:{id:string;name:string;target:string;matches:unknown[]}[]; enabled:string[]
}>()
const emit=defineEmits<{target:[name:string];go:[page:'subscriptions'|'proxies'|'modules'|'connections'|'settings'];import:[];start:[];stop:[];mode:[mode:'system'|'tun'];route:[mode:RoutingMode];toggle:[id:string];elevate:[];proxy:[]}>()
const modes=[['rule','规则'],['global','全局'],['direct','直连']] as const
const stopping=computed(()=>props.runtime.running||props.busy==='apply')
const system=computed(()=>props.runtime.running?props.runtime.proxy.owned:props.mode==='system')
function size(n:number|null){return n==null?t('未知'):n>=1073741824?(n/1073741824).toFixed(2)+' GB':(n/1048576).toFixed(1)+' MB'}
</script>
<template>
<section class="overview44">
  <div class="metrics44">
    <div class="state44" :class="{connected:runtime.running}">
      <div class="phase17" :title="status">
        <strong><i :class="{live:runtime.running}"/>{{ !ready?t('读取中…'):runtime.running?t('运行中'):t('已停止') }}</strong>
        <small :title="runtime.running&&elapsed?t('本次客户端观测时长'):undefined">{{ runtime.running&&elapsed?elapsed:runtime.running?t(runtime.tun?.enabled?'TUN 模式':runtime.proxy.owned?'系统代理':'仅代理端口'):t('尚未启动') }}</small>
      </div>
      <slot/>
      <button v-if="!current" class="desk-btn import17" @click="emit('import')">{{t('导入订阅')}}</button>
      <button class="power44" :aria-label="stopping?t('停止内核'):label" :title="stopping?t('停止内核'):label" :disabled="stopping?!!busy&&busy!=='apply':!ready||disabled||!current||!!busy" @click="stopping?emit('stop'):emit('start')"><Power :size="27"/></button>
    </div>
    <div class="route44"><button @click="emit('go','settings')" :aria-label="t('设置')"><Settings2 :size="16"/></button><span>{{t('分流模式')}}</span><button v-for="[id,name] in modes" :aria-pressed="runtime.routing_mode===id" :disabled="!!busy||!ready||disabled" @click="emit('route',id)">{{t(name)}}</button></div>
    <button role="switch" class="switch44" :aria-checked="system" :disabled="!!busy||!ready||!runtime.proxy.supported||(!runtime.running&&system)" @click="runtime.running&&mode!=='tun'?emit('proxy'):emit('mode','system')">{{t('系统代理')}}<i/></button>
    <button role="switch" class="switch44" :aria-checked="mode==='tun'" :disabled="!!busy||!ready||!runtime.tun?.supported" @click="emit('mode',mode==='tun'?'system':'tun')">{{t('TUN 模式')}}<i/></button>
  </div>
  <div class="links44" v-if="(mode==='tun'&&!runtime.tun?.admin)||(needApply&&runtime.running)">
    <button v-if="mode==='tun'&&!runtime.tun?.admin" :disabled="!!busy" @click="emit('elevate')">{{t('申请权限')}}</button>
    <button class="desk-btn primary" v-if="needApply&&runtime.running" :disabled="!!busy||disabled||!current" @click="emit('start')">{{label}}</button>
  </div>
  <article class="desk-card paths44">
    <div class="section-head"><h2>{{t('分流')}} <small>{{enabled.length}} / {{modules.length}} {{t('已启用')}}</small></h2>
      <button class="desk-text-btn" @click="emit('go','modules')">{{t('管理分流')}}<ChevronRight :size="14"/></button>
    </div>
    <div v-for="(m,i) in modules" :key="m.id" class="branch17" :class="{inactive:!enabled.includes(m.id)}">
      <span class="symbol17"><component :is="[Sparkles,Play,Code2,GitFork][i%4]" :size="16"/></span>
      <button class="origin17" @click="emit('go','modules')"><b :title="m.name">{{m.name}}</b><small>{{m.matches.length}} {{t('条规则')}}</small></button>
      <i class="trace17"/>
      <button class="dest17" @click="emit('target',m.target)"><span :title="m.target">{{m.target}}</span><small v-if="proxies[m.target]?.now">{{proxies[m.target]?.now}}</small></button>
      <button role="switch" class="switch44" :aria-label="m.name" :aria-checked="enabled.includes(m.id)" :disabled="!!busy||!current" @click="emit('toggle',m.id)"><i/></button>
    </div>
    <button class="empty44" v-if="!modules.length" @click="emit('go','modules')">{{t('创建模块')}} <ChevronRight :size="15"/></button>
  </article>
  <article class="desk-card home-usage17">
    <div class="section-head"><h2>{{ t('订阅用量') }}</h2><button class="desk-text-btn" @click="emit('go','subscriptions')">{{ t('全部订阅') }}<ChevronRight :size="14"/></button></div>
    <button @click="current?emit('go','subscriptions'):emit('import')">
      <Globe2 :size="16"/><span>{{ current?.source_host||current?.title||t('导入订阅') }}</span>
      <span v-if="current?.usage">{{size(current.usage.used)}} / {{size(current.usage.total)}}
        <b v-if="current.usage.percent!=null">{{current.usage.percent.toFixed(1)}}%</b>
        <progress v-if="current.usage.percent!=null" :value="current.usage.percent" max="100"/>
      </span>
      <small v-else>{{t('未提供流量信息')}}</small>
    </button>
  </article>
</section>
</template>
