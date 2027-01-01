const {test}=require('node:test')
const assert=require('node:assert/strict')
const fs=require('node:fs')
const path=require('node:path')
const vm=require('node:vm')
const ts=require('typescript')
const Vue=require('vue')
const {parse}=require('vue/compiler-sfc')
const root=path.resolve(__dirname,'../src')
const clone=value=>JSON.parse(JSON.stringify(value))
const tick=()=>new Promise(setImmediate)

// Execute the actual setup functions with Vue reactivity and controlled I/O.
// Browser rendering and native networking are separate acceptance checks.
function moduleUnderTest(name,overrides={},globals={}){
  const exports={}
  const context=vm.createContext({exports,console,Promise,Error,JSON,Number,Math,Date,Set,Map,setTimeout,clearTimeout,...globals,
    require:id=>Object.hasOwn(overrides,id)?overrides[id]:require(id)})
  const source=fs.readFileSync(path.join(root,name),'utf8')
  vm.runInContext(ts.transpileModule(source,{compilerOptions:{module:ts.ModuleKind.CommonJS,target:ts.ScriptTarget.ES2022}}).outputText,context,{filename:name})
  return exports
}
function setup(name,props,api,bindings,extra={}){
  const events=[]
  const {descriptor}=parse(fs.readFileSync(path.join(root,name),'utf8'))
  const source=descriptor.scriptSetup.content.replace(/^import .*$/gm,'')
  const scope=Vue.effectScope()
  const context=vm.createContext({...Vue,console,JSON,Number,Math,Date,Set,Map,Promise,
    setTimeout:()=>1,clearTimeout:()=>{},setInterval:()=>1,clearInterval:()=>{},
    onMounted:()=>{},onUnmounted:()=>{},useId:()=> 'fixture',defineProps:()=>props,defineEmits:()=>((...args)=>events.push(args)),
    api,inactive:()=>false,t:s=>s,message:s=>s,locale:Vue.ref('en'),isDesktop:false,confirmDialog:async()=>true,...extra})
  scope.run(()=>vm.runInContext(ts.transpileModule(source+'\nglobalThis.bindings={'+bindings+'};',{
    compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.None}}).outputText,context,{filename:name}))
  return {...context.bindings,events,dispose:()=>scope.stop()}
}
function settingsBackend(){
  let state={allow_lan:false,ipv6:false,mixed_port:17890,lan_auth:false,lan_username:'',lan_password:'',dns_override:{enabled:false,mode:'fake-ip',nameserver:[],fallback:[],bootstrap:[],proxy_nameserver:[],fake_ip_filter:[]}}
  const api=async(url,method,body)=>{if(method==='PUT')state=clone(body);return {settings:clone(state),lan_addresses:[],core_version:'mock',geodata:{busy:false}}}
  return {api,get:()=>state}
}
test('saving a network draft preserves the separately saved port',async()=>{
  const backend=settingsBackend(),{saveClientSettings}=moduleUnderTest('client-settings.ts',{'./api':{api:backend.api}})
  const props=Vue.reactive({port:17890,running:false})
  const network=setup('ClientSettings.vue',props,backend.api,'load,form,dirty,save',{saveClientSettings})
  const port=setup('ProxyPortSettings.vue',props,backend.api,'port,save',{saveClientSettings})
  try{
    await network.load();network.form.value.ipv6=true;await Vue.nextTick()
    port.port.value=18900;await port.save();props.port=18900;await Vue.nextTick()
    await network.save();assert.equal(backend.get().mixed_port,18900);assert.equal(backend.get().ipv6,true)
    assert.equal(network.dirty.value,false)
  }finally{network.dispose();port.dispose()}
})

test('concurrent settings saves merge in order and a rejected save does not poison the queue',async()=>{
  const backend=settingsBackend();let fail=true
  const api=async(...args)=>{if(args[1]==='PUT'&&fail){fail=false;throw Error('failed once')}await tick();return backend.api(...args)}
  const {saveClientSettings}=moduleUnderTest('client-settings.ts',{'./api':{api}})
  await assert.rejects(saveClientSettings({mixed_port:19000}),/failed once/)
  const changes={ipv6:true};const a=saveClientSettings(changes);changes.ipv6=false
  const b=saveClientSettings({mixed_port:19001});await Promise.all([a,b])
  assert.equal(backend.get().ipv6,true);assert.equal(backend.get().mixed_port,19001)
})

test('desktop string rejection becomes a visible structured error; HTTP errors retain details',async()=>{
  const {api}=moduleUnderTest('api.ts',{'./android':{},'@tauri-apps/api/core':{invoke:()=>Promise.reject('backend unavailable')}},
    {window:{__TAURI_INTERNALS__:{}},navigator:{userAgent:'audit'}})
  await assert.rejects(api('/api/client/settings'),error=>error.message==='backend unavailable'&&error.code==='TRANSPORT_ERROR'&&error.retryable)
  const browser=moduleUnderTest('api.ts',{'./android':{}},{window:{},navigator:{userAgent:'audit'},fetch:async()=>({status:409,json:async()=>({error:{message:'conflict',code:'CONFLICT',retryable:false,operation_id:'op-1'}})})})
  await assert.rejects(browser.api('/api/test'),error=>error.status===409&&error.code==='CONFLICT'&&error.operationId==='op-1'&&!error.retryable)
})

test('file refresh targets the original subscription, honors cancel and checks file size',async()=>{
  const calls=[],notices=[],input={click(){}}
  const {useSubscriptionActions}=moduleUnderTest('subscriptionActions.ts',{
    './api':{api:async(...args)=>{calls.push(clone(args));return {}}},
    './i18n':{t:s=>s}
  },{document:{createElement:()=>input}})
  const ctx=useSubscriptionActions(()=>false,async()=>{},(...args)=>notices.push(args),(_,fn)=>fn(),async()=>true)
  await ctx.refreshProfile({id:'b',revision:9,source_type:'file'})
  input.files=[]
  await input.onchange()
  input.files=[{size:8388609}]
  await input.onchange()
  assert.equal(notices[0][1],true)
  assert.equal(calls.length,0)
  input.files=[{size:10,text:async()=>'rules: []'}]
  await input.onchange()
  await ctx.refreshProfile({id:'a',revision:2,source_type:'url'})
  assert.deepEqual(calls,[['/api/subscriptions/b/refresh','POST',{revision:9,yaml:'rules: []'}],['/api/subscriptions/a/refresh','POST',{revision:2}]])
})

test('stop invalidates both the preview and a late apply response',async()=>{
  for(const waiting of ['preview','apply']){
    let release
    const delayed=new Promise(resolve=>release=resolve),calls=[],notes=[]
    const state={running:false},preview={profile_revision:2,workspace_revision:3,errors:[]}
    const {useRuntimeActions}=moduleUnderTest('runtimeActions.ts',{
      './i18n':{t:s=>s},'./api':{lifecycle:async url=>{
        calls.push(url)
        if(url.endsWith('stop'))return state
        return delayed
      }}
    })
    const runtime=Vue.ref(state),f=Vue.ref(false)
    const c=useRuntimeActions({runtime,editorDirty:f,applyFailed:Vue.ref(false),selected:Vue.ref('A'),
      mixedPort:Vue.ref(17890),runtimeReady:Vue.ref(true),tunStack:Vue.ref('mixed'),
      effectiveProxyMode:Vue.ref('system'),isAndroid:f,perform:(_,fn)=>fn(),notify:s=>notes.push(s),
      runtimeError:Vue.ref(''),poll:async()=>{},refreshPreview:async()=>waiting==='preview'?delayed:preview})
    const pending=c.apply()
    await tick()
    await c.stop()
    release(waiting==='preview'?preview:{running:true,active:{profile_id:'A',revision:2,workspace_revision:3}})
    await pending
    assert.equal(runtime.value.running,false)
    assert.equal(calls.at(-1),'/api/client/runtime/stop')
    assert.equal(notes.length,1)
  }
})
test('preview tokens reject out-of-order results and catalog freshness includes both revisions',()=>{
  const {createRequestGate,catalogFresh}=moduleUnderTest('requestState.ts')
  const gate=createRequestGate(),first=gate.next(),second=gate.next()
  assert.equal(first(),false);assert.equal(second(),true)
  const entry={key:'x',profile_revision:1,workspace_revision:2}
  assert.equal(catalogFresh(entry,1,2,120,true),true)
  assert.equal(catalogFresh(entry,2,2,120,true),false)
  assert.equal(catalogFresh(entry,1,3,120,true),false)
  assert.equal(catalogFresh(entry,1,2,5100,true),false)
})
test('failed refresh reloads metadata and recovery requires confirmation and revision',async()=>{
  const calls=[];let loaded=0,ok=false
  const {useSubscriptionActions}=moduleUnderTest('subscriptionActions.ts',{
    './i18n':{t:s=>s},'./api':{api:async(path,method,body)=>{
      calls.push([path,method,body])
      if(path.endsWith('/refresh'))throw new Error('bad source')
      if(path.endsWith('/history'))return [{id:4}]
      return {}
    }}})
  const actions=useSubscriptionActions(()=>false,async()=>{loaded++},()=>{},(_,f)=>f(),async()=>ok)
  const p={id:'A',revision:2,source_type:'url'}
  await assert.rejects(actions.refreshProfile(p),/bad source/)
  assert.equal(loaded,1)
  await actions.recover(p,true);assert.equal(calls.length,1)
  ok=true;p.revision++
  await actions.recover(p,false)
  assert.equal(calls.at(-1)[0],'/api/subscriptions/A/history/4/restore')
  assert.equal(calls.at(-1)[2].revision,3)
  await actions.recover(p,true)
  assert.equal(calls.at(-1)[0],'/api/subscriptions/A/edits')
  assert.equal(calls.at(-1)[2].revision,3)
})
test('lifecycle timeout requests cancellation of the active apply job',async()=>{
  const calls=[]
  const {lifecycle}=moduleUnderTest('api.ts',{'./android':{}},{
    navigator:{userAgent:'test'},window:{},fetch:async(url,init)=>{
      calls.push([url,init?.method])
      return {ok:true,status:200,json:async()=>({operation_id:'abc',phase:'running'}),text:async()=>'{"operation_id":"abc","phase":"running"}'}
    },setTimeout:(fn,ms)=>setTimeout(fn,ms===250?100:5)})
  await assert.rejects(lifecycle('/api/client/runtime/apply',{}),e=>e.code==='OPERATION_TIMEOUT')
  assert.equal(calls.at(-1)[1],'DELETE')
})

test('stale apply cannot unlock a later apply after stop',async()=>{
  const {createActionRunner}=moduleUnderTest('actionRunner.ts')
  const busy={value:''},errors=[]
  let endFirst,endNext,epochs=0
  const run=createActionRunner(busy,()=>epochs++,e=>errors.push(e))
  const first=run('apply',()=>new Promise((resolve,reject)=>{endFirst=reject}))
  await run('stop',async()=>{})
  const next=run('apply',()=>new Promise(resolve=>{endNext=resolve}))
  endFirst(new Error('obsolete'))
  await first
  assert.equal(busy.value,'apply')
  assert.equal(epochs,4)
  assert.deepEqual(errors,[])
  endNext()
  await next
  assert.equal(busy.value,'')
})
test('bootstrap retries all context reads after platform failure',async()=>{
  const calls=[]
  const {readClientContext}=moduleUnderTest('clientBootstrap.ts',{'./api':{api:async url=>{
    calls.push(url)
    if(url.endsWith('/platform')&&calls.length===3)throw new Error('offline')
    return {settings:{mixed_port:1234}}
  }}})
  await assert.rejects(readClientContext(),/offline/)
  assert.equal((await readClientContext()).port,1234)
  assert.deepEqual(calls.slice(0,3),calls.slice(3))
})
test('single group restores its filter and switches profile selection',async()=>{
  const vue=require('vue'),store=new Map()
  const {useProxyGroups}=moduleUnderTest('useProxyGroups.ts',{vue},{
    localStorage:{getItem:k=>store.get(k),setItem:(k,v)=>store.set(k,v)},
    document:{querySelector:()=>null}})
  const profile=vue.ref('A'),query=vue.ref('hk')
  const tabs=useProxyGroups(vue.ref([{name:'one'},{name:'two'}]),()=>profile.value,query,vue.ref(false),vue.ref('original'))
  tabs.select('two')
  assert.equal(query.value,'')
  tabs.select('one')
  assert.equal(query.value,'hk')
  tabs.select('two')
  profile.value='B'
  await vue.nextTick()
  assert.equal(tabs.active.value.name,'one')
  profile.value='A'
  await vue.nextTick()
  assert.equal(tabs.active.value.name,'two')
})
