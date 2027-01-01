package studio.clash.android

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.*

private data class AppEntry(val pkg:String,val name:String,val system:Boolean=false)

@Composable internal fun AppPicker(model:StudioModel,route:Screen){
    val ctx=LocalContext.current
    val ws=model.work
    val index=route.id.toIntOrNull()?:-1
    val module=ws.modules.getOrNull(index)
    val simulate=route.title=="分流预演"
    val bind=route.title=="选择应用"
    if(bind && module==null){Hint("模块已变化，请返回重试");return}
    val entries by produceState<List<AppEntry>?>(null,ws.id){
        value=withContext(Dispatchers.IO){
            val pm=ctx.packageManager
            runCatching{pm.getInstalledApplications(0).filter{it.packageName!=ctx.packageName}
                .map{AppEntry(it.packageName,runCatching{it.loadLabel(pm).toString()}.getOrDefault(it.packageName),
                    it.flags and ApplicationInfo.FLAG_SYSTEM!=0)}.sortedBy{it.name.lowercase()}
            }.getOrDefault(emptyList())
        }
    }
    var query by remember{mutableStateOf("")}
    var domain by remember{mutableStateOf("")}
    var source by remember{mutableStateOf<AppEntry?>(null)}
    var sys by remember{mutableStateOf(false)}
    var only by remember{mutableStateOf(false)}
    var draft by remember(ws.id){mutableStateOf(ws.policy)}
    var previous by remember{mutableStateOf(AppMode.EXCLUDE)}
    var chosen by remember(ws.id,index){mutableStateOf(module?.packages().orEmpty())}
    val selected=if(bind)chosen else draft.selected
    var warning by remember{mutableStateOf("")}
    var discard by remember{mutableStateOf(false)}
    val dirty=if(bind)chosen!=module?.packages() else draft!=ws.policy
    DisposableEffect(dirty,model.screen,model.busy){
        val block:()->Unit={if(model.busy.isEmpty())discard=true}
        if(model.screen==route && dirty)model.interceptBack=block
        onDispose{if(model.interceptBack===block)model.interceptBack=null}
    }
    fun select(names:Set<String>){if(bind)chosen=names else draft=draft.withSelection(names)}
    fun save(confirm:Boolean){
        val policy=if(bind)ws.policy.admit(chosen) else draft
        val rules=if(bind)bindApps(ws.modules,index,chosen) else ws.modules
        if(!confirm){
            val conflicts=mutableListOf<String>()
            if(bind){
                val bypass=chosen.filterNot(ws.policy::admits)
                val move=ws.modules.filterIndexed{i,m->i!=index && m.packages().any{it in chosen}}
                if(bypass.isNotEmpty())conflicts+="将允许 ${bypass.size} 个应用进入 VPN，包括 ${bypass.first()}。"
                if(move.isNotEmpty())conflicts+="从 ${move.joinToString("、"){it.title}} 移动重复包名规则。"
            }else{
                val blocked=rules.flatMap{it.packages()}.distinct().filter{ws.policy.admits(it)&&!policy.admits(it)}
                if(blocked.isNotEmpty())conflicts+="${blocked.size} 个应用将绕过 VPN，对应规则保留但无法匹配。"
            }
            if(conflicts.isNotEmpty()){warning=conflicts.joinToString("\n");return}
        }
        warning=""
        model.savePolicy(PolicyBackup(rules,policy),route)
    }
    if(discard || warning.isNotEmpty())Sheet(if(discard)"放弃更改？" else "确认应用范围",{discard=false;warning=""}){
        Hint(if(discard)"返回后将丢弃本次应用选择。" else warning)
        Button({if(discard){discard=false;model.leave()}else save(true)},Modifier.fillMaxWidth()){
            Text(if(discard)"放弃更改" else "确认并应用")
        }
        TextButton({discard=false;warning=""}){Text("取消")}
    }
    val all=remember(entries,ws.modules,ws.policy){
        val known=ws.policy.include+ws.policy.exclude+ws.modules.flatMap{it.packages()}
        val available=entries.orEmpty()
        available+(known-available.map{it.pkg}.toSet()).map{AppEntry(it,"未安装或不可见")}
    }
    val shown=remember(all,query,sys,only,selected){
        all.filter{(!it.system || sys || it.pkg in selected) && (!only || it.pkg in selected) &&
            (it.name.contains(query.trim(),true)||it.pkg.contains(query.trim(),true))}
    }
    val list=rememberLazyListState()
    LaunchedEffect(query,only,sys,draft.mode){list.scrollToItem(0)}
    Column(Modifier.fillMaxSize()){
        LazyColumn(Modifier.weight(1f),state=list,verticalArrangement=Arrangement.spacedBy(9.dp),contentPadding=PaddingValues(bottom=16.dp)){
            if(simulate)item{
                val app=source
                val hit=app?.let{runCatching{predict(ws,model.mode,it.pkg,domain)}.getOrElse{Prediction("域名无效","请填写域名，不含协议和路径")}}
                SummaryCard("route",app?.name?:"分流预演",hit?.result?:"选择来源应用",hit?.reason?:"仅预演包名和域名，不发起网络请求。")
                hit?.index?.let{n->TextButton({model.navigate(3,"模块详情",n.toString())}){Text("查看命中模块")}}
                OutlinedTextField(domain,{domain=it.take(253)},Modifier.fillMaxWidth(),label={Text("目标域名 · 可选")},singleLine=true)
                Hint("不检查 IP、订阅规则或实际网络。共享 UID 可能影响应用识别。")
            }else if(bind)item{
                Panel(selected=true){Line("route",module!!.title,"匹配后使用 ${module.target} · "+if(module.enabled)"已开启" else "已暂停")}
                Hint("选择后生成包名规则。已停用的规则保留原开关。")
            }else item{
                val enabled=draft.mode!=AppMode.ALL
                Panel{Line("shield","按应用筛选","关闭时所有应用都进入 VPN"){
                    Switch(enabled,{if(!it)previous=draft.mode;draft=draft.copy(mode=if(it)previous else AppMode.ALL)})
                }}
                if(enabled){
                    Options(listOf("排除选中","仅允许选中"),if(draft.mode==AppMode.EXCLUDE)"排除选中" else "仅允许选中"){
                        draft=draft.copy(mode=if(it=="排除选中")AppMode.EXCLUDE else AppMode.INCLUDE)
                    }
                    Hint(if(draft.mode==AppMode.EXCLUDE)"选中的应用绕过 VPN，其余按规则分流。" else "只有选中的应用进入 VPN，再按规则分流。")
                }
            }
            if(simulate || bind || draft.mode!=AppMode.ALL){
                item{
                    OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(24.dp),
                        leadingIcon={Symbol("find")},placeholder={Text("搜索应用名称或包名")})
                    Hint("仅列出系统允许查看的应用及已保存的包名。")
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=gap){
                        if(!simulate)FilterChip(only,{only=!only},{Text("已选 ${selected.size}")})
                        FilterChip(sys,{sys=!sys},{Text("系统应用")})
                        if(!simulate)TextButton({select(emptySet());only=false}){Text("清空选择")}
                    }
                }
                if(entries==null)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
                else if(shown.isEmpty())item{Hint("没有匹配的应用。仅显示系统允许查询的应用。")}
                items(shown,key={it.pkg}){app->
                    val checked=if(simulate)source==app else app.pkg in selected
                    val image by produceState<ImageBitmap?>(null,app.pkg){
                        value=withContext(Dispatchers.IO){runCatching{ctx.packageManager.getApplicationIcon(app.pkg).toBitmap(100,100).asImageBitmap()}.getOrNull()}
                    }
                    Surface(shape=RoundedCornerShape(18.dp),color=colors.surface){
                        Row(Modifier.fillMaxWidth().toggleable(checked,role=if(simulate)Role.RadioButton else Role.Checkbox){
                            if(simulate)source=app else select(if(it)selected+app.pkg else selected-app.pkg)
                        }.padding(horizontal=14.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=gap){
                            image?.let{Image(it,null,Modifier.size(38.dp))}?:Symbol("dock")
                            Column(Modifier.weight(1f)){
                                Title(app.name,15)
                                Text(app.pkg,color=muted,style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                            if(bind&&!ws.policy.admits(app.pkg))Hint("已绕过")
                            if(simulate)RadioButton(checked,null) else Checkbox(checked,null)
                        }
                    }
                }
            }
        }
        if(simulate)LaunchedEffect(source){if(source!=null)list.animateScrollToItem(0)}
        else Button({save(false)},Modifier.fillMaxWidth().padding(vertical=10.dp).height(48.dp),
            enabled=model.busy.isEmpty()&&dirty&&(bind || draft.mode!=AppMode.INCLUDE || selected.isNotEmpty())){
            Text(if(bind)"保存匹配 · ${selected.size}" else if(draft.mode==AppMode.INCLUDE&&selected.isEmpty())"请至少允许一个应用" else "应用更改")
        }
    }
}
