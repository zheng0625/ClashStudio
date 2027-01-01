package studio.clash.android

import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable private fun Preference(m:StudioModel,title:String,key:String,hint:String="",initial:Boolean=false,change:(Boolean)->Unit={}){
    var state by remember(key){mutableStateOf(m.prefs.getBoolean(key,initial))}
    Line("shield",title,hint){
        Switch(state,{enabled->
            m.prefs.edit().putBoolean(key,enabled).apply()
            change(enabled)
            state=m.prefs.getBoolean(key,initial)
        })
    }
}
@Composable internal fun SubscriptionSchedule(m:StudioModel,id:String){
    val context=LocalContext.current
    val intervals=linkedMapOf("手动" to 0,"6 小时" to 6,"每天" to 24,"每周" to 168)
    val key="period:$id"
    var period by remember(id){mutableIntStateOf(m.prefs.getInt(key,0))}
    Hint("更新频率 · 系统按网络与电量安排")
    Options(intervals.keys.toList(),intervals.entries.first{it.value==period}.key){
        period=intervals.getValue(it)
        m.prefs.edit().putInt(key,period).remove("after:$id").apply()
        context.scheduleUpdates()
    }
    if(period>0){
        Preference(m,"仅 Wi-Fi 更新","wifi:$id",initial=true)
        Preference(m,"失败后重试","retry:$id","最早 15 分钟后",true)
        Hint("更新正在使用的订阅会重新应用配置，网络可能短暂中断。")
    }
}

@Composable internal fun Maintenance(m:StudioModel,route:Screen){
    val ctx=LocalContext.current
    val app=ctx.applicationContext as StudioApplication
    val scope=rememberCoroutineScope()
    val ws=m.work
    val events by StudioEvents.lines.collectAsState()
    var pending by remember{mutableStateOf<PolicyBackup?>(null)}
    var confirmGeo by remember{mutableStateOf<Boolean?>(null)}
    var checking by remember{mutableStateOf(false)}
    var verified by remember{mutableStateOf<Map<String,Boolean>>(emptyMap())}
    var result by remember{mutableStateOf<List<Pair<String,String>>>(emptyList())}
    var addresses by remember(m.runtime.running,m.work.id,m.mode){mutableStateOf<List<String>>(emptyList())}
    var querying by remember{mutableStateOf(false)}
    val geo=remember{WorkspaceRepository(app).geoData}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->
        if(uri!=null)scope.launch{
            val ok=withContext(Dispatchers.IO){runCatching{
                val text=PolicyBackup(ws.modules,ws.policy).encode().toString()
                check(text.toByteArray().size<=4194304)
                checkNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use{it.write(text)}
            }.isSuccess}
            m.notifyUser(if(ok)"已导出备份" else "无法写入备份")
        }
    }
    val restore=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)scope.launch{
            pending=withContext(Dispatchers.IO){runCatching{
                val text=checkNotNull(ctx.contentResolver.openInputStream(uri)).use{input->
                    val data=ByteArray(4194305)
                    var size=0
                    while(size<data.size){
                        val n=input.read(data,size,data.size-size)
                        if(n<=0)break
                        size+=n
                    }
                    check(size<data.size)
                    String(data,0,size,Charsets.UTF_8)
                }
                PolicyBackup.decode(JSONObject(text))
            }.getOrNull()}
            if(pending==null)m.notifyUser("备份无效或超过 4 MB")
        }
    }
    if(route.title=="地理数据")LaunchedEffect(m.busy){
        if(m.busy.isEmpty()){
            checking=true
            verified=withContext(Dispatchers.IO){runCatching{geo.verify()}.getOrDefault(emptyMap())}
            checking=false
        }
    }
    LazyColumn(verticalArrangement=gap,contentPadding=PaddingValues(bottom=32.dp)){
        when(route.title){
            "自动化"->item{
                SummaryCard("bolt","系统集成","自动化与快捷操作","自动连接使用上次订阅的规则模式，需要已有 VPN 授权。")
                Spacer(Modifier.height(12.dp))
                Segments(listOf("连接","快捷操作")){page->Panel{
                    if(page==0){
                        Preference(m,"开机自动连接","boot","解锁后尝试，可能替换其他 VPN")
                        Preference(m,"网络恢复后重连","roam","仅在所有物理网络断开后尝试一次"){app.watchNetworks(it)}
                        Preference(m,"省电模式","eco","降低通知栏的流量刷新频率")
                    }else{
                        Preference(m,"通知栏切换节点","notifyNodes","点击打开代理页，节点名称不出现在通知里",true)
                        Line("dock","快捷设置磁贴","从系统下拉面板连接或断开",{
                            if(Build.VERSION.SDK_INT>=33){
                                ctx.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
                                    ComponentName(ctx,StudioTile::class.java),"Clash Studio",
                                    Icon.createWithResource(ctx,R.drawable.ic_launcher_foreground),ctx.mainExecutor
                                ){code->m.notifyUser(if(code==1||code==2)"磁贴已添加" else "请在快捷设置中手动添加")}
                            }else m.notifyUser("请下拉快捷设置，编辑并添加 Clash Studio 磁贴")
                        })
                    }
                }}
            }
            "备份与迁移"->item{
                SummaryCard("folder","当前订阅",ws.profile?.text("title")?:"先添加订阅","仅导出当前订阅的分流模块和全局应用范围")
                Panel{
                    Line("route","精准分流","${ws.modules.size} 个模块")
                    Line("dock","分应用代理",ws.policy.summary)
                    Hint("文件为明文，包含包名、域名和出口名称。请妥善保存。不包含订阅链接、节点凭据、日志或共享密码。")
                }
                Button({export.launch("ClashStudio-routing.json")},Modifier.fillMaxWidth(),enabled=ws.profile!=null){Text("导出备份")}
                OutlinedButton({restore.launch(arrayOf("application/json","text/plain","application/octet-stream"))},Modifier.fillMaxWidth(),enabled=ws.profile!=null){Text("选择备份并预览")}
            }
            "地理数据"->item{
                SummaryCard("globe","离线资源",if(checking)"正在校验" else "${verified.values.count{it}} / 4 已验证","按内置清单或上次下载的 SHA-256 校验")
                Panel{
                    verified.forEach{(name,ok)->Line("globe",name,if(ok)"已验证" else "缺失或版本不同")}
                    Preference(m,"每周自动更新","weeklyGeo","仅在 Wi-Fi 且 VPN 断开时执行"){ctx.scheduleUpdates()}
                    Hint("更新从 MetaCubeX 的 jsDelivr 镜像下载数据和校验文件。替换前请断开 VPN。")
                }
                for(remote in listOf(true,false))OutlinedButton({confirmGeo=remote},Modifier.fillMaxWidth(),
                    enabled=!checking && m.busy.isEmpty() && !m.runtime.running){Text(if(remote)"下载并校验更新" else "恢复内置数据")}
            }
            "网络诊断"->item{
                SummaryCard("pulse","网络检查",if(checking)"检测中" else if(result.isEmpty())"网络自检" else "检测完成","检查 VPN 授权、配置、应用范围、ipwho.is 的 DNS 解析和本机监听端口。")
                Panel{
                    result.forEach{(title,value)->Line("shield",title,value)}
                    Line("globe","出口 IP",when{
                        m.querying->"查询中"
                        m.masked->"地址已隐藏"
                        m.exit==null->"点击查询 · ipwho.is / ipify"
                        else->m.exit!!.ip.ifBlank{"暂时无法获取"}
                    },m::lookup)
                    Line("globe","IPv4 / IPv6 出口",if(querying)"查询中" else "分别通过 ipify 查询，按当前路由访问",{
                        if(!querying)scope.launch{
                            querying=true
                            try{
                                addresses=listOf(false,true).map{v6->async(Dispatchers.IO){
                                    runCatching{CoreRuntime.INSTANCE.diagnosticAddress(v6)}.getOrDefault("不可达")
                                }}.awaitAll()
                            }finally{querying=false}
                        }
                    })
                    addresses.forEachIndexed{i,address->Hint((if(i==0)"IPv4 · " else "IPv6 · ")+if(m.masked)"已隐藏" else address)}
                    Line("history","运行日志","本次进程的事件",{m.navigate(4,"运行日志")})
                    Line("globe","地理数据",click={m.navigate(4,"地理数据")})
                }
                Button({scope.launch{
                    checking=true
                    try{result=withContext(Dispatchers.IO){diagnose(app,ws)}}finally{checking=false}
                }},Modifier.fillMaxWidth(),enabled=!checking&&m.busy.isEmpty()){Text("开始检测")}
            }
            "运行日志"->{
                item{SummaryCard("history","本次进程","${events.size} 条事件","仅保留最近 100 条操作和后台事件，不记录访问地址。")}
                items(events){line->Panel{Line("clock",line)}}
                item{TextButton({StudioEvents.lines.value=emptyList()}){Text("清空日志")}}
            }
        }
    }
    pending?.let{next->Sheet("恢复到当前订阅？",{pending=null}){
        Hint("将替换 ${ws.profile?.text("title")} 的所有模块和全局 VPN 范围。请确认来源可信，运行中将重新连接。")
        Title(next.policy.summary)
        next.modules.take(8).forEach{Hint(it.title+" → "+it.target)}
        Button({m.savePolicy(next,route);pending=null},Modifier.fillMaxWidth(),enabled=m.busy.isEmpty()){Text("恢复 ${next.modules.size} 个模块及应用范围")}
    }}
    confirmGeo?.let{remote->Sheet("替换地理数据？",{confirmGeo=null}){
        Hint("校验通过后替换四个本地文件，自定义地理数据库也会被覆盖。")
        Button({confirmGeo=null;m.maintainGeo(remote)},Modifier.fillMaxWidth()){Text("确认替换")}
    }}
}
private fun diagnose(ctx:StudioApplication,ws:Workspace):List<Pair<String,String>>{
    fun checkItem(name:String,block:()->String)=name to runCatching(block).getOrDefault("未通过")
    return listOf(
        checkItem("VPN 授权"){if(VpnService.prepare(ctx)==null)"已授权" else "待授权"},
        checkItem("配置预检"){
            val preview=NativeApi.open(ctx.applicationContext.noBackupFilesDir).preview(ws.id)
            check(preview.getJSONArray("errors").length()==0)
            val config=CoreConfig.prepare(preview.getJSONObject("config"),ws.settings,ws.settings.getInt("mixed_port"))
            PreviewNetwork.configure(config,ws.settings,"rule",ctx.canShare())
            "配置结构与监听设置正常"
        },
        checkItem("应用范围"){ctx.installPolicy(ws.policy);ws.policy.summary},
        checkItem("系统 DNS"){
            val start=android.os.SystemClock.elapsedRealtime()
            java.net.InetAddress.getAllByName("ipwho.is")
            "${android.os.SystemClock.elapsedRealtime()-start} ms"
        },
        checkItem("本机代理"){
            if(!CoreRuntime.INSTANCE.status().optBoolean("running"))"未连接"
            else{java.net.Socket().use{it.connect(java.net.InetSocketAddress("127.0.0.1",ws.settings.getInt("mixed_port")),1500)};"端口可达"}
        }
    )
}
