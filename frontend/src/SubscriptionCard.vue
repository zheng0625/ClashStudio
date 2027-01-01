<script setup lang="ts">
import {Globe2,FileCode2,Check,RefreshCw,Trash2} from 'lucide-vue-next'
import {t,message} from './i18n'
import type {Summary} from './types'
import SubscriptionUsage from './SubscriptionUsage.vue'
defineProps<{p:Summary;selected:string;busy:string;date:(value:string)=>string;compact?:boolean}>()
const emit=defineEmits<{choose:[id:string];refresh:[p:Summary];recover:[p:Summary,reset:boolean];delete:[p:Summary]}>()
function size(v:number|null){if(v==null)return t('未知');const unit=v>0?Math.min(4,Math.max(0,Math.floor(Math.log(v)/Math.log(1024)))):0;return (v/1024**unit).toFixed(unit?1:0)+' '+['B','KB','MB','GB','TB'][unit]}
</script>
<template>
  <article v-if="!compact" class="source17" :class="{using:p.id===selected}">
    <span class="symbol17"><FileCode2 v-if="p.source_type==='file'" :size="17"/><Globe2 v-else :size="17"/></span>
    <div class="source-info17">
      <b :title="p.title">{{p.title}}</b>
      <small :title="p.source_host">{{p.source_host||t(p.source_type==='file'?'本地文件':'演示')}}</small>
      <small :title="date(p.refreshed_at)">{{date(p.refreshed_at)}}</small>
    </div>
    <div class="source-usage17">
      <template v-if="p.usage">
        <span>{{size(p.usage.used)}} / {{size(p.usage.total)}} <b v-if="p.usage.percent!=null">{{p.usage.percent.toFixed(1)}}%</b></span>
        <progress v-if="p.usage.percent!=null" :value="p.usage.percent" max="100"/>
        <small>{{p.usage.total!=null&&p.usage.used>=p.usage.total?t('额度已用尽'):t('剩余')+' '+size(p.usage.remaining)}}</small>
      </template>
      <small v-else>{{t('未提供流量信息')}}</small>
    </div>
    <div class="source-actions17">
      <button class="desk-btn" :disabled="!!busy" @click="emit('choose',p.id)">{{t(p.id===selected?'使用中':'使用')}}</button>
      <button class="desk-icon-btn" :disabled="!!busy" :aria-label="t('刷新订阅')+' '+p.title" @click="emit('refresh',p)"><RefreshCw :size="15"/></button>
      <button class="desk-icon-btn danger" :disabled="!!busy" :aria-label="t('删除订阅')+' '+p.title" @click="emit('delete',p)"><Trash2 :size="15"/></button>
    </div>
    <div v-if="p.last_error" class="inline-note error">{{message(p.last_error)}}
      <div class="recovery-actions"><button class="desk-btn" :disabled="!!busy" @click="emit('recover',p,false)">{{ t('恢复上次可用配置') }}</button><button class="desk-btn" :disabled="!!busy" @click="emit('recover',p,true)">{{ t('清除历史编辑') }}</button></div>
    </div>
  </article>
<article v-else :class="['desk-card profile-card',{selected:p.id===selected}]"><div class="profile-top"><span class="profile-symbol"><FileCode2 :size="23"/></span><span class="small-badge">{{ p.source_type==='url'?t("远程订阅"):p.source_type==='demo'?t("演示"):t("本地文件") }}</span></div><h2 :title="p.title">{{ p.title }}</h2><p>{{ p.source_host }}</p><div class="profile-numbers"><span><b>{{ p.proxy_count }}</b>{{ t("节点") }}</span><span><b>{{ p.group_count }}</b>{{ t("策略组") }}</span><span><b>{{ p.rule_count }}</b>{{ t("规则") }}</span></div><SubscriptionUsage :usage="p.usage" :updated-at="p.refreshed_at" :compact="compact"/><small class="profile-updated" :title="date(p.refreshed_at)">{{ t("更新于 {0}", [compact?new Date(p.refreshed_at).toLocaleString(undefined,{month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit'}):date(p.refreshed_at)]) }}</small><div v-if="p.last_error" class="inline-note error">{{ message(p.last_error) }}<div v-if="!compact" class="recovery-actions"><button class="desk-btn" :disabled="!!busy" @click="emit('recover',p,false)">{{ t('恢复上次可用配置') }}</button><button class="desk-btn" :disabled="!!busy" @click="emit('recover',p,true)">{{ t('清除历史编辑') }}</button></div></div><div class="profile-actions"><button class="desk-btn" :disabled="!!busy" @click="emit('choose',p.id)"><Check v-if="p.id===selected" :size="14"/>{{ p.id===selected?t("当前方案"):t("选择配置") }}</button><button class="desk-icon-btn" :title="t('刷新订阅')" :disabled="!!busy" @click="emit('refresh',p)"><RefreshCw :size="16"/></button><button class="desk-icon-btn danger" :title="t('删除订阅')" :disabled="!!busy" @click="emit('delete',p)"><Trash2 :size="16"/></button></div></article></template>
