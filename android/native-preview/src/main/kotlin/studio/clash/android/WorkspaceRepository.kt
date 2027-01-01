package studio.clash.android

import android.app.Application
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal fun obj(vararg entries: Pair<String, Any>) = JSONObject().apply {
    entries.forEach { (key,value) -> put(key,value) }
}
internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }
internal fun JSONArray.strings() = List(length()) { getString(it) }
internal data class Match(val kind:String,val value:String,val enabled:Boolean=true)
internal data class RouteModule(val title:String,val target:String,val enabled:Boolean=true,
                                val symbol:Int=0,val hue:Int=0,val rules:List<Match> = emptyList())

internal object ModuleCodec {
    fun encode(modules:List<RouteModule>) = JSONArray().apply {
        modules.forEach { m ->
            put(obj("title" to m.title,"target" to m.target,"enabled" to m.enabled,
                "symbol" to m.symbol,"hue" to m.hue,"rules" to JSONArray().apply {
                    m.rules.forEach { put(obj("value" to it.value,"kind" to it.kind,"enabled" to it.enabled)) }
                }))
        }
    }
    fun decode(text:String) = JSONArray(text).objects().map { m ->
        RouteModule(m.getString("title"),m.getString("target"),m.getBoolean("enabled"),
            m.optInt("symbol"),m.optInt("hue"),m.getJSONArray("rules").objects().map {
                Match(it.getString("kind"),it.getString("value"),it.getBoolean("enabled"))
            })
    }
    fun flatten(modules:List<RouteModule>) = JSONArray().apply {
        modules.forEach { m ->
            m.rules.forEach { r ->
                put(obj("kind" to r.kind,"value" to r.value,"target" to m.target,"enabled" to (m.enabled && r.enabled)))
            }
        }
    }
}

internal data class Group(val name:String,val members:List<String>,val selected:String,val manual:Boolean)
internal data class Workspace(
    val profiles:List<JSONObject> = emptyList(),val id:String="",val settings:JSONObject=JSONObject(),
    val modules:List<RouteModule> = emptyList(),val targets:List<String> = emptyList(),
    val groups:List<Group> = emptyList(),val types:Map<String,String> = emptyMap(),val revision:Int=0,
    val regions:Map<String,String> = emptyMap(), val policy:AppPolicy=AppPolicy()
) {
    val profile get() = profiles.find { it.getString("id")==id }
    fun identity()=obj("profile_id" to id,"profile_revision" to (profile?.getInt("revision")?:0),"workspace_revision" to revision)
}


// Blocking operations. Callers supply a captured workspace and dispatch to IO.
internal class WorkspaceRepository(private val app:Application) {
    private val dir=app.noBackupFilesDir
    private val api by lazy { NativeApi.open(dir) }
    private val core=CoreRuntime.INSTANCE
    val geoData=OfflineGeoData(File(dir,"mihomo")) { app.assets.open("geodata/$it") }
    private fun call(path:String,verb:String="GET",body:JSONObject=JSONObject()):Any {
        val response=api.request("/api/"+path,verb,body)
        if(response.status>=400)error((response.data as? JSONObject)?.optString("detail")?:"操作失败")
        return response.data
    }
    private fun moduleFile(id:String)=File(dir,"modules-$id.json")
    private fun readModules(id:String)=moduleFile(id).let {
        if(it.exists())ModuleCodec.decode(it.readText()) else emptyList()
    }
    fun load(preferred:String,previous:Workspace):Workspace {
        recoverInterruptedEdit()
        val profiles=api.store.list().objects()
        val id=core.status().optJSONObject("active")?.optString("profile_id") ?:
            profiles.firstOrNull { it.getString("id")==preferred }?.getString("id") ?:
            profiles.firstOrNull()?.getString("id").orEmpty()
        val persisted=api.store.settings()
        val settings=runCatching { SharingSecret.open(persisted) }.getOrElse {
            StudioEvents.add("无法读取局域网凭据，请重新设置共享密码")
            JSONObject(persisted.toString()).put("lan_password","").put("allow_lan",false).put("lan_auth",false)
        }
        if(settings===persisted && settings.optString("lan_password").isNotEmpty())api.store.saveSettings(SharingSecret.seal(settings))
        val policy=app.readPolicy()
        if(id.isBlank())return Workspace(settings=settings,policy=policy)
        val modules=readModules(id)
        val config=api.store.get(id).getJSONObject("preview").getJSONObject("config")
        val targets=AndroidRouting.targets(config).strings()
        val catalog=call("client/proxy-catalog?profile_id=$id") as JSONObject
        val proxies=catalog.getJSONObject("proxies")
        val types=linkedMapOf<String,String>()
        val groups=mutableListOf<Group>()
        proxies.keys().forEach { name ->
            val entry=proxies.getJSONObject(name)
            val members=entry.optJSONArray("all")
            if(members!=null)groups+=Group(name,members.strings(),entry.optString("now"),entry.optString("type")=="Selector")
            else if(DelaySpec.measurable(entry))types[name]=entry.optString("type")
        }
        if(groups.isEmpty())groups+=Group("全部节点",types.keys.toList(),"",false)
        // This method runs on Dispatchers.IO. Never scan node names during a tab animation.
        val regions=if(previous.id==id && previous.groups.map{it.members}==groups.map{it.members})
            previous.regions
        else groups.asSequence().flatMap{it.members.asSequence()}.distinct().associateWith(::nodeRegion)
        return Workspace(profiles,id,settings,modules,targets,groups,types,catalog.getInt("workspace_revision"),regions,policy)
    }

    fun add(title:String,kind:String,input:String="",uri:Uri?=null):String {
        val raw=if(uri==null)input else app.contentResolver.openInputStream(uri)?.use {
            val buffer=ByteArray(8*1024*1024+1)
            var size=0
            while(size<buffer.size){
                val n=it.read(buffer,size,buffer.size-size)
                if(n<=0)break
                size+=n
            }
            check(size<buffer.size){"文件不能超过 8 MB"}
            String(buffer,0,size,Charsets.UTF_8)
        }?:error("无法读取文件")
        val body=obj("title" to title.trim(),"source_type" to kind,(if(kind=="url")"source_url" else "yaml") to raw.trim())
        return (call("subscriptions","POST",body) as JSONObject).getString("id")
    }
    fun editProfile(p:JSONObject,what:String,title:String="") {
        val id=p.getString("id")
        val rev=p.getInt("revision")
        when(what){
            "删除"->{call("subscriptions/$id?revision=$rev","DELETE");moduleFile(id).delete()}
            "重命名"->call("subscriptions/$id","PATCH",obj("title" to title,"revision" to rev))
            else->call("subscriptions/$id/refresh","POST",obj("revision" to rev))
        }
    }
    fun saveSettings(changes:JSONObject) {
        val s=if(changes.has("lan_password"))api.store.settings() else SharingSecret.open(api.store.settings())
        changes.keys().forEach { s.put(it,changes.get(it)) }
        PreviewNetwork.configure(JSONObject(),s,"rule",app.canShare())
        api.store.saveSettings(SharingSecret.seal(s))
    }

    // The module file is authoritative. Reconcile the flat runtime overlay before each start.
    private fun syncRoutes(ws:Workspace,modules:List<RouteModule>){
        val config=api.store.get(ws.id).getJSONObject("preview").getJSONObject("config")
        val flat=ModuleCodec.flatten(modules)
        val checked=AndroidRouting.validate(flat,config)
        val old=api.routing.get(ws.id,config)
        if(old.getJSONArray("rules").toString()!=checked.toString())
            api.routing.save(ws.id,old.getInt("revision"),flat,config)
    }
    fun saveModules(ws:Workspace,modules:List<RouteModule>){
        syncRoutes(ws,modules)
        try { AtomicDocument.write(moduleFile(ws.id).toPath(),ModuleCodec.encode(modules).toString()) }
        catch(e:Exception){syncRoutes(ws,ws.modules);throw e}
    }
    suspend fun start(ws:Workspace,desiredMode:String,epoch:Long=core.startEpoch()){
        check(ws.profile!=null){"请先添加订阅"}
        activate(ws.id,desiredMode,epoch)
    }

    private suspend fun activate(id:String,desiredMode:String,epoch:Long){
        val profile=api.store.get(id)
        check(profile.optString("source_type")!="demo"){"示例仅用于查看界面，请选择可用订阅"}
        val settings=SharingSecret.open(api.store.settings())
        val ws=Workspace(profiles=listOf(profile),id=id,settings=settings)
        syncRoutes(ws,readModules(id))
        geoData.prepare()
        val policy=CoreRuntime.TunnelPolicy { config,persisted ->
            PreviewNetwork.configure(config,SharingSecret.open(persisted),desiredMode,app.canShare())
        }
        // Reject invalid listeners and rules before the existing service relinquishes its tunnel.
        val preview=api.preview(id)
        check(preview.getJSONArray("errors").length()==0){"请先解决订阅配置错误"}
        app.installPolicy(app.readPolicy())
        val port=settings.getInt("mixed_port")
        val config=CoreConfig.prepare(preview.getJSONObject("config"),settings,port)
        PreviewNetwork.configure(config,settings,desiredMode,app.canShare())
        val status=core.status()
        if(status.optBoolean("running") && status.optJSONObject("active")?.optInt("mixed_port")!=port){
            try { java.net.ServerSocket().use { it.bind(java.net.InetSocketAddress("127.0.0.1",port)) } }
            catch(_:java.io.IOException){error("代理端口已被占用，已保留原连接")}
        }
        currentCoroutineContext().ensureActive()
        core.apply(ws.identity().put("workspace_revision",api.routing.revision())
            .put("mixed_port",settings.getInt("mixed_port")),policy,epoch)
    }

    private val journal get()=File(dir,"pending-app-policy.json")
    private fun recoverInterruptedEdit(){
        if(!journal.exists())return
        val doc=JSONObject(journal.readText())
        val id=doc.getString("id")
        val old=PolicyBackup.decode(doc)
        if(id.isNotBlank()){
            api.store.get(id)
            AtomicDocument.write(moduleFile(id).toPath(),ModuleCodec.encode(old.modules).toString())
        }
        AtomicDocument.write(app.policyFile().toPath(),old.policy.encode().toString())
        check(journal.delete()){"无法清理未完成的配置更改"}
    }
    fun savePolicy(ws:Workspace,next:PolicyBackup){
        app.installPolicy(next.policy)
        check(ws.policy==app.readPolicy() && (ws.id.isBlank() || ws.modules==readModules(ws.id))){"配置已变化，请重新加载"}
        AtomicDocument.write(journal.toPath(),PolicyBackup(ws.modules,ws.policy).encode().put("id",ws.id).toString())
        try{
            if(next.modules!=ws.modules)saveModules(ws,next.modules)
            AtomicDocument.write(app.policyFile().toPath(),next.policy.encode().toString())
        }catch(e:Exception){recoverInterruptedEdit();throw e}
    }
    enum class Change { SETTINGS, MODULES, SWITCH, PROFILE, POLICY }

    suspend fun modify(ws:Workspace,kind:Change,epoch:Long=core.startEpoch(),commit:suspend ()->String):String {
        val before=core.status()
        val running=before.optBoolean("running")
        val mode=before.optString("routing_mode","rule")
        if(running)check(before.getJSONObject("active").optString("profile_id")==ws.id){
            "正在使用的订阅已变化，请重新加载"
        }
        val oldSettings=if(kind==Change.SETTINGS)api.store.settings() else null
        val oldRevision=ws.profile?.optInt("revision") ?: 0
        check(epoch==core.startEpoch()){"连接状态已变化"}
        val target=commit()
        reapplyChange(running,{epoch==core.startEpoch()},restore={
            when(kind){
                Change.SETTINGS -> api.store.saveSettings(checkNotNull(oldSettings))
                Change.MODULES -> saveModules(ws,ws.modules)
                Change.PROFILE -> api.store.restore(ws.id,oldRevision+1,oldRevision)
                Change.POLICY -> { recoverInterruptedEdit();if(ws.id.isNotBlank())syncRoutes(ws,ws.modules) }
                Change.SWITCH -> Unit
            }
        },apply={
            check(core.uses(ws.id)){"原连接已停止"}
            activate(target,mode,epoch)
        },recover={
            if(!core.matches(ws.id,api.store.get(ws.id).getInt("revision")))activate(ws.id,mode,epoch)
        })
        if(kind==Change.POLICY)check(journal.delete()){"应用范围提交失败"}
        return target
    }

    fun changeMode(mode:String) {
        call("client/runtime/routing-mode","PUT",obj("mode" to mode))
    }
    fun select(ws:Workspace,group:Group,name:String) {
        call("client/proxy-selection","PUT",ws.identity().put("group",group.name).put("name",name))
    }
    fun latency(ws:Workspace,name:String):Int {
        geoData.prepare()
        val response=api.request("/api/client/runtime/delay","POST",ws.identity().put("name",name))
        return if(response.status==200)(response.data as JSONObject).optInt("delay_ms",-1) else -1
    }
}
