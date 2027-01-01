const {chromium}=require('playwright'),path=require('node:path'),{pathToFileURL}=require('node:url')
const assert=require('node:assert/strict')
const dir=path.resolve(__dirname,'../artifacts/verification/windows-review')
;(async()=>{
 const browser=await chromium.launch({channel:'chrome'})
 try{
 const page=await browser.newPage()
 page.setDefaultTimeout(3000)
 const errors=[];page.on('pageerror',e=>errors.push(e.message))
 page.on('console',m=>{if(m.type()==='error')console.log(m.text().slice(0,160))})
 const url=pathToFileURL(path.join(dir,'ClashStudio.html')).href
 for(const [width,height,scene] of [[840,680,''],[720,520,'long'],[960,720,'empty']]){
 await page.setViewportSize({width,height})
 await page.goto(url+'?w='+width+'#'+scene)
 await page.waitForSelector('.studio44')
 const shot=async n=>{await page.waitForTimeout(170);await page.screenshot({path:path.join(dir,width+'-'+n+'.png')})}
 for(let i=0;i<6;i++){
 await page.locator('.liquid-dock button').nth(i).click()
 await shot(i)
 if(i)assert.ok(await page.locator(".page-identity h1").isVisible())
 const [bad,fields,controls]=await page.evaluate(()=>{
 const visible=e=>e.offsetWidth>0
 const boxes=[...document.querySelectorAll('.desk-content,.desk-card,.page-stage,.desk-page-heading,.window-controls,.section-toolbar,.group-summary,.desk-btn,.proxy-tools,.connection-controls,.overview-select-row,.desk-main,.proxy-node-card')].filter(visible)
 const bad=boxes.filter(e=>e.scrollWidth>e.clientWidth+2).map(e=>e.classList[0]+'+'+(e.scrollWidth-e.clientWidth))
 const fields=Array.from(document.querySelectorAll('select')).filter(visible).map(e=>{const s=getComputedStyle(e);return [e.clientWidth,e.clientHeight,e.clientHeight-parseFloat(s.paddingTop)-parseFloat(s.paddingBottom),s.fontSize].join('/')})
 return [bad.slice(0,5).join(' '),fields.join(' '),document.querySelectorAll('.window-controls').length]
 })
 assert.equal(controls,1)
 assert.equal(bad,'',width+' '+i+' '+bad)
 for(const f of fields.split(' ').filter(Boolean))assert.ok(Number(f.split('/')[2])>=18,f)
 if(i===4&&width>=720)assert.equal(await page.locator('.connection-controls').evaluate(e=>new Set(Array.from(e.children,c=>Math.floor(c.getBoundingClientRect().top/10))).size<=2&&e.clientHeight<70),true)
 if(i===5){
   await page.locator('.desk-content').evaluate(el=>el.scrollTop=el.scrollHeight)
   await shot('settings-end')
   const heights=await page.locator('.proxy-settings-slot>.desk-card,.network-settings-stack>.desk-card').evaluateAll(cards=>cards.map(c=>c.clientHeight))
   assert.ok(heights.length===2&&Math.abs(heights[0]-heights[1])<=1,JSON.stringify(heights))
 }
 if(!i&&scene!=='empty')await page.locator('.ip-card').getByText('192.0.2.24',{exact:true}).waitFor()
 if(i===3&&scene!=='empty'){
 await page.locator('.module-bottom .desk-text-btn').first().click()
 await shot('edit')
 assert.ok(await page.locator('dialog[open]').evaluate(d=>d.getBoundingClientRect().bottom-d.querySelector('footer').getBoundingClientRect().bottom<5))
 await page.keyboard.press('Escape')
 }
 if(i===2){
 await page.locator('.heading-buttons button').last().click()
 await shot('import')
 assert.ok(await page.locator('dialog[open]').evaluate(d=>d.getBoundingClientRect().bottom-d.querySelector('footer').getBoundingClientRect().bottom<5))
 await page.keyboard.press('Escape')
 }
 }
 }
 assert.deepEqual(errors,[])
 console.log('Windows desktop review passed')
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
