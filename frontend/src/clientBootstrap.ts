import {api} from './api'

export type PlatformInfo={os:string;arch:string;capabilities?:{validation?:boolean;native_insets?:boolean;development?:boolean;core?:boolean;modules?:boolean}}
type TrayContext={
  context_configured:boolean
  proxy_mode:'system'|'tun'
  tun_stack:string
  profile_id:string
}

// Commit preferences together so a partial read never overwrites tray state.
export async function readClientContext(){
  const [tray,prefs,platform]=await Promise.all([
    api<TrayContext>('/api/client/tray'),
    api<{settings:{mixed_port:number|null}}>('/api/client/settings'),
    api<PlatformInfo>('/api/client/platform')
  ])
  return {tray,platform,port:prefs.settings.mixed_port}
}
