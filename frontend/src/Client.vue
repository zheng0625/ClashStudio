<script setup lang="ts">
import { inactive } from './desktopIdle'
import {House,ScrollText,Monitor,Radio,Cpu,Copy,Ellipsis,FileText} from 'lucide-vue-next'
import {readClientContext,type PlatformInfo} from './clientBootstrap'
import {createActionRunner} from './actionRunner'
import {positionNotices} from './noticeLayout'
import DesktopRoutes from './DesktopRoutes.vue'
import DesktopHome from './DesktopHome.vue'
import type {Runtime,Preview,RoutingMode} from './runtimeTypes'
import {useRuntimeActions} from './runtimeActions'
import {useSubscriptionActions} from './subscriptionActions'
import {catalogFresh,createRequestGate} from './requestState'
import { t, message, locale } from './i18n'

import { computed, defineAsyncComponent, h, nextTick, onMounted, onUnmounted, ref, shallowRef, shallowReactive, watch } from 'vue'
import { Activity, ArrowDownLeft, ArrowRight, ArrowUpRight, Box, Check, ChevronDown, ChevronRight, CircleHelp, Download, ExternalLink, FileCode2, FolderOpen, GitBranch, Globe2, Layers3, Loader2, Network, Plus, Power, RefreshCw, Search, Settings2, ShieldCheck, SlidersHorizontal, Trash2, Minus, Square, X } from 'lucide-vue-next'
import type { Summary, Subscription } from './types'
import NetworkDashboard from './NetworkDashboard.vue'
import KernelControl from './KernelControl.vue'
import ResourceMemory from './ResourceMemory.vue'
import OverviewSelection from './OverviewSelection.vue'
import EnabledModulesCard from './EnabledModulesCard.vue'
import CurrentConfigCard from './CurrentConfigCard.vue'
import SubscriptionCard from './SubscriptionCard.vue'
import GlassSelect from './GlassSelect.vue'
import AndroidSelectMenu from './AndroidSelectMenu.vue'
import AppDialog from './AppDialog.vue'
import LanguageSettings from './LanguageSettings.vue'
import { confirmDialog } from './confirm'
import { api, isDesktop, quitDesktop, closeDesktop, hasPendingWrites, openSubscriptionFolder } from './api'
import { saveTextFile } from './android'

const loadingComponent={setup:()=>()=>h('div',{class:'desk-card settings-loading',role:'status'},t('正在加载界面…'))}
const errorComponent={setup:()=>()=>h('div',{class:'desk-alert error',role:'alert'},t('页面加载失败，请重新打开软件。'))}
const deferred={loadingComponent,errorComponent,delay:120,timeout:15_000}
const AndroidRouting=defineAsyncComponent({...deferred,loader:()=>import('./AndroidRouting.vue')})
const AndroidPermissions=defineAsyncComponent({...deferred,loader:()=>import('./AndroidPermissions.vue')})
const ProxyPanel=defineAsyncComponent({...deferred,loader:()=>import('./ProxyPanel.vue')})
const ClientSettings=defineAsyncComponent({...deferred,loader:()=>import('./ClientSettings.vue')})
const ProxyPortSettings=defineAsyncComponent({...deferred,loader:()=>import('./ProxyPortSettings.vue')})
const ConnectionPanel=defineAsyncComponent({...deferred,loader:()=>import('./ConnectionPanel.vue')})
const RuntimeLogPanel=defineAsyncComponent({...deferred,loader:()=>import('./RuntimeLogPanel.vue')})

type Page = 'home'|'subscriptions'|'modules'|'proxies'|'connections'|'routing'|'settings'

type Match = {kind:string;value:string}
type Module = {id:string;name:string;target:string;strict:boolean;matches:Match[]}
type Plan = {module_ids:string[];default_target:string}
type Workspace = {revision:number;modules:Module[];plans:Record<string,Plan>}


type LiveProxy = {name:string;type:string;all?:string[];now?:string;history?:{delay:number}[]}
type Connection = {id:string;metadata:{host?:string;destinationIP?:string;destinationPort?:string;process?:string;processPath?:string;network?:string};rule:string;rulePayload?:string;chains:string[];upload:number;download:number}
const platform=ref<PlatformInfo>({os:'',arch:''})
const validationBuild=computed(()=>platform.value.capabilities?.validation===true)
const nativeInsets=computed(()=>validationBuild.value||platform.value.capabilities?.native_insets===true)
const nativeCoreUnavailable=computed(()=>platform.value.capabilities?.core===false)
const nativeDevelopment=computed(()=>platform.value.capabilities?.development===true)
const hasModules=computed(()=>platform.value.capabilities?.modules!==false)
const isAndroid=computed(()=>platform.value.os==='android'||/Android/i.test(navigator.userAgent))
// The backend platform identity (or the UI workshop mock) completes the tier
// decision that mobile-tier.ts started from the user agent alone.
if(!isDesktop)watch(isAndroid,value=>{void import('./mobile-tier').then(m=>m.setMobilePlatformAndroid(value))},{immediate:true})
const supportsTun=computed(()=>!isAndroid.value&&!!runtime.value.tun?.supported)
const supportsSystemProxy=computed(()=>!isAndroid.value&&runtime.value.proxy.supported)
const effectiveProxyMode=computed(()=>isAndroid.value&&!nativeCoreUnavailable.value?'vpn':supportsTun.value&&proxyMode.value==='tun'?'tun':supportsSystemProxy.value?'system':'manual')
const appLabels=ref<Record<string,string>>({})
function processLabel(value:string|undefined){return value&&appLabels.value[value]?appLabels.value[value]+' ('+value+')':value||''}
const platformLabel=computed(()=>({windows:'Windows',linux:'Linux',macos:'macOS',android:'Android'}[platform.value.os]||'')+' '+platform.value.arch)
const brandIcon=new URL('./assets/brand.svg',import.meta.url).href
const nav = computed(() => [
  {id:'home' as Page,label:t(isAndroid.value?'概览':'首页'),icon:House}, {id:'subscriptions' as Page,label:t("订阅"),icon:FolderOpen},
  {id:'routing' as Page,label:t('精确分流'),icon:GitBranch}, {id:'modules' as Page,label:t(isAndroid.value?"模块分流":"分流"),icon:GitBranch}, {id:'proxies' as Page,label:t("代理"),icon:Globe2},
  {id:'connections' as Page,label:t("连接"),icon:Activity},
  {id:'settings' as Page,label:t(isAndroid.value?'设置与日志':'设置'),icon:SlidersHorizontal},
].sort((a,b)=>{
  const order=['home','proxies','subscriptions','modules','connections','settings']
  return isAndroid.value?0:order.indexOf(a.id)-order.indexOf(b.id)
}).filter(item=>(item.id!=='modules'||hasModules.value)&&(item.id!=='routing'||isAndroid.value)))
// The WebView renderer or the whole process can be reclaimed while backgrounded; the native
// host reloads with ?resume=1 only when the task is being recollected (saved instance state),
// so a deliberate close (task swiped away, reboot) still starts on the overview page.
function restorePage():Page{try{
  if(new URLSearchParams(location.search).get('resume')!=='1')return 'home'
  const saved=localStorage.getItem('clash-page') as Page|null
  return saved&&['home','subscriptions','modules','proxies','connections','routing','settings'].includes(saved)?saved:'home'
}catch{return 'home'}}
const page=ref<Page>(restorePage()), profiles=ref<Summary[]>([]), selected=ref(localStorage.getItem('clash-desk-profile')||'')
const diagnosticOrigin=ref<Page>('home')
watch(page,value=>{try{localStorage.setItem('clash-page',value)}catch{}},{immediate:true})
const mobileNav = computed(() => (isAndroid.value?['home','proxies','subscriptions','routing','settings']:['home','proxies','subscriptions','connections','settings']).map(id => {const item=nav.value.find(item => item.id === id)!;return id==='routing'?{...item,label:t('分流')}:item}))
const mobileTools = computed(() => nav.value.filter(item => item.id==='modules'))
const mobileSection = computed(() => (page.value==='modules'||(isAndroid.value&&page.value==='connections')) ? 'settings' : page.value)
const mobileNavIndex = computed(() => Math.max(0, mobileNav.value.findIndex(item => item.id === mobileSection.value)))
// Page transitions: the stage is one stable wrapper, so v-if pages keep their
// exact mount/unmount behaviour and only real navigation restarts the class;
// rapid taps retrigger the same animation instead of stacking layers.
const pageStage=ref<HTMLElement|null>(null)
const pageOrder=(value:Page)=>{const mapped=value==='modules'||(isAndroid.value&&value==='connections')?'settings':value;const ids= isAndroid.value?mobileNav.value.map(item=>item.id):nav.value.map(item=>item.id);const index=ids.indexOf(mapped);return index<0?ids.length:index}
watch(page,(next,previous)=>{
  if(!previous||previous===next)return
  const stage=pageStage.value
  if(!stage)return
  stage.classList.remove('page-enter-forward','page-enter-backward')
  void stage.offsetWidth
  stage.classList.add(pageOrder(next)>=pageOrder(previous)?'page-enter-forward':'page-enter-backward')
})
const editorDirty=ref(false), tunDesired=ref(false), tunStack=ref('mixed')
const showTunOptions=ref(false)
const extraTools=ref(false),yamlOpen=ref(false),totalReading=ref('—'),sessionTime=ref('')
watch(page,()=>{extraTools.value=false;yamlOpen.value=false})
const memoryReading=ref('—'), outletReading=ref('—'), showResources=ref(false)
const proxyView=ref({search:'',availableOnly:false,sort:'original',view:isAndroid.value?'cards':'compact',benchmarkOpen:false,endpoint:'cloudflare'})
const routingView=ref({query:'',kindFilter:'',stateFilter:'',page:0,pageSize:5})
const settingsSearch=ref('')
const logView=ref({query:'',level:'all',hidden:[] as string[]})
const scrollPositions=new Map<string,number>()
let pendingScroll:{key:string;top:number}|null=null
const scrollKey=(value:Page)=>value==='settings'?'settings:'+settingsTab.value:['proxies','routing','modules'].includes(value)?value+':'+selected.value:value
function cancelScrollRestore(){pendingScroll=null}
async function restoreScroll(){await nextTick();if(!pendingScroll||pendingScroll.key!==scrollKey(page.value))return;const container=document.querySelector<HTMLElement>('.desk-content');if(!container)return;container.scrollTop=pendingScroll.top;if(Math.abs(container.scrollTop-pendingScroll.top)<2)pendingScroll=null}
watch(selected,()=>{proxyView.value={search:'',availableOnly:false,sort:'original',view:isAndroid.value?'cards':'compact',benchmarkOpen:false,endpoint:'cloudflare'};routingView.value={query:'',kindFilter:'',stateFilter:'',page:0,pageSize:5};scrollPositions.delete(scrollKey('proxies'));scrollPositions.delete(scrollKey('routing'));if(['proxies','routing','modules'].includes(page.value)){pendingScroll={key:scrollKey(page.value),top:0};void restoreScroll()}})
const routingPanel=ref<InstanceType<typeof AndroidRouting>|null>(null)
const proxyMode=ref<'system'|'tun'>(localStorage.getItem('clash-desk-mode')==='tun'?'tun':'system')
const networkSettingsDirty=ref(false),portSettingsDirty=ref(false)
watch([networkSettingsDirty,portSettingsDirty],()=>{if(page.value==='settings')editorDirty.value=networkSettingsDirty.value||portSettingsDirty.value},{flush:'sync'})
watch(page,()=>{networkSettingsDirty.value=false;portSettingsDirty.value=false},{flush:'sync'})
const closing=ref(false),settingsTab=ref<'general'|'logs'>('general')
async function selectSettingsTab(next:'general'|'logs'){if(settingsTab.value===next)return;const container=document.querySelector<HTMLElement>('.desk-content');if(container)scrollPositions.set(scrollKey('settings'),container.scrollTop);settingsTab.value=next;pendingScroll={key:scrollKey('settings'),top:scrollPositions.get(scrollKey('settings'))||0};await restoreScroll()}
const liveSpeed=ref<{upload:number|null;download:number|null;running:boolean}>({upload:null,download:null,running:false})
const targetNames=shallowRef<string[]>([]), workspace=ref<Workspace>({revision:1,modules:[],plans:{}}), preview=shallowRef<Preview|null>(null)
const runtimeReady=ref(false)
const runtime=ref<Runtime>({running:false,installed:false,active:null,proxy:{supported:true,owned:false},events:[]})
// Wholesale-replaced, read-only list: shallow reactivity avoids proxying every
// connection object when filters scan thousands of rows.
const connectionsPaused=ref(false)
const connections=shallowRef<Connection[]>([]), connectionSampledAt=ref(0)
type ProxyCatalog={proxies:Record<string,LiveProxy>;key:string;live:boolean;has_providers:boolean;profile_revision:number;workspace_revision:number}
const proxyCatalog=shallowRef<ProxyCatalog>({proxies:{},key:'',live:false,has_providers:false,profile_revision:0,workspace_revision:0})
let selectionEpoch=0
const pendingSelections=ref<Record<string,string>>({})
const selectionQueues=new Map<string,{desired:string;confirmed:string|undefined}>()
watch(selected,id=>{pendingSelections.value=Object.fromEntries([...selectionQueues].filter(([key])=>key.startsWith(id+'\n')).map(([key,value])=>[key.slice(id.length+1),value.desired]))})
const catalogLoads=new Map<string,Promise<void>>()
const catalogError=ref(''),catalogLoading=ref(false)
const previewGate=createRequestGate(),loadGate=createRequestGate()
const egressVersion=()=>(runtime.value as {egress_version?:number}).egress_version
let catalogAt=0,catalogEgress:number|undefined=-1
function needsCatalog(view:Page){return ['home','proxies','modules','connections'].includes(view)}
async function loadCatalog(force=false){
  const id=selected.value,epoch=selectionEpoch,generation=runtimeEpoch,profileGeneration=profileSeq;if(!id)return
  if(!force&&catalogFresh(proxyCatalog.value,profiles.value.find(p=>p.id===id)?.revision,workspace.value.revision,Date.now()-catalogAt,catalogEgress===egressVersion()))return
  const key=id+'\n'+epoch+'\n'+generation+'\n'+profileGeneration,existing=catalogLoads.get(key);if(existing)return existing
  catalogLoading.value=true;catalogError.value=''
  const task=(async()=>{
    const value=await api<ProxyCatalog>(`/api/client/proxy-catalog?profile_id=${encodeURIComponent(id)}${isDesktop?'&view=desktop':''}`)
    if(id===selected.value&&profileGeneration===profileSeq&&epoch===selectionEpoch&&generation===runtimeEpoch&&(!isDesktop||needsCatalog(page.value))){
      for(const [group,name] of Object.entries(pendingSelections.value)){if(value.proxies[group])value.proxies[group]!.now=name}
      for(const [name,proxy] of Object.entries(value.proxies)){
        if(proxy.all)value.proxies[name]=shallowReactive(proxy)
      }
      proxyCatalog.value=value;catalogAt=Date.now();catalogEgress=egressVersion();void restoreScroll()
    }
  })()
  catalogLoads.set(key,task)
  try{await task}catch(error){if(id===selected.value&&profileGeneration===profileSeq)catalogError.value=message((error as Error).message)}finally{catalogLoads.delete(key);catalogLoading.value=catalogLoads.size>0}
}
const busy=ref(''), notice=ref(''), noticeError=ref(false), loadError=ref(''), runtimeError=ref(''), mixedPort=ref(Number(localStorage.getItem('clash-desk-port'))||17890)
const importOpen=ref(false), importType=ref<'url'|'file'|'qr'>('url'), qrBusy=ref(false), importName=ref(''), importUrl=ref(''), importYaml=ref(''), importError=ref('')
const moduleOpen=ref(false), moduleError=ref(''), moduleDraft=ref<Module>({id:'',name:'',target:'',strict:true,matches:[{kind:'DOMAIN-SUFFIX',value:''}]})
const moduleBaseline=ref('')
const moduleDirty=computed(()=>JSON.stringify(moduleDraft.value)!==moduleBaseline.value)
const importDirty=computed(()=>!!(importName.value.trim()||importUrl.value.trim()||importYaml.value.trim()))
function resetImport(){importName.value='';importUrl.value='';importYaml.value='';importError.value='';importType.value='url'}
let timer:ReturnType<typeof setInterval>|undefined, toastTimer:ReturnType<typeof setTimeout>|undefined, pollTask:Promise<void>|undefined, profileSeq=0, runtimeEpoch=0, disposed=false
let pollView:Page=page.value,pollEpoch=0,pageEpoch=0
let unlistenClose:(()=>void)|undefined
let unlistenTray:(()=>void)|undefined
let unlistenTrayUpdated:(()=>void)|undefined, unlistenTrayError:(()=>void)|undefined
let trayContextReady=false
let dockObserver:ResizeObserver|undefined


function androidBack(event:Event){
  if(event.defaultPrevented)return
  const cancel=document.querySelector<HTMLButtonElement>('.confirm-dialog .modal-actions button')
  if(cancel){event.preventDefault();cancel.click();return}
  const selectMenu=document.querySelector<HTMLDialogElement>('dialog.android-select-menu[open]')
  if(selectMenu){event.preventDefault();selectMenu.dispatchEvent(new Event('cancel',{cancelable:true}));return}
  const dialog=document.querySelector<HTMLDialogElement>('dialog[open]')
  if(dialog){event.preventDefault();if(dialog.dispatchEvent(new Event('cancel',{cancelable:true})))dialog.close();return}
  if(isAndroid.value&&page.value==='proxies'&&proxyView.value.benchmarkOpen){event.preventDefault();proxyView.value={...proxyView.value,benchmarkOpen:false};return}
  if(isAndroid.value&&page.value==='connections'){event.preventDefault();void go(diagnosticOrigin.value);return}
  if(page.value!=='home'){event.preventDefault();void go('home')}
}
onMounted(()=>{
  if(window.ClashAndroid)api<{package:string;label:string}[]>('/api/android/apps').then(apps=>{appLabels.value=Object.fromEntries(apps.map(app=>[app.package,app.label]))}).catch(()=>{})
  window.addEventListener('clash-android-back',androidBack)
  const dock=document.querySelector<HTMLElement>('.liquid-dock-shell')
  dockObserver=new ResizeObserver(positionNotices);if(dock)dockObserver.observe(dock);const mobile=document.querySelector<HTMLElement>('.mobile-navigation');if(mobile)dockObserver.observe(mobile)
  window.addEventListener('resize',positionNotices);positionNotices()
})
onUnmounted(()=>{dockObserver?.disconnect();window.removeEventListener('resize',positionNotices);window.removeEventListener('clash-android-back',androidBack)})
async function syncTrayContext(){if(!trayContextReady)return;await api('/api/client/tray/context','PUT',{profile_id:selected.value,proxy_mode:proxyMode.value,tun_stack:tunStack.value,mixed_port:mixedPort.value})}
const clone=<T,>(value:T):T=>JSON.parse(JSON.stringify(value))
const current=computed(()=>profiles.value.find(p=>p.id===selected.value))
const plan=computed<Plan>(()=>workspace.value.plans[selected.value]||{module_ids:[],default_target:''})
const activeModules=computed(()=>plan.value.module_ids.map(id=>workspace.value.modules.find(m=>m.id===id)).filter((m):m is Module=>!!m))
const targets=computed(()=>['DIRECT','REJECT',...targetNames.value])
function names(config:Preview['config']){
 return [...(config['proxy-groups']||[]),...(config.proxies||[])].map(item=>item.name as string)
}
function requestPreview(id:string){
 const view=page.value==='modules'?'desktop':'checks'
 return api<Preview>('/api/client/preview/'+id+(isDesktop?'?view='+view:''))
}
function keepPreview(result:Preview,requestedPage:Page){
 if(!isDesktop){preview.value=result;return}
 if(requestedPage!==page.value)return
 if(page.value==='modules'){
  targetNames.value=names(result.config)
  preview.value={...result,config:{rule_count:result.config.rule_count??result.config.rules?.length??0}}
 }else if(page.value==='proxies'){
  preview.value={...result,yaml:'',config:{},module_rules:[]}
 }
}

const modulePage=ref(0)
const modulePageCount=computed(()=>Math.max(1,Math.ceil(activeModules.value.length/3)))
const visibleModules=computed(()=>activeModules.value.slice(modulePage.value*3,modulePage.value*3+3))
watch(selected,()=>modulePage.value=0)
watch(modulePageCount,count=>modulePage.value=Math.min(modulePage.value,count-1))
const needsApply=computed(()=>!!runtime.value.running&&!!runtime.value.active&&(runtime.value.active.profile_id!==selected.value||runtime.value.active.revision!==current.value?.revision||runtime.value.active.workspace_revision!==workspace.value.revision))
const applyFailed=ref(false)
watch(selected,()=>applyFailed.value=false)
const configStatus=computed(()=>runtimeError.value?t('运行状态待确认'):!runtimeReady.value?t('正在读取运行状态…'):busy.value==='apply'?t('正在应用…'):applyFailed.value?t('应用失败，可重试'):editorDirty.value?(page.value==='settings'?t('有未保存的网络设置'):t('有未保存的修改')):!runtime.value.running?t('尚未启动'):!runtime.value.active?t('运行配置待确认'):needsApply.value?t('有变更待应用'):t('当前方案已应用'))
const applyLabel=computed(()=>!runtimeReady.value?t('读取中…'):busy.value==='apply'?t('正在应用…'):applyFailed.value?t('重试应用'):!runtime.value.running?(isAndroid.value?t('连接 VPN'):t('启动')):needsApply.value?t('应用变更'):t('重新应用'))
const title=computed(()=>nav.value.find(n=>n.id===page.value)?.label||t("概览"))
const actualMode=computed(()=>!runtime.value.running?t("未接管"):runtime.value.vpn?.enabled?'Android VPN':supportsTun.value&&runtime.value.tun?.enabled?'TUN':supportsSystemProxy.value&&runtime.value.proxy.owned?t("系统代理"):t("仅代理端口"))
const pageSummary=computed(()=>{
  switch(page.value){
    case 'proxies':
      return current.value?[t('{0} 个策略组',[current.value.group_count]),t('{0} 个节点',[current.value.proxy_count])].join(' · '):t('先导入订阅')
    case 'subscriptions':
      return [t('{0} 份订阅',[profiles.value.length]),t('{0} 个节点',[profiles.value.reduce((sum,p)=>sum+p.proxy_count,0)])].join(' · ')
    case 'modules':
      return t('当前方案启用 {0} 个',[activeModules.value.length])
    case 'connections':
      return runtimeError.value?t('运行状态待确认'):runtime.value.running?t('{0} 个连接',[connections.value.length])+' · '+actualMode.value:t('尚未启动')
    case 'settings':
      return 'Mihomo · '+(runtimeReady.value&&!runtimeError.value?actualMode.value:t('运行状态待确认'))
    default:return ''
  }
})
function rememberMode(mode:'system'|'tun',sync=true){proxyMode.value=mode;tunDesired.value=mode==='tun';localStorage.setItem('clash-desk-mode',mode);if(sync)void syncTrayContext().catch(e=>notify(e.message,true))}
async function selectMode(mode:'system'|'tun'){
  if(busy.value)return
  if(mode==='tun'&&!supportsTun.value)return
  if(!runtime.value.running){rememberMode(mode);return}
  await perform('mode',async()=>{runtime.value=await api<Runtime>('/api/client/runtime/mode','PUT',{mode:mode==='system'&&!supportsSystemProxy.value?'manual':mode,stack:tunStack.value});rememberMode(mode);await poll();notify(t("已切换为")+(mode==='tun'?t("TUN 接管"):t("系统代理")))})
}
async function selectRoutingMode(mode:RoutingMode){await perform('routing-mode',async()=>{runtime.value=await api<Runtime>('/api/client/runtime/routing-mode','PUT',{mode})})}
function bytes(n:number){if(!n)return '0 B';const i=Math.max(0,Math.min(Math.floor(Math.log(n)/Math.log(1024)),3));return `${(n/1024**i).toFixed(i?1:0)} ${['B','KB','MB','GB'][i]}`}
function date(s:string){return new Date(s).toLocaleString(locale.value,{month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit'})}
function notify(message:string,error=false){notice.value=message;noticeError.value=error;clearTimeout(toastTimer);toastTimer=setTimeout(()=>notice.value='',6500)}
const perform=createActionRunner(busy,()=>{++runtimeEpoch},error=>notify(error,true))
async function refreshPreview(){
  const id=selected.value,latest=previewGate.next()
  if(!id)return
  const requestedPage=page.value
  const result=await requestPreview(id)
  if(!latest()||selected.value!==id)return
  keepPreview(result,requestedPage)
  return result
}
async function choose(id:string,fromLoad=false){
  if(!fromLoad&&busy.value)return
  if(id===selected.value&&editorDirty.value&&['settings','routing'].includes(page.value))return
  if(editorDirty.value&&!await confirmDialog(t("修改尚未保存，是否丢弃并离开？")))return
  editorDirty.value=false
  if(selected.value!==id)proxyCatalog.value={proxies:{},key:'',live:false,has_providers:false,profile_revision:0,workspace_revision:0}
  const latest=previewGate.next()
  const seq=++profileSeq;selected.value=id;targetNames.value=[];preview.value=null;localStorage.setItem('clash-desk-profile',id);localStorage.setItem('clash-studio-selected',id)
  if(!id){loadError.value='';await syncTrayContext();return}
  try{
    // Native previews use the published profile, with just the target names for the editor.
    // The older mobile API still supplies its targets via the subscription detail.
    if(isDesktop){
      if(page.value==='modules'||page.value==='proxies'){
        const requestedPage=page.value
        const result=await requestPreview(id)
        if(seq===profileSeq&&latest())keepPreview(result,requestedPage)
      }
    }else{
      const [d,p]=await Promise.all([api<Subscription>('/api/subscriptions/'+id),requestPreview(id)])
      if(seq===profileSeq){targetNames.value=names(d.preview.config);if(latest())keepPreview(p,page.value)}
    }
    if(seq!==profileSeq)return
    loadError.value=''
    if(page.value==='proxies'||page.value==='home'||(isDesktop&&['modules','connections'].includes(page.value)))await loadCatalog()
    await syncTrayContext()
  }catch(e){if(seq===profileSeq)loadError.value=(e as Error).message}
}
function readSummaries(){
  return Promise.all([api<Summary[]>('/api/subscriptions'),api<Workspace>('/api/client/workspace')])
}
let navigationRead:ReturnType<typeof readSummaries>|undefined
async function load(navigation=false){
  const latest=loadGate.next()
  // Only share simultaneous navigation reads. Mutations and explicit refreshes always read anew.
  const request=navigation&&isDesktop?(navigationRead??=readSummaries()):readSummaries()
  if(!navigation)navigationRead=undefined
  const [subs,state]=await request.finally(()=>{if(navigationRead===request)navigationRead=undefined})
  if(!latest())return
  profiles.value=subs;workspace.value=state
  const id=subs.find(p=>p.id===selected.value)?.id||subs[0]?.id||'';await choose(id,true);void restoreScroll()
}
async function poll(){
  if(disposed)return
  if(pollTask){await pollTask;if(pollView!==page.value||pollEpoch!==runtimeEpoch)return poll();return}
  pollView=page.value;pollEpoch=runtimeEpoch
  pollTask=pollOnce()
  try{await pollTask}finally{pollTask=undefined}
}
async function pollOnce(){
  const epoch=runtimeEpoch,view=page.value,visit=pageEpoch
  const current=()=>!disposed&&epoch===runtimeEpoch
  try{
    const state=await api<Runtime>('/api/client/runtime');if(!current())return
    runtime.value=state;runtimeReady.value=true
    if(state.running){
      if(state.tun?.enabled||state.proxy.owned)rememberMode(state.tun?.enabled?'tun':'system',false)
      tunStack.value=state.tun?.stack||tunStack.value
      const tasks:Promise<void>[]=[]
      if(view==='connections'&&!connectionsPaused.value)tasks.push((async()=>{
        const value=await api<{connections:Connection[];sampled_at?:number|string}>('/api/client/runtime/connections'+(isDesktop?'?view=desktop':''))
        if(current()&&!connectionsPaused.value&&page.value===view&&visit===pageEpoch){connections.value=value.connections||[];connectionSampledAt.value=typeof value.sampled_at==='number'?value.sampled_at*1000:value.sampled_at?Date.parse(value.sampled_at):Date.now()}
      })())
      if((view==='proxies'||view==='home')&&selected.value)tasks.push(loadCatalog())
      await Promise.all(tasks)
    }else{
      connections.value=[];connectionSampledAt.value=Date.now()
      const tray=await api<{proxy_mode:'system'|'tun';tun_stack:string}>('/api/client/tray')
      if(!current())return
      rememberMode(tray.proxy_mode,false);tunStack.value=tray.tun_stack
      if((view==='proxies'||view==='home')&&selected.value)await loadCatalog()
    }
    if(current())runtimeError.value=''
  }catch(e){if(current())runtimeError.value=(e as Error).message}
}
function pauseConnections(paused:boolean){
 connectionsPaused.value=paused
 if(!paused&&page.value==='connections'&&!inactive())void poll()
}
function resumePolling(){
  clearInterval(timer)
  if(disposed||inactive())return
  void poll()
  startPolling()
}
function startPolling(){
  clearInterval(timer)
  if(!disposed&&!inactive())timer=setInterval(()=>{if(!inactive())void poll()},3000)
}
watch(page,(next,previous)=>{
 if(isDesktop){
   preview.value=null;targetNames.value=[]
   if(!needsCatalog(next)){
     proxyCatalog.value={proxies:{},key:'',live:false,has_providers:false,profile_revision:0,workspace_revision:0}
     catalogAt=0
   }
 }
 ++pageEpoch;if(previous==='home'){memoryReading.value='—';liveSpeed.value={running:false,upload:null,download:null}}if(previous==='connections'&&next!=='connections'){connectionsPaused.value=false;connections.value=[];connectionSampledAt.value=0}void poll()})
async function saveState(next:Workspace){workspace.value=await api<Workspace>('/api/client/workspace','PUT',next);await refreshPreview()}
function openModule(module?:Module){moduleError.value='';moduleDraft.value=module?clone(module):{id:crypto.randomUUID().replaceAll('-',''),name:'',target:targets.value.find(t=>!['DIRECT','REJECT'].includes(t))||'REJECT',strict:true,matches:[{kind:'DOMAIN-SUFFIX',value:''}]};moduleBaseline.value=JSON.stringify(moduleDraft.value);moduleOpen.value=true}
async function saveModule(){
  moduleError.value='';if(!moduleDraft.value.name.trim()||moduleDraft.value.matches.some(m=>!m.value.trim())){moduleError.value=t("请填写模块名称和全部匹配条件");return}
  await perform('save-module',async()=>{const next=clone(workspace.value),index=next.modules.findIndex(m=>m.id===moduleDraft.value.id);if(index<0)next.modules.push(clone(moduleDraft.value));else next.modules[index]=clone(moduleDraft.value);await saveState(next);moduleOpen.value=false;notify(t("模块已保存；请绑定到方案，预览后应用"))})
}
async function toggleModule(id:string){await perform('module',async()=>{const next=clone(workspace.value),p=next.plans[selected.value]||{module_ids:[],default_target:''};p.module_ids=p.module_ids.includes(id)?p.module_ids.filter(n=>n!==id):[...p.module_ids,id];next.plans[selected.value]=p;await saveState(next);notify(t("方案已保存，运行配置尚未改变"))})}
async function moveModule(id:string,offset:number){await perform('order',async()=>{const next=clone(workspace.value),ids=next.plans[selected.value]?.module_ids;if(!ids)return;const i=ids.indexOf(id),j=i+offset;if(j<0||j>=ids.length)return;[ids[i],ids[j]]=[ids[j],ids[i]];await saveState(next)})}
async function deleteModule(id:string){if(!await confirmDialog(t("删除此模块，并从所有方案中移除引用？")))return;await perform('delete-module',async()=>{const next=clone(workspace.value);next.modules=next.modules.filter(m=>m.id!==id);Object.values(next.plans).forEach(p=>p.module_ids=p.module_ids.filter(n=>n!==id));await saveState(next);notify(t("模块已删除，运行配置需重新应用"))})}
async function setDefault(event:Event){const value=(event.target as HTMLSelectElement).value;await perform('default',async()=>{const next=clone(workspace.value);next.plans[selected.value]={...clone(plan.value),default_target:value};await saveState(next)})}
async function importProfile(demo=false){
  importError.value='';await perform('import',async()=>{try{const d=await api<Subscription>('/api/subscriptions','POST',demo?{title:'示例订阅 · 不提供实际代理',source_type:'demo'}:{title:importName.value.trim(),source_type:importType.value==='qr'?'url':importType.value,source_url:importType.value!=='file'?importUrl.value.trim():'',yaml:importType.value==='file'?importYaml.value:''});selected.value=d.id;await load();importOpen.value=false;importName.value='';importUrl.value='';importYaml.value='';notify(demo?t("示例已载入；示例节点无法实际代理联网"):t("订阅已导入")) }catch(e){importError.value=(e as Error).message;throw e}})
}
async function readQr(source:'camera'|'photo'){qrBusy.value=true;importError.value='';try{const result=await api<{url?:string;cancelled:boolean}>('/api/android/qr','POST',{source});if(!result.cancelled&&result.url){importUrl.value=result.url;if(!importName.value)importName.value=t('扫码订阅')}}catch(e){importError.value=(e as Error).message}finally{qrBusy.value=false}}
async function openAppPermissions(){try{await api('/api/android/app-settings','POST')}catch(e){importError.value=(e as Error).message}}
async function readFile(event:Event){const f=(event.target as HTMLInputElement).files?.[0];if(!f)return;if(f.size>8*1024*1024){importError.value=t("文件不能超过 8 MB");return}importYaml.value=await f.text();if(!importName.value)importName.value=f.name.replace(/\.ya?ml$/i,'')}
const {refreshProfile,recover}=useSubscriptionActions(()=>isAndroid.value,load,notify,perform,confirmDialog)
async function deleteProfile(profile:Summary){if(runtime.value.active?.profile_id===profile.id){notify(t("请先停止正在使用此订阅的内核"),true);return}if(!await confirmDialog(t("删除「{0}」及其历史？", [profile.title])))return;await perform('delete-profile',async()=>{await api(`/api/subscriptions/${profile.id}?revision=${profile.revision}`,'DELETE');await load();notify(t("订阅已删除"))})}
const {apply,stop}=useRuntimeActions({
  runtime,runtimeReady,editorDirty,selected,mixedPort,applyFailed,tunStack,effectiveProxyMode,
  needsApply,runtimeError,actualMode,isAndroid,perform,notify,poll,refreshPreview,
  syncMode:()=>rememberMode(proxyMode.value)
})
async function toggleProxy(){await perform('proxy',async()=>{runtime.value=await api<Runtime>('/api/client/runtime/system-proxy','PUT',{enabled:!runtime.value.proxy.owned});notify(runtime.value.proxy.owned?t("已开启系统代理"):t("已恢复原系统代理"))})}
async function selectProxy(group:LiveProxy,name:string){
  if(busy.value||group.type!=='Selector'||group.now===name)return
  const profileId=selected.value,key=profileId+'\n'+group.name
  const existing=selectionQueues.get(key)
  const queue=existing||{desired:name,confirmed:group.now}
  queue.desired=name
  ++selectionEpoch;group.now=name;pendingSelections.value[group.name]=name
  if(existing)return
  selectionQueues.set(key,queue)
  const revisions={profile_revision:proxyCatalog.value.profile_revision,workspace_revision:proxyCatalog.value.workspace_revision}
  try{
    while(true){
      const desired=queue.desired
      try{
        await api('/api/client/proxy-selection','PUT',{profile_id:profileId,...revisions,group:group.name,name:desired})
        queue.confirmed=desired
      }catch(error){
        if(queue.desired!==desired)continue
        if(selected.value===profileId&&proxyCatalog.value.proxies[group.name])proxyCatalog.value.proxies[group.name]!.now=queue.confirmed
        notify((error as Error).message,true)
        break
      }
      if(queue.desired===desired)break
    }
  }finally{
    selectionQueues.delete(key);++selectionEpoch
    if(selected.value===profileId)delete pendingSelections.value[group.name]
  }
}
async function closeConnection(id:string){await perform('close',async()=>{await api(`/api/client/runtime/connections/${id}`,'DELETE');await poll()})}
async function download(){if(!preview.value)return;try{await saveTextFile('clash-studio-composed.yaml',preview.value.yaml)}catch(error){notify((error as Error).message,true)}}
async function copyProxy(){try{await navigator.clipboard.writeText(`http://127.0.0.1:${runtime.value.active?.mixed_port||mixedPort.value}`);notify(t("本机 HTTP 代理地址已复制"))}catch{notify(t("复制失败，请从设置页复制地址"),true)}}
async function refreshSources(){
 const online=profiles.value.filter(p=>p.source_type==='url')
 await perform('refresh',async()=>{
  const failed:string[]=[]
  for(const p of online){
   try{
    const result=await api<{last_error?:string}>('/api/subscriptions/'+p.id+'/refresh','POST',{revision:p.revision})
    if(result.last_error)failed.push(p.title)
   }catch{failed.push(p.title)}
  }
  await load()
  notify(failed.length?t('更新失败')+' · '+failed.join('、'):t('订阅已更新，请检查预览后应用'),!!failed.length)
 })
}
async function refreshPage(){if(page.value==='routing'){await routingPanel.value?.reload();return}await perform('reload',async()=>{await Promise.all([load(),poll()])})}
async function openTarget(target:string){
 if(proxyCatalog.value.proxies[target]?.all){
  try{localStorage.setItem('cs:proxy-group:'+selected.value,target)}catch{}
 }
 await go('proxies')
}
async function openDesktopLogs(){
 await go('settings')
 settingsSearch.value=''
 await nextTick()
 document.getElementById('pref-logs')?.scrollIntoView({block:'start'})
}
// Navigation while an operation is running defers load(). Recover the page-specific
// preview when it finishes without cancelling an in-flight apply validation.
watch(busy,async value=>{
 if(value||!isDesktop||!selected.value||preview.value||!['modules','proxies'].includes(page.value))return
 try{await refreshPreview()}catch(e){loadError.value=(e as Error).message}
})
async function go(next:Page){
 const container=document.querySelector<HTMLElement>('.desk-content')
 if(next===page.value){pendingScroll=null;scrollPositions.set(scrollKey(next),0);container?.scrollTo({top:0,behavior:matchMedia('(prefers-reduced-motion: reduce)').matches?'instant':'smooth'});return}
 if(['routing','settings'].includes(page.value)&&editorDirty.value&&!await confirmDialog(t('修改尚未保存，是否丢弃并离开？')))return
 if(container)scrollPositions.set(scrollKey(page.value),container.scrollTop)
 if(next==='connections')diagnosticOrigin.value=page.value==='settings'?'settings':'home'
 editorDirty.value=false;page.value=next;pendingScroll={key:scrollKey(next),top:scrollPositions.get(scrollKey(next))||0}
 await restoreScroll()
 try{if(!busy.value&&!initializationFailed.value)await load(true);await restoreScroll()}catch(e){loadError.value=(e as Error).message}
}

async function clientSettingsChanged(port:number){mixedPort.value=port;localStorage.setItem('clash-desk-port',String(port));await poll();await refreshPreview()}
async function toggleTun(){await selectMode(proxyMode.value==='tun'?'system':'tun')}
async function requestAdmin(){if(!supportsTun.value)return;runtime.value=await api<Runtime>('/api/client/runtime/elevate','POST',{})}
async function elevate(){await perform('elevate',async()=>{await requestAdmin();notify(platform.value.os==='linux'?t("Linux 内核网络权限已就绪，无需重启窗口"):t("管理员助手已连接，可直接开启 TUN，无需重启窗口"))})}
async function windowAction(action:'minimize'|'toggleMaximize'|'close'){
  if(!isDesktop)return
  try{const {getCurrentWindow}=await import('@tauri-apps/api/window');await getCurrentWindow()[action]()}catch{notify(t("窗口操作未完成，请重试"),true)}
}
let interacted=false
function rememberInput(){interacted=true}
function hasUnsavedInputs(){return editorDirty.value||!!document.querySelector('.app-dialog[open][data-dialog-dirty=true]')}
function beforeUnload(event:BeforeUnloadEvent){if(!isDesktop&&hasUnsavedInputs()){event.preventDefault();event.returnValue=''}}
onMounted(async()=>{
  window.addEventListener('beforeunload',beforeUnload)
  if(isDesktop){
    try{
      const {getCurrentWindow}=await import('@tauri-apps/api/window')
      document.addEventListener('input',rememberInput,{capture:true,once:true})
      unlistenClose=await getCurrentWindow().onCloseRequested(async event=>{
        event.preventDefault()
        if(closing.value)return
        closing.value=true
        try{
          const {invoke}=await import('@tauri-apps/api/core')
          const preferences=await invoke<{resident:boolean}>('desktop_preferences')
          if(preferences.resident){
            const suspend=!hasPendingWrites()&&runtimeReady.value&&!initializationFailed.value&&!busy.value&&!selectionQueues.size
              &&!qrBusy.value&&!catalogLoading.value&&!hasUnsavedInputs()&&!networkSettingsDirty.value&&!portSettingsDirty.value
              &&!document.querySelector('[data-measuring=true],dialog[open],[aria-busy=true]')
            // Recreate only the initial dashboard. Preserve all navigated sessions and form input.
            const discard=suspend&&!interacted&&!loadError.value&&!runtimeError.value&&!catalogError.value
              &&page.value==='home'&&!pageEpoch&&!importOpen.value&&!importDirty.value&&!moduleOpen.value
              &&!extraTools.value&&!showResources.value&&!showTunOptions.value&&!yamlOpen.value
              &&!document.querySelector('.desk-content')?.scrollTop&&!document.querySelector('[aria-expanded=true],input:focus,textarea:focus')
            await closeDesktop(suspend,discard)
          }else{
            if(hasUnsavedInputs()&&!await confirmDialog(t("修改尚未保存，是否丢弃并退出？")))return
            await closeDesktop()
          }
        }catch{notify(t("退出请求未完成，请重试关闭窗口"),true)}
        finally{closing.value=false}
      })
      const {listen}=await import('@tauri-apps/api/event')
      unlistenTray=await listen('desktop-quit-request',async()=>{
        if(closing.value)return
        if(hasUnsavedInputs()&&!await confirmDialog(t("修改尚未保存，是否丢弃并退出？")))return
        closing.value=true;editorDirty.value=false
        try{await quitDesktop()}catch{closing.value=false;notify(t("退出请求未完成，请重试关闭窗口"),true)}
      })
      unlistenTrayUpdated=await listen('desktop-tray-updated',()=>{if(!inactive())void poll()})
      unlistenTrayError=await listen<string>('desktop-tray-error',event=>{notify(message(event.payload),true);void poll()})
      const {invoke}=await import('@tauri-apps/api/core');await invoke('desktop_ready')
    }catch{notify(t("窗口关闭监听未加载，将使用原生关闭方式"),true)}
  }
  await initializeClient()
  if(disposed)return
  startPolling()
  document.addEventListener('visibilitychange',resumePolling);document.addEventListener('studio-visibility',resumePolling)
})
const initializationFailed=ref(false)
async function initializeClient(){
  initializationFailed.value=false;loadError.value=''
  try{
    const context=await readClientContext()
    const {tray,port}=context
    platform.value=context.platform
    if(port){mixedPort.value=port;localStorage.setItem('clash-desk-port',String(port))}
    if(tray.context_configured){rememberMode(tray.proxy_mode,false);tunStack.value=tray.tun_stack;if(!selected.value)selected.value=tray.profile_id}
    trayContextReady=true
    await Promise.all([load(),poll()])
    if(runtime.value.running){rememberMode(runtime.value.tun?.enabled?'tun':'system');tunStack.value=runtime.value.tun?.stack||'mixed'}
  }catch(e){initializationFailed.value=true;loadError.value=(e as Error).message}
}
onUnmounted(()=>{disposed=true;document.removeEventListener('input',rememberInput,true);unlistenClose?.();unlistenTray?.();unlistenTrayUpdated?.();unlistenTrayError?.();window.removeEventListener('beforeunload',beforeUnload);document.removeEventListener('visibilitychange',resumePolling);document.removeEventListener('studio-visibility',resumePolling);clearInterval(timer);clearTimeout(toastTimer)})
</script>

<template>
  <div class="desk" :class="{'tools-open':extraTools,'studio44':!isAndroid,'android-inset-host':nativeInsets}" :data-ui-page="page" :data-client-platform="isAndroid?'android':'desktop'">
    <aside class="liquid-dock-shell">
      <nav class="liquid-dock" :aria-label="t('主导航')"><button v-for="item in nav" :key="item.id" :class="['dock-item',{chosen:page===item.id}]" :aria-label="item.label" :aria-current="page===item.id?'page':undefined" @click="go(item.id)"><component v-if="!isAndroid" :is="item.icon" :size="19"/><span class="dock-label">{{ item.label }}</span><small v-if="!isAndroid&&item.id==='modules'&&activeModules.length" class="dock-count17">{{activeModules.length}}</small><span class="dock-indicator" aria-hidden="true"></span></button></nav>
      <footer v-if="!isAndroid" class="rail-actions">
        <button class="rail-more" :title="pageSummary" :aria-expanded="extraTools" @click="extraTools=!extraTools"><SlidersHorizontal :size="15"/>{{t('更多操作')}}<Ellipsis :size="16"/></button>
        <div v-if="extraTools" class="rail-buttons">        <button class="desk-icon-btn" :title="t('刷新')" :aria-label="t('刷新')" :disabled="!!busy" @click="refreshPage()"><RefreshCw :size="16"/></button>
        <button v-if="page!=='home'&&page!=='settings'" class="desk-icon-btn" :title="applyLabel" :aria-label="applyLabel" :disabled="!!busy||editorDirty||!selected||nativeCoreUnavailable||!runtimeReady" @click="apply"><Power :size="16"/></button>
        <button v-if="page==='home'" class="desk-icon-btn" :title="t('导入订阅')" :aria-label="t('导入订阅')" @click="importOpen=true"><Plus :size="17"/></button>
</div>
        <small v-else :title="configStatus">{{current?.title||t('先导入订阅')}}</small>
      </footer>
    </aside>
    <div class="desk-main">
      <button type="button" class="desk-brand shell-brand" :aria-label="t('Clash Studio · 返回概览')" @click="go('home')"><span class="desk-mark"><img :src="brandIcon" alt=""/></span><span class="brand-copy"><span class="brand-name">Clash <strong>Studio</strong></span><small>{{ t("配置自由 · 流量有序") }}</small></span></button>
      <header v-if="!isAndroid" class="desk-topbar" data-tauri-drag-region><div class="desk-crumb">{{title}}</div><div v-if="page==='settings'" id="desktop-filter"></div><div class="desk-top-right">
        <template v-if="page==='home'">
          <button class="desk-icon-btn" :title="t('运行日志')" :aria-label="t('运行日志')" @click="openDesktopLogs"><ScrollText :size="17"/></button>
          <button class="desk-icon-btn" :title="t('设置')" :aria-label="t('设置')" @click="go('settings')"><SlidersHorizontal :size="17"/></button>
        </template>
        <span v-else class="core-state" :class="{online:runtime.running}">Mihomo {{runtimeReady&&!runtimeError?t(runtime.running?'运行中':'已停止'):t('运行状态待确认')}}</span><div v-if="liveSpeed.running" class="topbar-speed" :title="t('本程序 Mihomo 接管流量的实时速率')"><span><ArrowDownLeft :size="13"/>{{ liveSpeed.download===null?'—':bytes(liveSpeed.download)+'/s' }}</span><span><ArrowUpRight :size="13"/>{{ liveSpeed.upload===null?'—':bytes(liveSpeed.upload)+'/s' }}</span></div><span class="local-tag"><span></span>{{ t("仅本机运行") }}</span><div v-if="isDesktop" class="window-controls"><button :aria-label="t('最小化')" @click="windowAction('minimize')"><Minus :size="16"/></button><button :aria-label="t('最大化或还原')" @click="windowAction('toggleMaximize')"><Square :size="14"/></button><button class="window-close" :aria-label="t('关闭窗口')" :disabled="closing" @click="windowAction('close')"><X :size="18"/></button></div></div></header>
      <main class="desk-content" @wheel.passive="cancelScrollRestore" @touchstart.passive="cancelScrollRestore">
        <div class="page-stage" ref="pageStage">
        <div v-if="mobileTools.length&&['settings','modules'].includes(page)" class="mobile-tools" :aria-label="t('配置工具')">
          <button v-for="item in mobileTools" :key="item.id" :aria-pressed="page===item.id" @click="go(item.id)"><component :is="item.icon" :size="20"/><span>{{ item.label }}</span><ChevronRight :size="16"/></button>
          <button v-if="page!=='settings'" @click="go('settings')"><Settings2 :size="20"/><span>{{ t('设置与日志') }}</span><ChevronRight :size="16"/></button>
        </div>
        <div v-if="isAndroid||page==='home'&&proxyMode==='tun'" class="desk-page-heading">
          <div v-if="isAndroid"><div class="desk-eyebrow">{{ page==='home'?'CLASH STUDIO':'CLASH STUDIO / '+page.toUpperCase() }}</div><h1>{{ page==='home'?t("概览"):title }}<span v-if="page==='home'" class="heading-dot">.</span></h1><p>{{ page==='home'?t("管理订阅配置、分流模块与本机代理。"):page==='modules'?t("管理可复用分流逻辑，按顺序组合到当前方案。"):page==='connections'?t("读取内核真实连接，检查流量命中了什么规则。"):t("管理本机配置，查看当前运行状态。") }}</p></div><p v-if="page==='home'&&!isAndroid" class="desk-footnote">{{ t('TUN 需要管理员权限；系统级断网保护仍需单独实现。') }}</p><div v-if="isAndroid" class="heading-buttons"><button class="desk-btn" :disabled="!!busy" @click="refreshPage()"><RefreshCw :size="15"/>{{ t("刷新") }}</button><button v-if="page!=='home'&&(isAndroid||page!=='settings'||settingsTab==='logs')" class="desk-btn" :disabled="!!busy||editorDirty||!selected||nativeCoreUnavailable||!runtimeReady" @click="apply"><Power :size="15"/>{{ applyLabel }}</button><button v-if="page==='home'||page==='subscriptions'" class="desk-btn" :class="{primary:!profiles.length}" @click="importOpen=true"><Plus :size="16"/>{{ t("导入订阅") }}</button></div></div>

        <div v-if="loadError" class="desk-alert error">{{ message(loadError) }} <button @click="perform('retry',initializeClient)">{{ t("重试") }}</button></div>
        <div v-if="runtimeError" class="desk-alert error">{{ t("运行状态读取失败：{0}", [runtimeError]) }}</div>



        <DesktopHome :elapsed="sessionTime" v-if="page==='home'&&!isAndroid" :runtime="runtime" :current="current" :busy="busy" :ready="runtimeReady" :disabled="nativeCoreUnavailable||editorDirty||validationBuild" :mode="proxyMode" :status="configStatus" :label="applyLabel" :need-apply="needsApply||applyFailed" :modules="[...activeModules,...workspace.modules.filter(m=>!plan.module_ids.includes(m.id))]" :enabled="plan.module_ids" @go="go" @import="importOpen=true" @start="apply" @stop="stop" @mode="selectMode" @route="selectRoutingMode" @toggle="toggleModule" @elevate="elevate" @proxy="toggleProxy" :proxies="proxyCatalog.proxies" @target="openTarget">
          <OverviewSelection desktop v-if="profiles.length" :profiles="profiles" :selected="selected" :proxies="proxyCatalog.proxies" :busy="!!busy" :loading="catalogLoading" :live="proxyCatalog.live" :running="runtime.running" :mode="runtime.routing_mode" :status="(needsApply||applyFailed||editorDirty||!runtimeReady)?configStatus:''" :error="catalogError" :has-providers="proxyCatalog.has_providers" @choose="choose" @select="selectProxy" @retry="loadCatalog(true)" @proxies="go('proxies')"/>
        </DesktopHome>
        <div v-show="page==='home'" :class="isAndroid?'home-masonry':'studio-monitor'">
          <div class="home-column home-left" :class="{expanded:showResources}">
            <KernelControl v-if="isAndroid" :runtime="runtime" :proxy-mode="proxyMode" :busy="busy" :needs-apply="needsApply" :apply-failed="applyFailed" :editor-dirty="editorDirty" :selected="selected" :native-core-unavailable="nativeCoreUnavailable" :runtime-ready="runtimeReady" :is-android="isAndroid" :native-development="nativeDevelopment" :validation-build="validationBuild" :apply-label="applyLabel" @settings="go('settings')" @proxies="go('proxies')" @mode="selectMode" @routing="selectRoutingMode" @elevate="elevate" @apply="apply" @stop="stop"/>
            <div id="home-traffic-target" class="home-card-target"></div>
            <button v-if="!isAndroid" class="resource-strip" :title="t('流量详情与趋势')" :aria-expanded="showResources" @click="showResources=!showResources">
              <span><Radio/>{{t('出口')}} {{outletReading}}</span><span><Cpu/>{{t('内存')}} {{memoryReading}}</span><span><Activity/>{{t('累计流量')}} {{totalReading}}</span>
            </button>
            <ResourceMemory :collapsed="!showResources" v-if="page==='home'&&!isAndroid" @reading="memoryReading=$event"/>
            <CurrentConfigCard v-if="isAndroid" :android="isAndroid" :current="current" :bytes="bytes" :date="date" @edit="current?go(isAndroid?'routing':'subscriptions'):(importOpen=true)"/>
          </div>
          <div class="home-column home-right" :class="{expanded:showResources}">
            <OverviewSelection v-if="isAndroid" :profiles="profiles" :selected="selected" :proxies="proxyCatalog.proxies" :busy="!!busy" :loading="catalogLoading" :live="proxyCatalog.live" :running="runtime.running" :mode="runtime.routing_mode" :status="(needsApply||applyFailed||editorDirty||!runtimeReady)?configStatus:''" :error="catalogError" :has-providers="proxyCatalog.has_providers" @choose="choose" @select="selectProxy" @retry="loadCatalog(true)" @proxies="go('proxies')"/>
            <div id="home-egress-target" class="home-card-target"></div>
            <EnabledModulesCard v-if="hasModules&&isAndroid" :active-modules="activeModules" :visible-modules="visibleModules" :selected="selected" :module-page="modulePage" :module-page-count="modulePageCount" @manage="go('modules')" @page="modulePage=$event"/>
          </div>
        </div>
        <NetworkDashboard @elapsed="sessionTime=$event" @total="totalReading=$event" :desktop-layout="!isAndroid" @outlet="outletReading=$event" :runtime-ready="runtimeReady" class="home-network-metrics" v-show="page==='home'" :active="page==='home'" traffic-target="#home-traffic-target" egress-target="#home-egress-target" :running="runtime.running" :config-key="`${runtime.active?.hash||''}:${runtime.egress_version??0}`" @speed="liveSpeed=$event" @connections="go('connections')"/>

        <template v-if="page==='subscriptions'">
          <div class="section-toolbar subscription-toolbar"><span v-if="!isAndroid" class="current-source">{{t("{0} 份订阅",[profiles.length])}}</span><span v-else>{{ t("{0} 份订阅", [profiles.length]) }}</span><div class="subscription-file-actions"><button v-if="!isAndroid" class="desk-btn primary" @click="importOpen=true"><Plus :size="16"/>{{t("导入订阅")}}</button><button v-if="!isAndroid" class="desk-btn" :disabled="!!busy||!profiles.some(p=>p.source_type==='url')" :title="t('仅更新远程订阅')" @click="refreshSources"><RefreshCw :size="14"/>{{t('全部更新')}}</button><button v-if="isDesktop&&!current" class="desk-btn" :disabled="!!busy" @click="perform('open-subscription-folder',async()=>{await openSubscriptionFolder()})"><FolderOpen :size="15"/>{{ t('打开订阅文件夹') }}</button><button v-if="isAndroid||extraTools" class="desk-text-btn" :disabled="!!busy" @click="importProfile(true)">{{ t("载入示例配置") }}</button></div></div>
          <p v-if="isDesktop&&extraTools" class="page-caption subscription-file-hint">{{ t('已发布订阅自动保存为 YAML；导入、刷新和发布后同步更新。文件修改需重新导入。') }}</p>
          <div class="profile-grid" :class="{'sources17':!isAndroid}"><SubscriptionCard v-for="p in profiles" :key="p.id" :p="p" :compact="isAndroid" :selected="selected" :busy="busy" :date="date" @choose="choose" @refresh="refreshProfile" @recover="recover" @delete="deleteProfile"/><button v-if="isAndroid||!profiles.length" class="add-profile" @click="importOpen=true"><Plus :size="26"/><strong>{{ t(isAndroid?"添加订阅":"导入新的订阅") }}</strong><span>{{ t(isAndroid?"链接、文件或二维码":"URL 或 YAML 文件") }}</span></button></div>
          <template v-if="!isAndroid&&current">
            <h2 class="sub-heading17">{{t('当前方案')}}</h2>
            <section class="desk-card sub-overview17">
              <button @click="go('proxies')"><span>{{t('节点与策略组')}}<small>{{current.proxy_count}} {{t('节点')}} · {{current.group_count}} {{t('策略组')}}</small></span><span class="sub-link">{{t('查看节点')}}<ChevronRight :size="14"/></span></button>
              <button @click="go('modules')"><span>{{t('分流模块')}}<small>{{activeModules.length}} {{t('已启用')}} · {{current.rule_count}} {{t('条规则')}}</small></span><span class="sub-link">{{t('管理分流')}}<ChevronRight :size="14"/></span></button>
              <button v-if="isDesktop" :disabled="!!busy" @click="perform('open-subscription-folder',async()=>{await openSubscriptionFolder()})"><span>{{t('本地配置')}}<small>{{t('导入后在本机保存 YAML 副本')}}</small></span><span class="sub-link"><FolderOpen :size="14"/>{{t('订阅文件夹')}}</span></button>
            </section>
          </template>
        </template>

        <template v-if="page==='modules'">
          <div class="section-toolbar"><span v-if="!isAndroid&&!extraTools" class="rule-order">{{t('按列表顺序匹配，靠前的规则优先')}}</span><label v-else class="inline-select">{{ t("当前方案") }}<select :disabled="!!busy" :value="selected" @change="choose(($event.target as HTMLSelectElement).value)"><option v-if="!profiles.length" value="">{{ t("先导入订阅") }}</option><option v-for="p in profiles" :key="p.id" :value="p.id">{{ p.title }}</option></select></label><button class="desk-btn primary" :disabled="!selected" @click="openModule()"><Plus :size="15"/>{{ t("新建模块") }}</button></div>
          <div class="modules-layout">
          <DesktopRoutes :advanced="extraTools" v-if="!isAndroid&&workspace.modules.length" :modules="[...activeModules,...workspace.modules.filter(m=>!plan.module_ids.includes(m.id))]" :enabled="plan.module_ids" :proxies="proxyCatalog.proxies" :fallback="plan.default_target" :disabled="!!busy||!selected" :busy="!!busy" @move="moveModule" @edit="openModule" @toggle="toggleModule" @delete="deleteModule" @target="openTarget"/>
          <section v-else><div v-if="!workspace.modules.length" class="desk-card desk-empty"><Layers3 :size="38"/><h3>{{ t("把常用分流保存下来") }}</h3><p>{{ t("一个模块包含一组匹配条件和一个目标出口。可在不同订阅方案中复用。") }}</p><button class="desk-btn" :disabled="!selected" @click="openModule()">{{ t("创建模块") }}</button></div><article v-for="m in workspace.modules" :key="m.id" class="desk-card module-card"><div class="module-top"><span class="module-symbol"><Layers3 :size="18"/></span><div><h3 :title="m.name">{{ m.name }}</h3><small>{{ t("{0} · {1} 个匹配条件", [m.strict?t("严格出口审查"):t("普通分流"), m.matches.length]) }}</small></div><button :class="['desk-switch',{on:plan.module_ids.includes(m.id)}]" role="switch" :aria-checked="plan.module_ids.includes(m.id)" :aria-label="t('启用{0}', [m.name])" :disabled="!!busy||!selected" @click="toggleModule(m.id)"><span></span></button></div><div class="match-tags"><code v-for="(match,i) in m.matches.slice(0,3)" :key="i">{{ match.kind }} · {{ match.value }}</code><small v-if="m.matches.length>3">+{{ m.matches.length-3 }}</small></div><div class="module-bottom"><span>{{ t("流量出口") }}<b :title="m.target">{{ m.target }}</b></span><div><button class="desk-text-btn" @click="openModule(m)">{{ t("编辑") }}</button><button class="desk-icon-btn danger" :aria-label="t('删除模块')" :disabled="!!busy" @click="deleteModule(m.id)"><Trash2 :size="15"/></button></div></div></article></section>
          <template v-if="!isAndroid">
            <h2 class="compose-heading">{{t('规则合成')}}</h2>
            <section class="desk-card compose-card">
              <label>{{t('未匹配流量')}}<select :value="plan.default_target" :disabled="!!busy||!selected" @change="setDefault"><option value="">{{t('保留源订阅默认规则')}}</option><option v-for="target in targets" :key="target" :value="target">{{target}}</option></select></label>
              <div><span>{{t('启用规则')}}<small>{{activeModules.reduce((n,m)=>n+m.matches.length,0)}} {{t('条规则')}} · {{current?.title||'—'}}</small></span><button class="desk-btn" :disabled="!preview" :aria-expanded="yamlOpen" @click="yamlOpen=!yamlOpen"><FileText :size="15"/>{{t('预览 YAML')}}</button></div>
              <p v-for="e in preview?.errors" :key="e" class="desk-alert error">{{message(e)}}</p>
              <p v-for="w in preview?.warnings" :key="w" class="inline-note">{{message(w)}}</p>
              <p v-if="extraTools&&selected&&!preview?.errors.length" class="inline-note">{{t('模块静态校验通过')}} · {{t('应用时仍需内核校验')}}</p>
              <p v-if="extraTools||yamlOpen" class="inline-note">{{t('严格审查会拒绝含 DIRECT、动态 provider 或不明出口的策略链。固定策略组仍可能包含多个代理出口；本版不提供内核退出后的联网阻断。')}}</p>
            </section>
            <div class="compose-actions"><button class="desk-btn" :disabled="!preview" @click="download"><Download :size="15"/>{{t('导出合成 YAML')}}</button><button class="desk-btn primary" :disabled="!!busy||!selected||!!preview?.errors.length" @click="apply">{{t('应用分流')}}</button></div>
          </template>
          <aside v-else class="desk-card plan-panel"><div class="plan-priority"><span class="desk-eyebrow">COMPOSITION</span><h2>{{ t("规则合成") }}</h2><p>{{ t("模块规则位于源规则之前。上方模块优先匹配。") }}</p><div v-if="!activeModules.length" class="inline-note">{{ t("当前方案未启用模块。") }}</div><div v-if="isAndroid" v-for="(m,i) in activeModules" :key="m.id" class="plan-order"><span>{{ i+1 }}</span><strong>{{ m.name }}</strong><button :disabled="!!busy||i===0" :aria-label="t('上移模块')" @click="moveModule(m.id,-1)">↑</button><button :disabled="!!busy||i===activeModules.length-1" :aria-label="t('下移模块')" @click="moveModule(m.id,1)">↓</button></div><label class="desk-field">{{ t("未匹配流量") }}<select :value="plan.default_target" :disabled="!!busy||!selected" @change="setDefault"><option value="">{{ t("保留源订阅默认规则") }}</option><option v-for="target in targets" :key="target" :value="target">{{ target }}</option></select></label></div><div class="plan-result"><div v-if="preview?.errors.length" class="validation-box error"><strong>{{ t("需要处理 {0} 项", [preview.errors.length]) }}</strong><p v-for="e in preview.errors" :key="e">{{ message(e) }}</p></div><div v-else-if="selected" class="validation-box"><ShieldCheck :size="17"/><span>{{ t("模块静态校验通过") }}<br><small>{{ t("应用时仍需内核校验") }}</small></span></div><div v-for="w in preview?.warnings||[]" :key="w" class="inline-note">{{ message(w) }}</div><button class="desk-btn primary full" :disabled="!!busy||!selected||!!preview?.errors.length" @click="apply"><Loader2 v-if="busy==='apply'" class="rotate" :size="15"/><Power v-else :size="15"/>{{ t("应用到本机") }}</button><button class="desk-text-btn full" :disabled="!preview" @click="download"><Download :size="14"/>{{ t("导出合成 YAML") }}</button></div><p class="small-explanation">{{ t("严格审查会拒绝含 DIRECT、动态 provider 或不明出口的策略链。固定策略组仍可能包含多个代理出口；本版不提供内核退出后的联网阻断。") }}</p></aside></div>
          <details v-if="preview&&(isAndroid||yamlOpen)" :open="!isAndroid" class="desk-card yaml-preview" @toggle="!isAndroid&&(yamlOpen=($event.target as HTMLDetailsElement).open)"><summary>{{ t("查看合成后的 {0} 条规则与 YAML", [preview.config.rule_count??preview.config.rules?.length??0]) }}</summary><div v-if="preview.runtime_rules?.added_rules.length" class="inline-note"><p>{{ t("运行配置追加规则（下次应用）") }} · {{ t("插入位置（从 0 开始）") }} {{ preview.runtime_rules.insertion_index }}</p><code v-for="rule in preview.runtime_rules.added_rules" :key="rule">{{ rule }}<br></code></div><pre>{{ preview.yaml }}</pre></details>
        </template>

        <template v-if="page==='proxies'">
          <details v-if="preview?.runtime_rules?.added_rules.length" class="desk-card yaml-preview"><summary>{{ t("运行配置追加规则（下次应用）") }} · {{ t("插入位置（从 0 开始）") }} {{ preview.runtime_rules.insertion_index }}</summary><pre>{{ preview.runtime_rules.added_rules.join("\n") }}</pre></details>
          <div v-if="isAndroid||extraTools||!selected" class="section-toolbar"><label class="inline-select">{{ t("查看订阅") }}<select :disabled="!!busy" :aria-label="t('查看订阅')" :value="selected" @change="choose(($event.target as HTMLSelectElement).value)"><option v-for="p in profiles" :key="p.id" :value="p.id">{{ p.title }}</option></select></label><button class="desk-text-btn" :aria-label="t('刷新节点列表')" :title="t('刷新节点列表')" :disabled="!!busy" @click="perform('catalog',()=>loadCatalog(true))"><RefreshCw :size="13"/>{{ t("刷新节点列表") }}</button></div>
          <div v-if="!selected" class="desk-card desk-empty"><Globe2 :size="38"/><h3>{{ t("导入订阅后即可查看节点和测速") }}</h3><button class="desk-btn primary" @click="go('subscriptions')">{{ t("前往订阅页") }}</button></div>
          <ProxyPanel :advanced="extraTools" :single-group="!isAndroid" :compact-only="isAndroid" :benchmark-available="!nativeCoreUnavailable" v-else :view-state="proxyView" @view-state="proxyView=$event" @ready="restoreScroll" :proxies="proxyCatalog.proxies" :busy="!!busy" :pending="pendingSelections" :session-key="proxyCatalog.key" :profile-id="selected" :profile-revision="proxyCatalog.profile_revision" :workspace-revision="proxyCatalog.workspace_revision" :live="proxyCatalog.live" :has-providers="proxyCatalog.has_providers" @select="selectProxy" @notice="notify" @refresh="loadCatalog(true)"/>
        </template>

        <div v-if="isAndroid&&page==='connections'" class="diagnostic-back"><button class="desk-text-btn" @click="go('settings')">{{ t('返回设置与诊断') }}</button></div>
        <ConnectionPanel @pause="pauseConnections" :advanced="extraTools" :catalog="isAndroid?undefined:proxyCatalog.proxies" v-show="page==='connections'" :active="page==='connections'" :connections="connections" :sampled-at="connectionSampledAt" :running="runtime.running" :busy="!!busy" :error="runtimeError" :config-key="`${runtime.active?.hash||''}:${runtime.egress_version??0}`" :app-labels="appLabels" @close="closeConnection" @notice="notify" @ready="restoreScroll"/>


        <AndroidRouting ref="routingPanel" v-if="isAndroid&&page==='routing'" :view-state="routingView" @view-state="routingView=$event" @ready="restoreScroll" :profile-id="selected" :needs-apply="needsApply" :busy="!!busy" :apply-label="applyLabel" @dirty="editorDirty=$event" @changed="load().catch(e=>notify(e.message,true))" @apply="apply"/>

        <template v-if="page==='settings'">
          <template v-if="isAndroid">
            <div class="settings-tabs" role="tablist" :aria-label="t('设置与日志')"><button role="tab" :aria-selected="settingsTab==='general'" @click="selectSettingsTab('general')">{{ t("设置") }}</button><button role="tab" :aria-selected="settingsTab==='logs'" @click="selectSettingsTab('logs')">{{ t("运行日志") }}</button></div>
          </template>
          <div v-show="!isAndroid||settingsTab==='general'" class="settings-stack">

          <ClientSettings :view-query="settingsSearch" @view-query="settingsSearch=$event" @ready="restoreScroll" @connections="go('connections')" :core-available="!isAndroid&&!nativeCoreUnavailable" :android="isAndroid" :validation="validationBuild" :running="runtime.running" :port="runtime.active?.mixed_port||mixedPort" @notice="notify" @changed="clientSettingsChanged" @dirty="networkSettingsDirty=$event" @diagnostics="selectSettingsTab('logs')"><template #language><LanguageSettings/></template><template #permissions><AndroidPermissions v-if="isAndroid"/></template><template #logs><RuntimeLogPanel :view-state="logView" @view-state="logView=$event" :events="runtime.events" @notice="notify"/></template><template #proxy="{network,saving}">
            <section v-if="!isAndroid" class="desk-card settings-card proxy-settings-card desktop-proxy-card">
              <div class="section-head">
                <div>
                  <h2><Settings2 :size="17"/>{{t('代理接管')}}</h2>
                </div>
                <span v-if="!runtimeReady||runtimeError" class="desktop-proxy-status" role="status">{{ !runtimeReady||runtimeError?t('运行状态待确认'):actualMode }}</span>
              </div>

              <div class="route-strip17"><Monitor/><span>{{t('本机应用')}}<small>{{platformLabel}}</small></span><i/><Radio/><span>Mihomo<small>{{actualMode}}</small></span><i/><Globe2/><span>{{t('网络出口')}}<small>{{t(runtime.routing_mode==='global'?'全局':runtime.routing_mode==='direct'?'直连':'按规则分流')}}</small></span></div>
              <div class="desktop-proxy-fields">
                <label class="desktop-proxy-row">
                  <span>{{ t('当前方案') }}</span>
                  <select :value="selected" :disabled="!!busy" @change="choose(($event.target as HTMLSelectElement).value)">
                    <option v-if="!profiles.length" value="">{{ t('先导入订阅') }}</option>
                    <option v-for="profile in profiles" :key="profile.id" :value="profile.id">{{ profile.title }}</option>
                  </select>
                </label>
                <div class="desktop-proxy-row">
                  <span id="desktop-proxy-mode-label">{{ t('接管方式') }}<small>{{t('切换后立即生效')}}</small></span>
                  <div class="desktop-proxy-modes" role="group" aria-labelledby="desktop-proxy-mode-label">
                    <button type="button" :aria-pressed="proxyMode==='system'||!supportsTun" :disabled="!!busy||!runtimeReady||nativeCoreUnavailable" @click="selectMode('system')">{{ t(supportsSystemProxy?'系统代理':'仅代理端口') }}</button>
                    <button type="button" :aria-pressed="proxyMode==='tun'&&supportsTun" :disabled="!!busy||!runtimeReady||nativeCoreUnavailable||!supportsTun" @click="selectMode('tun')">{{ t('TUN 模式') }}</button>
                  </div>
                </div>
                <button v-if="supportsTun&&proxyMode!=='tun'" class="desk-text-btn" :aria-expanded="showTunOptions" @click="showTunOptions=!showTunOptions"><ChevronRight :size="14"/> {{t('TUN 协议栈、权限与严格模式')}}</button>
                <template v-if="supportsTun&&(proxyMode==='tun'||showTunOptions||/tun|严格|协议栈|权限|驱动/i.test(settingsSearch))">
                  <div v-if="network" class="setting-row"><strong>{{t('TUN 严格模式')}}</strong><button type="button" class="desk-switch" :class="{on:network.tun_strict_route}" :disabled="saving" role="switch" :aria-checked="network.tun_strict_route" :aria-label="t('TUN 严格模式')" @click="network.tun_strict_route=!network.tun_strict_route"><span/></button></div>
                  <label class="desktop-proxy-row">
                    <span>{{ t('TUN 协议栈') }}</span>
                    <select v-model="tunStack" :disabled="!!busy||nativeCoreUnavailable">
                      <option value="mixed">{{ t('Mixed · 混合协议栈') }}</option>
                      <option value="system">{{ t('System · 系统协议栈') }}</option>
                      <option value="gvisor">{{ t('gVisor · 用户空间协议栈') }}</option>
                    </select>
                  </label>
                  <div class="desktop-proxy-permission">
                    <span v-if="platform.os==='windows'" :class="{'desktop-proxy-warning':!runtime.tun?.driver_installed}">{{ t(runtime.tun?.driver_installed?'Wintun 已就绪':'Wintun 缺失') }}</span>
                    <span v-if="runtime.tun?.helper">{{ t('管理员助手已连接') }}</span>
                    <span v-else-if="runtime.tun?.admin">{{ t('当前已具备 TUN 权限') }}</span>
                    <button v-else-if="runtimeReady&&!nativeCoreUnavailable" type="button" class="desk-btn" :disabled="!!busy" @click="elevate"><ShieldCheck :size="15"/>{{ t('请求管理员权限') }}</button>
                  </div>
                </template>
                <p v-if="(proxyMode==='tun'||runtime.tun?.enabled)&&runtime.tun?.conflicts.length" class="inline-note" role="status">{{ t('其他内核运行中：{0}。启用 TUN 前请先关闭，以避免路由冲突。', [runtime.tun.conflicts.join('、')]) }}</p>
              </div>

              <h3 class="local-head">{{t("本地连接")}}</h3><div class="desktop-proxy-fields desktop-proxy-addresses">
                <ProxyPortSettings compact :busy="!!busy||!runtimeReady" :running="runtime.running" :port="mixedPort" @changed="clientSettingsChanged" @dirty="portSettingsDirty=$event" @notice="notify"/>
                <div v-if="!nativeCoreUnavailable" class="desktop-proxy-row">
                  <span>{{ t('代理地址') }}<small>{{t('当前系统代理')}} · {{runtime.proxy.enabled?runtime.proxy.server:t('未启用')}}</small></span>
                  <div class="proxy-address"><code>http://127.0.0.1:{{ runtime.active?.mixed_port||mixedPort }}</code><button type="button" class="desk-text-btn" @click="copyProxy" :aria-label="t('复制')"><Copy :size="15"/></button></div>
                </div>
                <p v-else class="desktop-proxy-note">{{ t('端口仅作为配置保存，当前不会启动代理监听。') }}</p>
              </div>

              <p v-if="!runtime.running&&runtime.events.some(event=>event.message==='系统代理恢复失败，请检查系统代理状态')" class="desk-alert error" role="status">{{ t('系统代理恢复失败，请检查系统代理状态') }}</p>
              <h3 class="local-head">{{t("运行控制")}}</h3><div class="desktop-proxy-actions"><div class="control-title">Mihomo {{t("内核")}}<small>{{actualMode}} · {{current?.title||"—"}}</small></div>
                <span v-if="busy==='apply'||applyFailed||needsApply" class="desktop-proxy-note" role="status">{{ configStatus }}</span>
                <button v-if="runtime.running||busy==='apply'||busy==='stop'" type="button" class="desk-btn" :disabled="!!busy&&busy!=='apply'" @click="stop"><Square :size="15"/>{{ busy==='stop'?t('正在停止…'):t('停止内核') }}</button>
                <button v-else type="button" class="desk-btn primary" :disabled="!!busy||editorDirty||!selected||nativeCoreUnavailable||!runtimeReady" @click="apply"><Power :size="15"/>{{ runtimeReady&&!applyFailed?t('启动内核'):applyLabel }}</button>
                <button v-if="runtime.running" type="button" class="desk-btn primary" :disabled="!!busy||editorDirty||!selected||nativeCoreUnavailable||!runtimeReady" @click="apply"><RefreshCw :size="15"/>{{ applyLabel }}</button>
              </div>
            </section>
            <section v-else class="desk-card settings-card local-runtime-card proxy-settings-card"><div class="section-head"><div><h2>{{ t("连接与代理") }}</h2><p>Mihomo<span v-if="platform.os"> · {{ platformLabel }}</span></p></div><Power :size="21"/></div><div class="proxy-settings-columns"><div class="proxy-mode-settings"><div class="setting-row"><div><strong>{{ t("接管模式") }}</strong><small>{{ t("当前实际状态：{0}。停止内核时尝试恢复代理与路由。", [actualMode]) }}</small></div></div><label class="desk-field launch-profile">{{ t('当前方案') }}<select :value="selected" :disabled="!!busy" @change="choose(($event.target as HTMLSelectElement).value)"><option v-if="!profiles.length" value="">{{ t('先导入订阅') }}</option><option v-for="p in profiles" :key="p.id" :value="p.id">{{ p.title }}</option></select></label>
              <p v-if="!isAndroid" class="mode-label">{{ t('接管方式') }}</p><div v-if="!isAndroid" class="mode-options" role="group" :aria-label="t('设置接管模式')"><button :class="{selected:proxyMode==='system'}" :disabled="!!busy" @click="selectMode('system')"><Globe2 :size="16"/><span>{{ t(runtime.proxy.supported?"系统代理":"仅代理端口") }}</span><Check v-if="proxyMode==='system'" :size="14"/></button><button :class="{selected:proxyMode==='tun'}" :disabled="!!busy||!runtime.tun?.supported" @click="selectMode('tun')"><ShieldCheck :size="16"/><span>{{ t("TUN 模式") }}</span><Check v-if="proxyMode==='tun'" :size="14"/></button></div><div v-if="!isAndroid" class="tun-settings"><label class="desk-field">{{ t("TUN 协议栈") }}<select v-model="tunStack" :disabled="!runtime.tun?.supported"><option value="mixed">{{ t("Mixed · 混合协议栈") }}</option><option value="system">{{ t("System · 系统协议栈") }}</option><option value="gvisor">{{ t("gVisor · 用户空间协议栈") }}</option></select></label><p v-if="runtime.tun?.conflicts.length" class="inline-note">{{ t("其他内核运行中：{0}。启用 TUN 前请先关闭，以避免路由冲突。", [runtime.tun.conflicts.join('、')]) }}</p><button v-if="runtime.tun?.supported&&!runtime.tun?.admin" class="desk-btn" :disabled="!!busy" @click="elevate"><ShieldCheck :size="15"/>{{ t("请求管理员权限") }}</button><p v-if="runtime.tun?.supported&&platform.os==='windows'" class="small-explanation">{{ t("驱动：{0} · 网卡名称 ClashStudio", [runtime.tun?.driver_installed?t("Wintun 已就绪"):t("Wintun 缺失")]) }}</p><p v-if="runtime.tun?.supported&&platform.os==='linux'" class="small-explanation">{{ t("Linux TUN 使用系统网络权限；授权保留在内核文件上，替换内核后需重新申请。") }}</p></div></div><div class="proxy-connection-settings"><ProxyPortSettings :running="runtime.running" :port="mixedPort" @changed="clientSettingsChanged" @dirty="portSettingsDirty=$event" @notice="notify"/><div v-if="!nativeCoreUnavailable" class="proxy-address"><code>http://127.0.0.1:{{ runtime.active?.mixed_port||mixedPort }}</code><button class="desk-text-btn" @click="copyProxy">{{ t("复制") }}</button></div><p v-if="nativeCoreUnavailable" class="small-explanation">{{ t("端口仅作为配置保存，当前不会启动代理监听。") }}</p><p v-else-if="isAndroid" class="small-explanation">{{ t("可在支持 HTTP / SOCKS 代理的应用中填写上方本地地址。") }}</p><p v-else class="small-explanation">{{ t("系统代理仅覆盖遵守系统代理设置的应用；也可在单个应用中填写上方地址。当前系统代理：{0}", [runtime.proxy.enabled?runtime.proxy.server:t("未启用")]) }}</p></div></div><p v-if="isAndroid" class="android-network-note">{{ nativeDevelopment?t("通过 Android VPN 接管流量；首次启动需要系统授权，局域网保持直连。"):validationBuild?t("代理内核与 VPN 尚不可用。"):t("安卓 VPN 服务尚未接入，当前仅提供本地代理端口。") }}</p><p v-else class="helper-status">{{ !runtime.tun?.supported?(runtime.proxy.supported?t("已支持系统代理自动接管；当前平台暂未开放 TUN。"):t("当前平台暂仅支持手动代理端口。")):runtime.tun?.helper?t("管理员助手已连接"):runtime.tun?.admin?t("当前已具备 TUN 权限"):t("TUN 权限按需申请，主窗口无需重启") }}</p><div class="config-actions"><button class="desk-btn primary" :disabled="!!busy||editorDirty||!selected||nativeCoreUnavailable||!runtimeReady" @click="apply">{{ applyLabel }}</button><button class="desk-btn danger" :disabled="(!!busy&&busy!=='apply')||(!runtime.running&&busy!=='apply')" @click="stop"><Power :size="15"/>{{ t("停止内核") }}</button></div></section></template></ClientSettings>
          </div>
          <RuntimeLogPanel v-if="isAndroid&&settingsTab==='logs'" :view-state="logView" @view-state="logView=$event" @ready="restoreScroll" :events="runtime.events" @notice="notify"/>
        </template>
        </div>
      </main>
    </div>

    <AndroidSelectMenu v-if="isAndroid"/>
    <nav v-if="isAndroid" class="mobile-navigation" :aria-label="t('主导航')" :style="{'--nav-index':mobileNavIndex,'--nav-count':mobileNav.length}">
      <span class="mobile-nav-thumb" aria-hidden="true"></span>
      <button v-for="item in mobileNav" :key="item.id" type="button" :class="{active:mobileSection===item.id}" :aria-current="mobileSection===item.id?'page':undefined" @click="go(item.id)"><span class="mobile-nav-icon"><component :is="item.icon" :size="22" :stroke-width="mobileSection===item.id?2.3:1.8"/></span><span>{{ item.id==='settings'?t('设置'):item.label }}</span></button>
    </nav>

    <AppDialog class="subscription-import-dialog" v-model="importOpen" :title="t('导入订阅')" :description="isAndroid?undefined:t('订阅与修改记录保存在本机独立数据目录。')" :dirty="importDirty" :busy="!!busy||qrBusy" close-label="关闭导入" initial-focus="#import-profile-name" @closed="resetImport"><form id="import-profile-form" @submit.prevent="importProfile()"><div class="modal-tabs import-method-tabs" role="group" :aria-label="t('订阅方式')"><button type="button" :class="{active:importType==='url'}" :aria-pressed="importType==='url'" @click="importType='url'">{{ t("订阅链接") }}</button><button type="button" :class="{active:importType==='file'}" :aria-pressed="importType==='file'" @click="importType='file'">{{ t("YAML 文件") }}</button><button v-if="isAndroid" type="button" :class="{active:importType==='qr'}" :aria-pressed="importType==='qr'" @click="importType='qr'">{{ t("二维码订阅") }}</button></div><div v-if="importType==='qr'" class="qr-import-options"><p class="page-caption">{{ t("扫码需相机授权；照片仅访问所选图片。识别后请确认链接。") }}</p><div class="heading-buttons"><button type="button" class="desk-btn" :disabled="qrBusy" @click="readQr('camera')">{{ t("相机扫码") }}</button><button type="button" class="desk-btn" :disabled="qrBusy" @click="readQr('photo')">{{ t("从照片识别") }}</button><button type="button" class="desk-text-btn" :disabled="qrBusy" @click="openAppPermissions">{{ t("权限设置") }}</button></div><p v-if="qrBusy" role="status">{{ t("请在系统界面完成识别，或返回取消。") }}</p></div><label class="desk-field">{{ t("名称") }}<input id="import-profile-name" v-model="importName" required maxlength="100" :placeholder="t('例如：我的日常配置')"/></label><label v-if="importType!=='file'" class="desk-field">{{ t("订阅 URL") }}<input v-model="importUrl" type="url" required placeholder="https://…" autocomplete="off"/></label><template v-else><label class="file-import"><FileCode2 :size="22"/><span>{{ t("选择 YAML 文件") }}</span><input type="file" accept=".yaml,.yml,text/yaml" @change="readFile"/></label><label class="desk-field">{{ t("或粘贴 YAML") }}<textarea v-model="importYaml" required rows="6" placeholder="proxies: …"></textarea></label></template><div v-if="importError" class="desk-alert error">{{ message(importError) }}</div></form><template #footer><div class="modal-actions"><button type="button" class="desk-text-btn" :disabled="!!busy" @click="importProfile(true)">{{ t("载入示例") }}</button><button type="submit" form="import-profile-form" class="desk-btn primary" :disabled="!!busy||qrBusy"><Loader2 v-if="busy" class="rotate" :size="15"/>{{ t("导入配置") }}</button></div></template></AppDialog>

    <AppDialog v-model="moduleOpen" class="wide" :title="t('编辑分流模块')" :description="t('多个条件按“任一匹配”生效；模块优先级由方案排序决定。')" :dirty="moduleDirty" :busy="!!busy" close-label="关闭模块编辑" initial-focus="#module-name"><form id="module-edit-form" @submit.prevent="saveModule"><div class="form-columns"><label class="desk-field">{{ t("模块名称") }}<input id="module-name" v-model="moduleDraft.name" required maxlength="100" :placeholder="t('例如：工作应用专线')"/></label><label class="desk-field">{{ t("目标出口") }}<select v-model="moduleDraft.target" :aria-label="t('目标出口')"><option v-for="target in targets" :key="target" :value="target">{{ target }}</option></select></label></div><div class="setting-row"><div><strong>{{ t("严格出口审查") }}</strong><small>{{ t("拒绝直连、动态成员及无法完整审查的出口链。") }}</small></div><button type="button" :class="['desk-switch',{on:moduleDraft.strict}]" role="switch" :aria-checked="moduleDraft.strict" @click="moduleDraft.strict=!moduleDraft.strict"><span></span></button></div><div class="match-heading"><strong>{{ t("匹配条件") }}</strong><button type="button" class="desk-text-btn" @click="moduleDraft.matches.push({kind:'DOMAIN-SUFFIX',value:''})"><Plus :size="14"/>{{ t("添加条件") }}</button></div><div class="match-editor"><div v-for="(match,i) in moduleDraft.matches" :key="i" class="match-row"><select v-model="match.kind" :aria-label="t('匹配类型')"><option v-for="kind in ['DOMAIN-SUFFIX','DOMAIN','PROCESS-NAME','PROCESS-PATH','IP-CIDR','IP-CIDR6']" :key="kind" :value="kind">{{ kind }}</option></select><input v-model="match.value" required :aria-label="t('匹配值')" :placeholder="match.kind==='PROCESS-NAME'?'example.exe':match.kind==='DOMAIN-SUFFIX'?'example.com':t('填写完整匹配值')"/><button type="button" class="desk-icon-btn danger" :aria-label="t('移除条件')" :disabled="moduleDraft.matches.length===1" @click="moduleDraft.matches.splice(i,1)"><X :size="16"/></button></div></div><div v-if="moduleError" class="desk-alert error">{{ message(moduleError) }}</div></form><template #footer><div class="modal-actions"><span class="small-explanation">{{ t("保存模块后，在方案中启用，再应用到内核。") }}</span><button type="submit" form="module-edit-form" class="desk-btn primary" :disabled="!!busy">{{ t("保存模块") }}</button></div></template></AppDialog>
    <Transition name="toast"><div v-if="notice" :class="['desk-toast',{failed:noticeError}]" role="status"><CircleHelp v-if="noticeError" :size="18"/><Check v-else :size="18"/><span>{{ message(notice) }}</span><button :aria-label="t('关闭提示')" @click="notice=''"><X :size="14"/></button></div></Transition>
  </div>
</template>
