package studio.clash.android

import android.app.*
import android.app.job.*
import android.content.*
import android.net.*
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter

internal val workspaceLock=Mutex()
internal val workspaceUpdates=MutableSharedFlow<Unit>(extraBufferCapacity=1)
internal const val NODE_ACTION="studio.clash.android.OPEN_NODES"
internal val Context.studioPrefs get()=getSharedPreferences("v11",0)
internal object StudioEvents {
    val lines=MutableStateFlow<List<String>>(emptyList())
    @Synchronized fun add(label:String){
        val time=LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        lines.value=listOf("$time  $label")+lines.value.take(99)
    }
}

class StudioApplication:Application(),ClashVpnService.Extension {
    // Keep the WebView workspace untouched across an in-place upgrade.
    override fun getNoBackupFilesDir():java.io.File {
        val root=super.getNoBackupFilesDir()
        if(BuildConfig.PREVIEW)return root
        return java.io.File(root,"native-v1").also{if(!it.isDirectory)check(it.mkdirs() || it.isDirectory)}
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    override fun filterApplications(builder:VpnService.Builder){installPolicy(readPolicy(),builder)}
    override fun notificationInterval()=if(studioPrefs.getBoolean("eco",false))3000 else 1000
    override fun customize(notification:Notification.Builder){
        if(!studioPrefs.getBoolean("notifyNodes",true))return
        val intent=Intent(this,MainActivity::class.java).setAction(NODE_ACTION)
        val action=PendingIntent.getActivity(this,11,intent,PendingIntent.FLAG_IMMUTABLE)
        notification.addAction(Notification.Action.Builder(null,"切换节点",action).build())
            .setVisibility(Notification.VISIBILITY_PRIVATE)
    }
    override fun onCreate(){
        super.onCreate()
        CoreRuntime.INSTANCE.attach(this)
        // Only watch physical network loss while explicitly enabled. Ignore the VPN itself.
        if(studioPrefs.getBoolean("roam",false))watchNetworks(true)
    }
    private var watcher:ConnectivityManager.NetworkCallback?=null
    @Volatile private var reconnect:Job?=null
    fun watchNetworks(enabled:Boolean){
        val cm=getSystemService(ConnectivityManager::class.java)?:return
        watcher?.let{runCatching{cm.unregisterNetworkCallback(it)}}
        watcher=null
        reconnect?.cancel()
        if(!enabled)return
        val core=CoreRuntime.INSTANCE
        val request=NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        val listener=object:ConnectivityManager.NetworkCallback(){
            private val paths=mutableSetOf<Network>()
            private var lost:Long?=null
            override fun onLost(network:Network){
                paths.remove(network)
                if(paths.isEmpty()&&core.status().optBoolean("running"))lost=core.startEpoch()
            }
            override fun onAvailable(network:Network){
                paths.add(network)
                val epoch=lost?:return
                lost=null
                reconnect?.cancel()
                reconnect=scope.launch{
                    delay(2500)
                    runCatching {
                        workspaceLock.withLock {
                            if(!studioPrefs.getBoolean("roam",false)||epoch!=core.startEpoch()||!core.status().optBoolean("running"))return@withLock
                            val repo=WorkspaceRepository(this@StudioApplication)
                            val ws=repo.load("",Workspace())
                            if(epoch!=core.startEpoch()||!core.uses(ws.id))return@withLock
                            repo.modify(ws,WorkspaceRepository.Change.SWITCH,epoch){ws.id}
                            StudioEvents.add("网络恢复，已重连")
                            workspaceUpdates.tryEmit(Unit)
                        }
                    }.onFailure{if(it !is CancellationException)StudioEvents.add("网络恢复后重连失败")}
                }
            }
        }
        try{cm.registerNetworkCallback(request,listener);watcher=listener}
        catch(_:RuntimeException){studioPrefs.edit().putBoolean("roam",false).apply();StudioEvents.add("无法监听网络")}
    }
}
private suspend fun Application.connectSaved(epoch:Long){
    val core=CoreRuntime.INSTANCE
    workspaceLock.withLock {
        val preferred=studioPrefs.getString("active","").orEmpty()
        check(preferred.isNotEmpty() && VpnService.prepare(this)==null)
        val repo=WorkspaceRepository(this)
        val ws=repo.load(preferred,Workspace())
        check(ws.id==preferred)
        if(epoch==core.startEpoch()&&!core.status().optBoolean("running")){
            repo.start(ws,"rule",epoch)
            StudioEvents.add("已连接上次订阅")
            workspaceUpdates.tryEmit(Unit)
        }
    }
}
class BootConnect:BroadcastReceiver(){
    override fun onReceive(ctx:Context,intent:Intent){
        if(intent.action!=Intent.ACTION_BOOT_COMPLETED || !ctx.studioPrefs.getBoolean("boot",false))return
        val pending=goAsync()
        val released=java.util.concurrent.atomic.AtomicBoolean()
        fun release(){if(released.compareAndSet(false,true))pending.finish()}
        // The foreground service owns long-running setup, never hold the broadcast for its 90 s timeout.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({release()},8000)
        val epoch=CoreRuntime.INSTANCE.startEpoch()
        CoroutineScope(Dispatchers.IO).launch{
            try{(ctx.applicationContext as Application).connectSaved(epoch)}
            catch(_:Exception){StudioEvents.add("开机连接失败，请检查授权与订阅")}
            finally{release()}
        }
    }
}
class StudioTile:TileService(){
    private val core=CoreRuntime.INSTANCE
    private var observation:Job?=null
    override fun onStartListening(){
        observation?.cancel()
        observation=CoroutineScope(Dispatchers.Main).launch{
            while(isActive){
                qsTile?.apply{state=if(core.status().optBoolean("running"))Tile.STATE_ACTIVE else Tile.STATE_INACTIVE;updateTile()}
                delay(1000)
            }
        }
    }
    override fun onStopListening(){observation?.cancel()}
    override fun onClick(){
        if(isLocked){unlockAndRun{onClick()};return}
        if(VpnService.prepare(this)!=null || studioPrefs.getString("active","").isNullOrBlank()){
            val open=Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if(Build.VERSION.SDK_INT>=34)startActivityAndCollapse(PendingIntent.getActivity(this,12,open,PendingIntent.FLAG_IMMUTABLE))
            else startActivity(open)
            return
        }
        val epoch=core.startEpoch()
        CoroutineScope(Dispatchers.IO).launch{
            try{
                if(core.status().optBoolean("running")||core.status().optString("phase")=="starting")core.stop()
                else application.connectSaved(epoch)
            }catch(_:Exception){StudioEvents.add("磁贴操作失败，请在应用内检查")}
        }
    }
}
internal fun Context.scheduleUpdates(){
    val scheduler=getSystemService(JobScheduler::class.java)?:return
    if(studioPrefs.all.none{(k,v)->k.startsWith("period:")&&v is Int&&v>0}&&!studioPrefs.getBoolean("weeklyGeo",false)){
        scheduler.cancel(1701);return
    }
    val job=JobInfo.Builder(1701,ComponentName(this,UpdateJob::class.java))
        .setPersisted(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(900000L).build()
    if(scheduler.schedule(job)!=JobScheduler.RESULT_SUCCESS)StudioEvents.add("系统未接受更新计划")
}

class UpdateJob:JobService(){
    private var worker:Job?=null
    override fun onStopJob(params:JobParameters):Boolean{worker?.cancel();return false}
    override fun onStartJob(params:JobParameters):Boolean{
        worker=CoroutineScope(Dispatchers.IO).launch{
            try{refreshDue()}catch(_:Exception){if(isActive)StudioEvents.add("后台更新中断")}
            finally{if(isActive)jobFinished(params,false)}
        }
        return true
    }
    private suspend fun refreshDue(){
        val prefs=studioPrefs
        val cm=getSystemService(ConnectivityManager::class.java)?:return
        val wifi=cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true
        val repo=WorkspaceRepository(application)
        val now=System.currentTimeMillis()
        val store=NativeApi.open(application.noBackupFilesDir).store
        for(p in store.list().objects()){
            val id=p.getString("id")
            val hours=prefs.getInt("period:$id",0)
            if(hours<=0 || p.optString("source_type")!="url" || (!wifi&&prefs.getBoolean("wifi:$id",true)))continue
            val last=runCatching{Instant.parse(p.getString("refreshed_at")).toEpochMilli()}.getOrDefault(0)
            if(now-last<hours*3600000L || now<prefs.getLong("after:$id",0))continue
            workspaceLock.withLock {
                currentCoroutineContext().ensureActive()
                val ws=repo.load(prefs.getString("active","").orEmpty(),Workspace())
                val current=ws.profiles.find{it.getString("id")==id}?:return@withLock
                if(current.optInt("revision")!=p.optInt("revision"))return@withLock
                try{
                    if(ws.id==id)repo.modify(ws,WorkspaceRepository.Change.PROFILE){repo.editProfile(p,"更新");id}
                    else repo.editProfile(p,"更新")
                    StudioEvents.add("订阅自动更新完成")
                    workspaceUpdates.tryEmit(Unit)
                }catch(e:CancellationException){throw e}
                catch(_:Exception){
                    prefs.edit().putLong("after:$id",now+if(prefs.getBoolean("retry:$id",true))900000L else hours*3600000L).apply()
                    StudioEvents.add("订阅自动更新失败")
                }
            }
        }
        if(wifi && prefs.getBoolean("weeklyGeo",false) && now-prefs.getLong("geoTime",0)>604800000L){
            workspaceLock.withLock {
                if(!CoreRuntime.INSTANCE.status().optBoolean("running")){
                    repo.geoData.refresh(true)
                    prefs.edit().putLong("geoTime",now).apply()
                    StudioEvents.add("地理数据已更新")
                }
            }
        }
    }
}
