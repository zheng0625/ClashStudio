package studio.clash.android

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import org.json.JSONObject

internal class StudioModel(app:Application): AndroidViewModel(app) {
    private val core=CoreRuntime.INSTANCE
    private val repository=WorkspaceRepository(app)
    val runtime=RuntimeMonitor(core::uiSample)
    val probes=NodeProbes(viewModelScope,repository::latency)
    private val operations=OperationGate(viewModelScope)
    val busy get()=operations.label
    val prefs=app.getSharedPreferences("v11",0)
    var work by mutableStateOf(Workspace())
        private set
    var mode by mutableStateOf("rule")
        private set
    var ready by mutableStateOf(false)
        private set
    var exit by mutableStateOf<ExitAddress?>(null)
        private set
    var querying by mutableStateOf(false)
        private set
    var masked by mutableStateOf(prefs.all["mask"] as? Boolean ?: false)
        private set
    fun maskIp(hide:Boolean){masked=hide;prefs.edit().putBoolean("mask",hide).apply()}
    private var lookupJob:Job?=null
    private fun clearExit(){
        lookupJob?.cancel()
        lookupJob=null
        querying=false
        exit=null
    }
    private val notices=Channel<String>(Channel.BUFFERED)
    val events=notices.receiveAsFlow()
    fun notifyUser(msg:String){ notices.trySend(msg) }
    val history = mutableStateListOf<String>()
    private fun record(label: String) {
        val time = java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
        StudioEvents.add(label)
        history.add(0, "$time    $label")
        if (history.size > 30) history.removeAt(history.lastIndex)
    }
    var screen by mutableStateOf(Screen())
        private set
    val page get()=screen.page
    val child get()=screen.title
    var connection by mutableStateOf<JSONObject?>(null)
    var groupName by mutableStateOf("")
    var favorites by mutableStateOf(emptySet<String>())
        private set

    init {
        core.attach(app); reload()
        viewModelScope.launch { workspaceUpdates.collect {
            while(busy.isNotEmpty())delay(200)
            reload()
        } }
    }
    fun navigate(to:Int,sub:String="",id:String="") {
        if(interceptBack!=null){interceptBack?.invoke();return}
        if (sub.isEmpty()) screen=Screen(to)
        else if(child!=sub || screen.id!=id) screen=Screen(to,sub,id,screen)
    }
    var interceptBack:(()->Unit)?=null
    fun back(){interceptBack?.let{it();return};leave()}
    fun leave(){interceptBack=null;screen=screen.back()}
    fun savePolicy(next:PolicyBackup,route:Screen)=update("应用配置",WorkspaceRepository.Change.POLICY,
        finished={if(screen==route)leave()}){ws->this.savePolicy(ws,next);ws.id}
    fun maintainGeo(update:Boolean)=update(if(update)"更新地理数据" else "恢复内置数据"){ws->
        check(!core.status().optBoolean("running")){"请先断开 VPN 再更换地理数据"}
        geoData.refresh(update)
        prefs.edit().putLong("geoTime",System.currentTimeMillis()).apply()
        notifyUser("地理数据已校验并替换")
        ws.id
    }


    private fun action(label:String,stop:Boolean=false,block:suspend (Workspace)->Unit) {
        if(!operations.submit(label,stop) {
            probes.cancel()
            try {
                block(work)
                ensureActive()
                if(label!="加载配置")record(if(label=="连接中")"已连接" else "$label · 完成")
            } catch(e:CancellationException){throw e}
            catch(e:Exception){
                ensureActive()
                val message=if(e is IllegalStateException || e is ProfileStore.Failure)e.message.orEmpty()
                    else "操作未完成，请检查配置或网络"
                record("$label · 失败")
                notifyUser(message.take(180))
            }
        })notifyUser("请等待$busy")
    }

    private fun update(label:String,change:WorkspaceRepository.Change?=null,
                       finished:()->Unit={},op:suspend WorkspaceRepository.(Workspace)->String)=action(label){old->
        val applying=change!=null && runtime.running
        if(applying){runtime.pauseUpdates(true);clearExit()}
        try {
            val updated=withContext(Dispatchers.IO){
                workspaceLock.withLock {
                val preferred=if(change==null)repository.op(old)
                    else repository.modify(old,change){repository.op(old)}
                ensureActive()
                repository.load(preferred,old)
                }
            }
            publish(old,updated)
            if(label=="切换节点" || label=="连接中" || change!=null)clearExit()
            if(applying)notifyUser("配置已重新应用")
            finished()
        } catch(e:CancellationException){throw e}
        catch(e:Exception){
            if(change!=null){
                val restored=withContext(Dispatchers.IO){runCatching { workspaceLock.withLock { repository.load(old.id,old) } }.getOrNull()}
                if(restored!=null)publish(old,restored)
            }
            throw e
        } finally { if(applying)runtime.pauseUpdates(false) }
    }

    private fun publish(old:Workspace,updated:Workspace){
        if(old.id!=updated.id || old.profile?.optInt("revision")!=updated.profile?.optInt("revision")){
            probes.reset()
            groupName=""
            clearExit()
        }
        work=updated
        if(!ready || old.id!=updated.id){
            prefs.edit().putString("active",updated.id).apply()
            favorites=prefs.getStringSet("fav-"+updated.id,emptySet()).orEmpty().toSet()
        }
        ready=true
    }

    fun reload()=update("加载配置"){prefs.getString("active","").orEmpty()}
    fun switchTo(id:String)=update("切换订阅",WorkspaceRepository.Change.SWITCH){id}
    fun add(title:String,kind:String,input:String="",uri:Uri?=null)=update("导入订阅"){
        this.add(title,kind,input,uri)
    }
    fun editProfile(p:JSONObject,what:String,title:String="")=update("更新订阅",
        if(what!="删除" && work.id==p.getString("id"))WorkspaceRepository.Change.PROFILE else null){ws->
        this.editProfile(p,what,title)
        if(what=="删除"){
            val id=p.getString("id")
            prefs.edit().remove("fav-$id").remove("period:$id").remove("wifi:$id").remove("after:$id").remove("retry:$id").apply()
            getApplication<Application>().scheduleUpdates()
        }
        ws.id
    }
    fun saveSettings(changes:JSONObject)=update("保存设置",WorkspaceRepository.Change.SETTINGS){ws->this.saveSettings(changes);ws.id}
    fun saveModules(modules:List<RouteModule>)=update("保存分流",WorkspaceRepository.Change.MODULES){ws->saveModules(ws,modules);ws.id}
    fun start(desiredMode:String=mode)=update("连接中"){ws->start(ws,desiredMode);ws.id}
    fun stop(){
        if(operations.stopping)return
        core.cancelStart()
        runtime.invalidate()
        action("断开中",stop=true){
            withContext(Dispatchers.IO){core.stop()}
            runtime.invalidate()
            clearExit()
        }
    }
    fun changeMode(value:String){
        if(!runtime.running && busy.isEmpty()){mode=value;return}
        action("切换模式"){
            withContext(Dispatchers.IO){repository.changeMode(value)}
            runtime.invalidate()
            clearExit()
            mode=value
        }
    }
    fun select(group:Group,name:String)=update("切换节点"){ws->select(ws,group,name);ws.id}
    fun favorite(name:String){
        favorites=if(name in favorites)favorites-name else favorites+name
        prefs.edit().putStringSet("fav-"+work.id,favorites).apply()
    }

    fun test(names:List<String>){
        if(busy.isEmpty() && !probes.toggle(work,names))notifyUser("没有可测速的实际节点")
    }
    fun lookup(){
        val viaProxy=runtime.running
        if(querying || busy.isNotEmpty())return
        querying=true
        val job=viewModelScope.launch(start=CoroutineStart.LAZY) {
            try {
                val result=withContext(Dispatchers.IO){core.lookup(if(viaProxy)"proxy" else "system",true)}
                if(runtime.running==viaProxy)exit=ExitAddress.from(result)
            } catch(e:CancellationException){throw e}
            catch(_:Exception){exit=ExitAddress("","")}
            finally {if(lookupJob===coroutineContext[Job])querying=false}
        }
        lookupJob=job
        job.start()
    }
    suspend fun observe()=runtime.observe({screen},{mode=it},{
        record("已断开")
        clearExit()
        if(busy.isEmpty())reload()
    },{notifyUser("未能读取运行状态")})
}
