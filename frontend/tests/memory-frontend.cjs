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
const tick=()=>new Promise(resolve=>setImmediate(resolve))

// Executes the real <script setup> block with Vue reactivity and controlled I/O.
function setup(name,props,api,bindings,extra={}){
  const events=[]
  const {descriptor}=parse(fs.readFileSync(path.join(root,name),'utf8'))
  const source=descriptor.scriptSetup.content.replace(/^import .*$/gm,'')
  const scope=Vue.effectScope()
  const context=vm.createContext({...Vue,console,JSON,Number,Math,Date,Set,Map,Promise,Intl,URL,
    setTimeout:()=>1,clearTimeout:()=>{},setInterval:()=>1,clearInterval:()=>{},
    document:{hidden:false,addEventListener(){},removeEventListener(){},querySelector(){return null}},
    performance:{now:()=>0},
    localStorage:{getItem:()=>null,setItem(){}},
    navigator:{clipboard:{writeText:async()=>{}},languages:['zh-CN'],language:'zh-CN'},
    matchMedia:()=>({matches:false}),
    onMounted:()=>{},onUnmounted:()=>{},defineProps:()=>props,defineEmits:()=>((...args)=>events.push(args)),
    api,ApiError:class ApiError extends Error{},t:s=>s,message:s=>s,locale:Vue.ref('zh-CN'),isDesktop:false,confirmDialog:async()=>true,...extra})
  const idle=fs.readFileSync(path.join(root,'desktopIdle.ts'),'utf8').replace('export function','function')
  scope.run(()=>vm.runInContext(ts.transpileModule(idle+'\n'+source+'\nglobalThis.bindings={'+bindings+'};',{
    compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.None}}).outputText,context,{filename:name}))
  return {...context.bindings,events,dispose:()=>scope.stop()}
}

const connection=(id)=>({id,metadata:{host:`h-${id}.invalid`,destinationIP:'127.0.0.1',destinationPort:'443',process:'app'},rule:'MATCH',rulePayload:'',chains:['G','DIRECT'],upload:1,download:2})

test('compact-only proxy mode ignores old card preferences and emits compact state',async()=>{
  const props=Vue.reactive({proxies:{},busy:false,pending:{},sessionKey:'s',profileId:'a',profileRevision:1,workspaceRevision:1,live:false,hasProviders:false,compactOnly:true,viewState:{search:'',availableOnly:false,sort:'original',view:'cards',benchmarkOpen:false,endpoint:'cloudflare'}})
  const panel=setup('ProxyPanel.vue',props,async()=>{},'compactView,view,search')
  try{
    assert.equal(panel.compactView.value,true)
    panel.search.value='test';await Vue.nextTick()
    assert.equal(panel.events.filter(event=>event[0]==='viewState').at(-1)[1].view,'compact')
    props.profileId='b';await Vue.nextTick()
    assert.equal(panel.compactView.value,true)
    props.compactOnly=false;await Vue.nextTick()
    assert.equal(panel.compactView.value,false)
  }finally{panel.dispose()}
})

test('memory card uses private resident RAM, preserves missing values and old backend semantics',async()=>{
  const panel=setup('ResourceMemory.vue',{},async()=>{},'sample,privateWorking,ramBytes,ramStatus')
  try{
    panel.sample.value={ram_method:'private_working_set_sum',private_working_set_total_bytes:175.7,
      private_working_set_status:'ok',total_bytes:459.9,private_total_bytes:415.7,status:'ok'}
    assert.equal(panel.ramBytes.value,175.7)
    assert.equal(panel.privateWorking.value,true)
    panel.sample.value={...panel.sample.value,private_working_set_total_bytes:null,private_working_set_status:'unavailable'}
    assert.equal(panel.ramBytes.value,null)
    assert.equal(panel.ramStatus.value,'unavailable')
    panel.sample.value={total_bytes:459.9,status:'partial'}
    assert.equal(panel.ramBytes.value,459.9)
    assert.equal(panel.privateWorking.value,false)
    assert.equal(panel.ramStatus.value,'partial')
  }finally{panel.dispose()}
})

test('Linux PSS is used directly and missing samples stay unavailable',async()=>{
  const panel=setup('ResourceMemory.vue',{},async()=>{},'sample,pss,privateWorking,ramBytes,ramStatus')
  try{
    panel.sample.value={method:'pss_sum',ram_method:'pss_sum',total_bytes:1024,status:'partial'}
    assert.equal(panel.pss.value,true)
    assert.equal(panel.privateWorking.value,false)
    assert.equal(panel.ramBytes.value,1024)
    assert.equal(panel.ramStatus.value,'partial')
    panel.sample.value={method:'pss_sum',ram_method:'pss_sum',total_bytes:null,status:'unavailable'}
    assert.equal(panel.ramBytes.value,null)
    assert.equal(panel.ramStatus.value,'unavailable')
  }finally{panel.dispose()}
})

test('PSS view renders grouped PSS without RSS or private memory details',async()=>{
  const {renderToString}=require('vue/server-renderer')
  const {descriptor}=parse(fs.readFileSync(path.join(root,'ResourceMemoryView.vue'),'utf8'))
  const script=setup('ResourceMemoryView.vue',{},async()=>{},'labels,mb')
  const props={sample:{status:'partial',total_bytes:1024**2,private_total_bytes:99*1024**2,
    processes:[{kind:'desktop',bytes:1024**2,process_count:1,unreadable_count:0}]},
    failed:false,privateLabel:'私有提交合计',privateWorking:false,pss:true,ramBytes:1024**2,ramStatus:'partial'}
  try{
    const icon={render:()=>null}
    const component={components:{MemoryStick:icon,ChevronDown:icon,RefreshCw:icon},
      setup:()=>({...props,labels:script.labels,mb:script.mb,t:s=>s}),render:Vue.compile(descriptor.template.content)}
    const html=await renderToString(Vue.createSSRApp(component))
    assert.match(html,/PSS/)
    assert.match(html,/桌面宿主/)
    assert.match(html,/1\.0/)
    assert.doesNotMatch(html,/私有提交合计|匿名驻留合计|工作集合计|独占|99\.0/)
  }finally{script.dispose()}
})

test('connection panel resume releases the paused snapshot',async()=>{
  const connections=[connection('1'),connection('2'),connection('3')]
  const panel=setup('ConnectionPanel.vue',{connections,sampledAt:1,running:true,busy:false,active:true,configKey:'',appLabels:{}},async()=>{},'paused,frozen,togglePause,data')
  try{
    panel.togglePause();await Vue.nextTick()
    assert.equal(panel.paused.value,true)
    assert.equal(panel.frozen.value.length,3)
    assert.notEqual(panel.frozen.value,connections)
    assert.equal(panel.frozen.value[0],connections[0])
    assert.ok(panel.events.some(([key,value])=>key==='pause'&&value))
    panel.togglePause();await Vue.nextTick()
    assert.equal(panel.paused.value,false)
    assert.equal(panel.frozen.value.length,0)
    assert.equal(panel.data.value,connections)
    assert.ok(panel.events.some(([key,value])=>key==='pause'&&!value))
  }finally{panel.dispose()}
})

test('connection panel keeps an active pause snapshot',async()=>{
  const connections=[connection('1')]
  const panel=setup('ConnectionPanel.vue',{connections,sampledAt:1,running:true,busy:false,active:true,configKey:'',appLabels:{}},async()=>{},'paused,frozen,togglePause,data')
  try{
    panel.togglePause();await Vue.nextTick()
    assert.equal(panel.data.value.length,1)
    assert.notEqual(panel.data.value,connections)
  }finally{panel.dispose()}
})

test('leaving connections releases the paused payload and selected detail',async()=>{
  const props=Vue.reactive({connections:[connection('1')],sampledAt:1,running:true,busy:false,active:true,configKey:'',appLabels:{}})
  const panel=setup('ConnectionPanel.vue',props,async()=>{},'paused,frozen,togglePause,snapshot,selectedId,query')
  try{
    panel.togglePause();panel.snapshot.value=connection('1');panel.selectedId.value='1';panel.query.value='filter'
    await Vue.nextTick()
    props.active=false
    await Vue.nextTick()
    assert.equal(panel.paused.value,false)
    assert.equal(panel.frozen.value.length,0)
    assert.equal(panel.snapshot.value,null)
    assert.equal(panel.selectedId.value,'')
    assert.equal(panel.query.value,'filter')
  }finally{panel.dispose()}
})

function proxyFixture(groups,members){
  const proxies={}
  for(let g=0;g<groups;g++){
    proxies[`G${g}`]={name:`G${g}`,type:'Selector',all:[],now:'node-0'}
    for(let i=0;i<members;i++){
      const name=`node-${i}`
      if(!proxies[name])proxies[name]={name,type:'ss'}
      proxies[`G${g}`].all.push(name)
    }
  }
  return proxies
}

function proxyProps(proxies){
  return {proxies,busy:false,pending:{},sessionKey:'k',profileId:'p',profileRevision:1,workspaceRevision:1,live:true,hasProviders:false,benchmarkAvailable:true}
}

test('proxy panel pages each group and applies a strict global render budget',async()=>{
  const panel=setup('ProxyPanel.vue',proxyProps(proxyFixture(2,250)),async()=>{},
    'groupLimit,groupPages,groupPage,groupPageCount,moveGroupPage,visibleGroups,members,foldAll,isCollapsed,fold')
  try{
    assert.equal(panel.isCollapsed('G0'),true)
    assert.equal(panel.groupLimit('G0'),0)
    panel.fold('G0');await Vue.nextTick()
    assert.equal(panel.isCollapsed('G0'),false)
    panel.foldAll(false);await Vue.nextTick()
    const names=panel.visibleGroups.value[0].names
    assert.equal(panel.groupLimit('G0'),100)
    assert.equal(panel.groupPage(names,'G0').length,100)
    assert.equal(panel.groupPageCount(names,'G0'),3)
    panel.moveGroupPage(names,'G0',1);await Vue.nextTick()
    assert.equal(panel.groupPage(names,'G0')[0],'node-100')
  }finally{panel.dispose()}

  const budget=(groups,members)=>{
    const panel=setup('ProxyPanel.vue',proxyProps(proxyFixture(groups,members)),async()=>{},
      'groupLimit,groupPage,visibleGroups,foldAll')
    try{
      panel.foldAll(false)
      const items=panel.visibleGroups.value
      const rendered=items.reduce((sum,item)=>sum+panel.groupPage(item.names,item.group.name).length,0)
      const empty=items.filter(item=>panel.groupLimit(item.group.name)===0).length
      return {rendered,empty,items:items.length}
    }finally{panel.dispose()}
  }
  assert.deepEqual(budget(16,100),{rendered:300,empty:0,items:16})
  assert.deepEqual(budget(30,100),{rendered:300,empty:0,items:30})
  assert.deepEqual(budget(400,5),{rendered:300,empty:100,items:400})
})

test('floating proxy test button measures all nodes without opening the options panel',async()=>{
  const calls=[]
  const api=async(path,method,body)=>{
    calls.push({path,body})
    return {name:body.name,endpoint:body.endpoint,status:'ok',delay_ms:100,checked_at:new Date().toISOString()}
  }
  const panel=setup('ProxyPanel.vue',proxyProps(proxyFixture(1,3)),api,
    'testAll,testing,results,allNodes,inFlight,benchmarkOpen,completed,total')
  try{
    assert.equal(panel.benchmarkOpen.value,false)
    await panel.testAll()
    assert.equal(panel.testing.value,false)
    assert.equal(panel.benchmarkOpen.value,false)
    assert.equal(calls.filter(call=>call.path==='/api/client/runtime/delay').length,3)
    for(const name of panel.allNodes.value)assert.equal(panel.results.value[name].status,'ok')
    assert.equal(panel.completed.value,3)
    assert.equal(panel.total.value,3)
  }finally{panel.dispose()}
})

test('network dashboard slows sampling outside the overview page',async()=>{
  const delays=[]
  const clock={setTimeout:(fn,ms)=>{delays.push(ms);return 1}}
  const home=setup('NetworkDashboard.vue',{running:true,configKey:'',active:true},async()=>{},'schedule,counter',clock)
  try{home.counter.value.running=true;home.schedule();assert.equal(delays.at(-1),1000)}finally{home.dispose()}
  delays.length=0
  const elsewhere=setup('NetworkDashboard.vue',{running:true,configKey:'',active:false},async()=>{},'schedule,counter',clock)
  try{elsewhere.counter.value.running=true;elsewhere.schedule();assert.equal(delays.at(-1),5000)}finally{elsewhere.dispose()}
})

test('group fold preferences are isolated by profile and new groups stay folded',async()=>{
  const saved=new Map()
  const props=Vue.reactive(proxyProps(proxyFixture(2,10)))
  const panel=setup('ProxyPanel.vue',props,async()=>{},'isCollapsed,fold',{
    localStorage:{getItem:key=>saved.get(key)||null,setItem:(key,value)=>saved.set(key,value)}
  })
  try{
    assert.equal(panel.isCollapsed('G0'),true)
    panel.fold('G0')
    assert.equal(panel.isCollapsed('G0'),false)
    props.profileId='second';await Vue.nextTick()
    assert.equal(panel.isCollapsed('G0'),true)
    panel.fold('G1')
    props.profileId='p';await Vue.nextTick()
    assert.equal(panel.isCollapsed('G0'),false)
    assert.equal(panel.isCollapsed('G1'),true)
    assert.equal(panel.isCollapsed('new group'),true)
  }finally{panel.dispose()}
})

test('network dashboard keeps chart history only on the overview page',async()=>{
  const run=async(active)=>{
    let now=0,upload=100
    const api=async()=>({running:true,session:'s',upload,download:200,sampled_at:Date.now()/1000,connections:1})
    const dash=setup('NetworkDashboard.vue',{running:true,configKey:'',active},api,'sample,samples',
      {performance:{now:()=>now}})
    try{
      await dash.sample()
      now=1000;upload=200
      await dash.sample()
      return dash.samples.value.length
    }finally{dash.dispose()}
  }
  assert.equal(await run(true),1)
  assert.equal(await run(false),0)
})

test('probe concurrency defaults and bounds, dedupe, failures and cancellation over 240 nodes',async()=>{
  for(const mobile of [false,true]){
    for(const max of [false,true]){
      let active=0,peak=0,calls=[];
      const panel=setup('ProxyPanel.vue',{...proxyProps(proxyFixture(3,240)),compactOnly:mobile},async(path,method,body)=>{
        assert.equal(path,'/api/client/runtime/delay');calls.push(body.name);
        active++;peak=Math.max(peak,active);await tick();active--;
        const n=Number(body.name.slice(5));
        if(n%7===0)throw new Error('fixture transport timeout')
        return {status:n%5===0?'unreachable':'ok',delay_ms:50,checked_at:''}
      },'measure,allNodes,concurrency,concurrencyOptions,completed,testing,inFlight,results');
      try{
        const defaultLimit=mobile?8:12;
        assert.equal(panel.concurrency.value,defaultLimit);
        if(max)panel.concurrency.value=mobile?12:16;
        await panel.measure([...panel.allNodes.value,...panel.allNodes.value]);
        assert.equal(peak,max?(mobile?12:16):defaultLimit);
        assert.equal(new Set(calls).size,240);assert.equal(calls.length,240);
        assert.equal(panel.completed.value,240);assert.equal(panel.inFlight.value,0);
        assert.equal(panel.results.value['node-0'].status,'failed');
        assert.equal(panel.results.value['node-5'].status,'unreachable');
        assert.equal(panel.results.value['node-6'].status,'ok');
      }finally{panel.dispose()}
    }
  }
  let releases=[],calls=0;
  const panel=setup('ProxyPanel.vue',proxyProps(proxyFixture(1,240)),async()=>{calls++;return new Promise(resolve=>releases.push(()=>resolve({status:'ok',delay_ms:5})))},'testAll,cancel,results,inFlight,testing');
  try{
    const run=panel.testAll();await tick();assert.equal(calls,12);
    panel.cancel();assert.equal(panel.testing.value,false);assert.equal(panel.inFlight.value,12);
    await panel.testAll();assert.equal(calls,12);
    releases.forEach(f=>f());await run;assert.equal(panel.inFlight.value,0);
    assert.equal(Object.values(panel.results.value).filter(r=>r.status==='cancelled').length,240);
    assert.equal(calls,12);
  }finally{panel.dispose()}
});

// Mount the real strategy-group template with Vue's renderer, rather than
// checking only script refs. Shared nodes must have independent DOM instances.
test('all strategy groups render the final latency of shared nodes',async()=>{
  const props=Vue.reactive(proxyProps(proxyFixture(3,4)))
  const pending=new Map()
  const panel=setup('ProxyPanel.vue',props,async(path,method,body)=>{
    assert.equal(path,'/api/client/runtime/delay')
    return new Promise(resolve=>pending.set(body.name,resolve))
  },'props,emit,tabs,signal,region,visibleGroups,compactView,isCollapsed,fold,leaves,groupPage,groupLimit,groupPageCount,groupPageIndex,moveGroupPage,isNode,results,color,label,testing,inFlight,foldAll,testAll,t')
  const {descriptor}=parse(fs.readFileSync(path.join(root,'ProxyPanel.vue'),'utf8'))
  const groupTemplate=descriptor.template.content.match(/<section v-for="\{group,names\} in visibleGroups"[\s\S]*?<\/section>/)[0]
  const element=(tag,text='')=>({tag,text,children:[],props:{},parent:null})
  const remove=node=>{if(node.parent){const list=node.parent.children,index=list.indexOf(node);if(index>=0)list.splice(index,1);node.parent=null}}
  const renderer=Vue.createRenderer({
    createElement:tag=>element(tag),createText:text=>element('#text',text),createComment:text=>element('#comment',text),
    insert(node,parent,anchor=null){remove(node);const index=anchor?parent.children.indexOf(anchor):-1;parent.children.splice(index<0?parent.children.length:index,0,node);node.parent=parent},
    remove,patchProp(node,key,previous,value){node.props[key]=value},
    setText(node,text){node.text=text},setElementText(node,text){for(const child of node.children)child.parent=null;node.children=[];node.text=text},
    parentNode:node=>node.parent,nextSibling:node=>node.parent?.children[node.parent.children.indexOf(node)+1]||null
  })
  const icon={render:()=>null}
  const rootElement=element('root')
  const compiled=require('vue/compiler-sfc').compileTemplate({source:'<div>'+groupTemplate+'</div>',filename:'ProxyPanel.vue',id:'proxy-test',compilerOptions:{isTS:true}})
  assert.deepEqual(compiled.errors,[])
  const exports={}
  vm.runInNewContext(ts.transpileModule(compiled.code,{compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.CommonJS}}).outputText,{exports,require})
  const app=renderer.createApp({components:{Globe2:icon,ChevronDown:icon,Activity:icon,Loader2:icon,Check:icon,Gauge:icon},
    setup:()=>panel,render:exports.render})
  function find(node,className){
    return [...(String(node.props.class||'').split(/\s+/).includes(className)?[node]:[]),...node.children.flatMap(child=>find(child,className))]
  }
  const textContent=node=>node.text+node.children.filter(child=>child.tag!=='#comment').map(textContent).join('')
  const labels=()=>find(rootElement,'proxy-group').map(group=>find(group,'node-delay').map(textContent))
  try{
    panel.foldAll(false);app.mount(rootElement)
    const run=panel.testAll();await Vue.nextTick()
    assert.equal(pending.size,4)
    for(const [i,[name,resolve]] of [...pending].entries()){
      resolve({status:'ok',delay_ms:25+i,checked_at:'2026-12-31T00:00:00Z'})
      await tick();await Vue.nextTick()
    }
    await run;await Vue.nextTick()
    assert.equal(panel.testing.value,false)
    assert.deepEqual(labels(),Array.from({length:3},()=>['25 ms','26 ms','27 ms','28 ms']))
  }finally{app.unmount();panel.dispose()}
})

test('initial runtime and proxy configuration produce one valid egress lookup',async()=>{
  const props=Vue.reactive({runtimeReady:false,running:false,active:true,configKey:''})
  const calls=[]
  const view=setup('NetworkDashboard.vue',props,async path=>{
    if(path.includes('/network/ip'))calls.push(path)
    return {ip:'192.0.2.24'}
  },'lookup,ipError')
  try {
    Object.assign(props,{runtimeReady:true,running:true,configKey:'first'})
    await tick()
    assert.equal(calls.length,1)
    assert.match(calls[0],/route=proxy/)
    assert.equal(view.lookup.value?.ip,'192.0.2.24')
    props.configKey='second'
    await tick()
    assert.equal(view.lookup.value,null)
    assert.ok(view.ipError.value)
  } finally {view.dispose()}
})

test('memory summary slows while collapsed and reports partial readings even at unchanged byte counts',async()=>{
  const props=Vue.reactive({collapsed:true})
  let status='ok'
  const delays=[]
  const panel=setup('ResourceMemory.vue',props,async()=>({
    ram_method:'private_working_set_sum',private_working_set_total_bytes:1048576,private_working_set_status:status
  }),'read',{setTimeout:(_,ms)=>{delays.push(ms);return 1}})
  try{
    await panel.read();await Vue.nextTick()
    assert.equal(delays.at(-1),15000)
    assert.equal(panel.events.at(-1)[1],'1.0 MiB')
    status='partial'
    props.collapsed=false;await tick()
    assert.equal(delays.at(-1),5000)
    assert.equal(panel.events.at(-1)[1],'≈ 1.0 MiB')
    status='unavailable'
    await panel.read();await Vue.nextTick()
    assert.equal(panel.events.at(-1)[1],'—')
  }finally{panel.dispose()}
})

test('desktop dashboard defers traffic and egress while off page, then reads once',async()=>{
  const props=Vue.reactive({desktopLayout:true,active:false,runtimeReady:true,running:true,configKey:'session'})
  const calls=[],delays=[]
  const view=setup('NetworkDashboard.vue',props,async path=>{
    calls.push(path)
    return path.includes('/network/ip')?{ip:'192.0.2.2'}:{running:true,upload:1,download:1}
  },'sample,detect,schedule',{setTimeout:(_,ms)=>{delays.push(ms);return 1}})
  try{
    await view.sample();await view.detect();view.schedule()
    assert.deepEqual(calls,[]);assert.deepEqual(delays,[])
    props.active=true;await tick()
    assert.equal(calls.length,2)
    assert.equal(delays.length,1)
    props.active=false;await tick()
    assert.equal(delays.length,1)
  }finally{view.dispose()}
})

test('native idle signal stops memory reads even before document.hidden changes',async()=>{
  let reads=0
  const panel=setup('ResourceMemory.vue',{},async()=>{reads++;return {}},
    'read,resume,wake:()=>{globalThis.__studioIdle=false}',{__studioIdle:true})
  try{
    await panel.read();panel.resume()
    assert.equal(reads,0)
    panel.wake();panel.resume();await tick()
    assert.equal(reads,1)
  }finally{panel.dispose()}
})

test('delay cache is written only when changed, and stale nodes are pruned',async()=>{
  const props=Vue.reactive(proxyProps(proxyFixture(1,4)))
  const writes=[]
  const panel=setup('ProxyPanel.vue',props,async()=>({status:'ok',delay_ms:1}),
    'testAll,persistResults,results',{localStorage:{getItem:()=>null,setItem:(key,value)=>writes.push(JSON.parse(value))}})
  try{
    await panel.testAll();panel.persistResults();panel.persistResults()
    assert.equal(writes.length,1)
    assert.equal(Object.keys(writes[0]).length,4)
    props.proxies={};await tick()
    assert.equal(Object.keys(panel.results.value).length,4)
    props.proxies=proxyFixture(1,2);await tick();panel.persistResults()
    assert.equal(Object.keys(writes.at(-1)).length,2)
  }finally{panel.dispose()}
})

test('dashboard observation start survives controller recreation only in the same host and core',()=>{
  const cache=new Map()
  let now=100
  function observe(host,session){
    const view=setup('NetworkDashboard.vue',{desktopLayout:true},async()=>{},'firstObservation',{
      Date:{now:()=>now},__studioSession:host,
      localStorage:{getItem:k=>cache.get(k),setItem:(k,v)=>cache.set(k,v)}
    })
    try{return view.firstObservation(session)}finally{view.dispose()}
  }
  assert.equal(observe('host1','core1'),100)
  now=250
  assert.equal(observe('host1','core1'),100)
  assert.equal(observe('host1','core2'),250)
  now=300
  assert.equal(observe('host2','core2'),300)
})
