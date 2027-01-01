// Guard against the ABA case: A → B → A must invalidate the first response too.
export function createRequestGate(){
  let version=0
  return {
    next(){const own=++version;return ()=>own===version},
    invalidate(){++version}
  }
}

export function catalogFresh(catalog:{key:string;profile_revision:number;workspace_revision:number},
  profileRevision:number|undefined,workspaceRevision:number,age:number,egressUnchanged:boolean){
  return !!catalog.key&&age>=0&&age<5000&&egressUnchanged&&
    catalog.profile_revision===profileRevision&&catalog.workspace_revision===workspaceRevision
}
