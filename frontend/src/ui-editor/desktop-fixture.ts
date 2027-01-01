// First import of the offline Windows review entry. Never contact a native host.
import {mockIPC,mockWindows} from '@tauri-apps/api/mocks'
mockWindows('main')
let preferences={resident:true,autostart:false}
mockIPC(async(command,args)=>{
  const p=(args||{}) as Record<string,any>
  if(command==='backend_request'){
    const response=await window.fetch(p.path,{method:p.method,body:p.body==null?undefined:JSON.stringify(p.body)})
    return {status:response.status,data:await response.json()}
  }
  if(command==='startup_status')return {phase:'ready'}
  if(command==='system_locale')return 'zh-CN'
  if(command==='desktop_preferences')return preferences
  if(command==='set_desktop_preferences')return preferences=p.preferences
  return null
},{shouldMockEvents:true})
