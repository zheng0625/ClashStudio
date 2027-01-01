import type {Ref} from 'vue'

// Stop may interrupt apply. Only the current owner can unlock the UI or end its polling epoch.
export function createActionRunner(busy:Ref<string>,invalidate:()=>void,report:(message:string)=>void){
  let owner=0
  return async function perform(name:string,run:()=>Promise<void>){
    if(busy.value&&!(name==='stop'&&busy.value==='apply'))return
    const ticket=++owner
    invalidate()
    busy.value=name
    try{
      await run()
    }catch(error){
      if(ticket===owner)report(error instanceof Error?error.message:String(error))
    }finally{
      if(ticket===owner){
        invalidate()
        busy.value=''
      }
    }
  }
}
