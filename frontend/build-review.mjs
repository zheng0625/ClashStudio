import {build} from 'vite'
import {mkdir,writeFile} from 'node:fs/promises'
const dir='../artifacts/verification/windows-review'
const result=await build({build:{write:false,assetsInlineLimit:1000000,cssCodeSplit:false,modulePreload:false,rollupOptions:{input:'src/ui-editor/desktop-review.ts',output:{inlineDynamicImports:true}}}})
const files=result.output
const css=files.find(f=>f.fileName.endsWith('.css')).source
const js=files.find(f=>f.type==='chunk').code.replaceAll('</script','<\\/script')
await mkdir(dir,{recursive:true})
const html='<!doctype html><html lang="zh-CN" data-review><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Clash Studio · Windows 界面预览 · 模拟数据</title><style>'+css+'</style><body><div id="app"></div><script type="module">'+js+'</script></body></html>'

await writeFile(dir+'/ClashStudio.html',html)
const shell=await (await import('node:fs/promises')).readFile('src/ui-editor/review-shell.html','utf8')
await writeFile(dir+'/Windows-Review.html',shell.replace('/*APP*/',()=>JSON.stringify(html).replaceAll('<','\\u003c')))
