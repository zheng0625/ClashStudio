// Requires Vite and Playwright. The isolated UI preview mocks every API request.
const {chromium}=require('playwright')
const assert=require('node:assert/strict')

;(async()=>{
  const browser=await chromium.launch({headless:true,channel:process.env.BROWSER_CHANNEL||'chrome'})
  try{
    const page=await browser.newPage({viewport:{width:1280,height:860}}),errors=[]
    page.on('pageerror',error=>errors.push(error.message))
    await page.goto(process.env.UI_PREVIEW_URL||'http://127.0.0.1:5196/ui-preview.html')
    await page.waitForSelector('.desk')
    await page.evaluate(async()=>{
      const original=window.fetch,copy=value=>JSON.parse(JSON.stringify(value))
      const template=await (await original('/api/subscriptions/ui-preview')).json()
      const first={...copy(template),title:'Audit A'},second={...copy(template),id:'audit-file',title:'Local B',source_type:'file'}
      const profiles=[first,second]
      const settings=await (await original('/api/client/settings')).json()
      const runtime=await (await original('/api/client/runtime')).json()
      runtime.running=false;runtime.active=null;runtime.proxy.owned=false
      window.__saveAudit={settings,profiles,refresh:null}
      window.fetch=async(input,init)=>{
        const url=new URL(String(input),location.href),p=url.pathname,method=init?.method||'GET',body=init?.body?JSON.parse(init.body):null
        if(p==='/api/subscriptions')return Response.json(profiles)
        if(p==='/api/client/runtime')return Response.json(runtime)
        if(p==='/api/client/settings'){
          if(method==='PUT')settings.settings=copy(body)
          return Response.json(settings)
        }
        const profile=profiles.find(profile=>p===`/api/subscriptions/${profile.id}`||p.startsWith(`/api/subscriptions/${profile.id}/`)||p===`/api/client/preview/${profile.id}`)
        if(profile){
          if(p.startsWith('/api/client/preview/'))return Response.json({...profile.preview,profile_revision:profile.revision,workspace_revision:1})
          if(p.endsWith('/preview'))return Response.json(profile.preview)
          if(p.endsWith('/refresh'))window.__saveAudit.refresh={id:profile.id,body}
          return Response.json(profile)
        }
        return original(input,init)
      }
    })
    const nav=label=>page.locator('.liquid-dock button').filter({hasText:label}).click()
    await nav('订阅')
    const chooser=page.waitForEvent('filechooser')
    await page.locator('.profile-card').filter({hasText:'Local B'}).locator('button[title="刷新订阅"]').click()
    await (await chooser).setFiles({name:'local.yaml',mimeType:'text/yaml',buffer:Buffer.from('rules: []')})
    await page.waitForFunction(()=>window.__saveAudit.refresh)
    const refresh=await page.evaluate(()=>window.__saveAudit.refresh)
    assert.equal(refresh.id,'audit-file')
    assert.equal(refresh.body.yaml,'rules: []')
    assert.equal(await page.locator('.liquid-dock button').filter({hasText:'配置工作台'}).count(),0)
    await nav('设置')
    await page.waitForSelector('.language-settings')
    assert.equal(await page.locator('.appearance-entry,.soft-background-entry').count(),0)
    await page.waitForSelector('.proxy-port-controls input')
    await page.getByRole('switch',{name:'IPv6 支持',exact:true}).click()
    await page.locator('.proxy-port-controls input').fill('18900')
    await page.getByRole('button',{name:'保存端口',exact:true}).click()
    await page.waitForFunction(()=>window.__saveAudit.settings.settings.mixed_port===18900)
    await page.locator('.settings-save-bar button').click()
    await page.waitForFunction(()=>!document.querySelector('.settings-save-bar'))
    const saved=await page.evaluate(()=>window.__saveAudit.settings.settings)
    assert.equal(saved.mixed_port,18900);assert.equal(saved.ipv6,false)
    assert.deepEqual(errors,[])
    console.log('PASS: direct YAML refresh, simplified desktop settings, network/port merge; no page errors')
  }finally{await browser.close()}
})().catch(error=>{console.error(error);process.exitCode=1})
