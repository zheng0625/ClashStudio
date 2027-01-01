import {computed,ref,watch,nextTick} from 'vue'
import type {Ref} from 'vue'

type Filters={search:string;availableOnly:boolean;sort:string}
export function useProxyGroups<T extends {name:string}>(groups:Readonly<Ref<T[]>>,profile:()=>string,
  search:Ref<string>,available:Ref<boolean>,sort:Ref<string>){
  const chosen=ref('')
  const key=()=>'cs:proxy-group:'+profile()
  const filters=new Map<string,Filters>()
  watch(profile,()=>{
    filters.clear()
    try{chosen.value=localStorage.getItem(key())||''}catch{chosen.value=''}
  },{immediate:true})
  const active=computed(()=>groups.value.find(g=>g.name===chosen.value)??groups.value[0])
  function select(name:string){
    if(active.value?.name===name)return
    if(active.value)filters.set(active.value.name,{search:search.value,availableOnly:available.value,sort:sort.value})
    chosen.value=name
    const restored=filters.get(name)
    search.value=restored?.search??''
    sort.value=restored?.sort??'original'
    available.value=restored?.availableOnly??false
    try{localStorage.setItem(key(),name)}catch{}
  }
  watch(()=>active.value?.name,()=>nextTick(()=>{
    document.querySelector<HTMLElement>('.strategy-tabs [aria-pressed=true]')?.scrollIntoView({inline:'nearest',block:'nearest'})
  }),{immediate:true})
  return {active,select}
}
