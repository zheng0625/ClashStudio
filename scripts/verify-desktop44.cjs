// Standalone UI preview with mocked backend. No system takeover or process controls.
const {chromium}=require('playwright'),assert=require('node:assert/strict'),fs=require('fs'),path=require('path')
;(async()=>{
 const out=path.resolve(__dirname,'../artifacts/verification/desktop46')
 fs.mkdirSync(out,{recursive:true})
 const browser=await chromium.launch({channel:'chrome'})
 try{
 const page=await browser.newPage({viewport:{width:840,height:760}})
 const errors=[]
 page.on('pageerror',e=>{console.log(e.message);errors.push(e.message)})
 page.setDefaultTimeout(3500)
 await page.goto(process.env.UI_PREVIEW_URL||'http://127.0.0.1:5196/ui-preview.html')
 await page.waitForSelector('.studio44')
 const buttons=page.locator('.liquid-dock button')
 console.log(await buttons.allTextContents())
 for(const width of [840,720,1280]){
 await page.setViewportSize({width,height:width===720?520:width===840?680:760})
 for(let i=0;i<6;i++){
 await buttons.nth(i).click()
 await page.waitForTimeout(310)
 const data=await page.locator('.desk-content').evaluate(e=>[e.closest('.desk').dataset.uiPage,e.scrollWidth-e.clientWidth,e.scrollHeight-e.clientHeight])
 assert.equal(data[1],0)
 assert.equal(await page.locator('.home-masonry').isVisible(),i===0)
 const box=async selector=>{
   const bounds=await page.locator(selector).first().boundingBox()
   assert.ok(bounds,selector)
   return bounds
 }
 const close=(a,b)=>assert.ok(Math.abs(a-b)<=1,JSON.stringify({width,page:data[0],a,b}))
 const aligned=async(left,right)=>{
   const a=await box(left),b=await box(right)
   close(a.y,b.y);close(a.height,b.height);close(a.width,b.width)
   close(b.x-a.x-a.width,width<=800?7:8)
 }
 if(i===0){
   await aligned('.bandwidth-card','.overview-selection')
   await aligned('.resource-memory-card','.ip-card')
   close((await box('.state44')).width,(await box('.bandwidth-card')).width)
   close((await box('.route44')).x,(await box('.ip-card')).x)
 }
 if(i===2)close((await box('.profile-card')).width,(await box('.profile-grid')).width)
 if(i===3)close((await box('.modules-layout>section')).width,(await box('.plan-panel')).width)
 if(i===5)await aligned('.proxy-settings-slot>.desk-card','.network-settings-stack>.desk-card')
 if(i>0)await page.waitForSelector('.page-band')
 if(i===0&&width===840)assert.equal(data[2],0)
 console.log(width,...data)
 await page.screenshot({path:path.join(out,width+'-'+data[0]+'.png')})
 if(i===5){
   const tabs=page.locator('.settings-tabs button')
   await tabs.last().click()
   await page.waitForSelector('.runtime-log-panel')
   await page.screenshot({path:path.join(out,width+'-logs.png')})
   await tabs.first().click()
 }
 if(data[0]==='proxies'){
  const tabs=page.locator('.strategy-tabs button')
  if(await tabs.count()>1){await tabs.nth(1).click();await page.waitForTimeout(100);assert.equal(await page.locator('.proxy-group').count(),1)}
 }
 }
 }
 await page.emulateMedia({colorScheme:'dark'})
 await page.setViewportSize({width:640,height:650})
 await buttons.first().click()
 await page.waitForTimeout(400)
 assert.equal(await page.locator('html[data-mobile-tier]').count(),0)
 await page.screenshot({path:path.join(out,'dark-home.png')})
 await page.setViewportSize({width:840,height:680})
 for(let i=1;i<=5;i++){
   await buttons.nth(i).click()
   await page.waitForTimeout(230)
   assert.equal(await page.locator('.desk-content').evaluate(el=>el.scrollWidth-el.clientWidth),0)
   for(const field of await page.locator('.desk-search:visible,.proxy-address:visible').all()){
     const color=await field.evaluate(el=>getComputedStyle(el).backgroundColor)
     assert.notEqual(color,'rgb(255, 255, 255)')
   }
   await page.screenshot({path:path.join(out,'dark-'+i+'.png')})
 }
 await page.emulateMedia({colorScheme:'light'})
 await page.setViewportSize({width:720,height:610})
 await page.evaluate(()=>{
   const original=window.fetch
   window.fetch=async(input,init)=>{
     const path=new URL(String(input),location.href).pathname
     if(path==='/api/subscriptions')return Response.json([])
     if(path==='/api/client/workspace')return Response.json({modules:[],plans:{},revision:1})
     if(path==='/api/client/runtime'){
       const state=await (await original(input,init)).json()
       return Response.json({...state,running:false,active:null})
     }
     return original(input,init)
   }
 })
 for(const i of [2,0,3]){
   await buttons.nth(i).click()
   await page.waitForTimeout(350)
   if(i===2)await page.waitForSelector('.add-profile')
   if(i===0)await page.waitForSelector('.empty44')
   const overflow=await page.locator('.desk-content').evaluate(el=>el.scrollWidth-el.clientWidth)
   assert.equal(overflow,0)
   await page.screenshot({path:path.join(out,'empty-'+i+'.png')})
 }
 assert.deepEqual(errors,[])
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})