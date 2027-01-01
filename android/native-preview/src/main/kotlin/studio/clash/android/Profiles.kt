package studio.clash.android

import kotlinx.coroutines.launch
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.grid.*
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

@Composable internal fun Subscriptions(m:StudioModel,route:Screen){
    val ws=m.work
    var sheet by remember{mutableStateOf("")}
    var selected by remember{mutableStateOf<JSONObject?>(null)}
    var title by remember{mutableStateOf("")}
    var input by remember{mutableStateOf("")}
    val open=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)m.add(title.ifBlank{"本地配置"},"file",uri=uri)
    }
    val scan=rememberLauncherForActivityResult(ScanContract()){result->
        result.contents?.let { input=it;sheet="订阅链接" }
    }
    fun edit(p:JSONObject){m.navigate(2,"订阅详情",p.getString("id"))}
    fun add(){title="";input="";sheet="添加订阅"}
    if(route.title.isNotEmpty()){
        val p=ws.profiles.firstOrNull{it.text("id")==route.id}
        if(p==null){
            LaunchedEffect(Unit){if(m.screen==route)m.back()}
            return
        }
        val active=ws.id==route.id
        val remote=p.text("source_type")=="url"
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=28.dp),verticalArrangement=gap){
            SummaryCard("folder",if(active)"当前订阅" else "备用订阅",p.text("title"),
                p.text("source_host").ifBlank{if(remote)"订阅链接" else "本地配置"})
            Segments(listOf("流量与有效期","更新与管理")){page ->
                Panel{
                    if(page==0){
                        p.optJSONObject("usage")?.let{quota->
                            if(!quota.isNull("remaining"))Title("剩余 "+bytes(quota.optLong("remaining")),22)
                        }
                        Usage(p)
                        Line("send","${p.optInt("proxy_count")} 个节点","${p.optInt("group_count")} 个策略组",
                            if(active)({m.navigate(1)}) else null)
                    }else{
                        if(remote)SubscriptionSchedule(m,p.getString("id"))
                        Line("pencil","重命名",p.text("title"),{selected=p;title=p.text("title");sheet="重命名"})
                        Line("trash","删除订阅","同时删除该订阅的分流模块",{selected=p;title=p.text("title");sheet="删除订阅"})
                    }
                }
            }
            if(remote)Button({m.editProfile(p,"更新")},Modifier.fillMaxWidth(),enabled=m.busy.isEmpty()){
                Text(if(m.busy=="更新订阅")"更新中…" else "更新订阅")
            }
            Hint("上次更新 · "+localTime(p.text("refreshed_at")))
            if(!active)FilledTonalButton({m.switchTo(route.id)},Modifier.fillMaxWidth()){Text("切换到此订阅")}
        }
    }else LazyColumn(contentPadding=bottomSpace,verticalArrangement=gap){
        val p=ws.profile
        if(p!=null){
            item {
                val quota=p.optJSONObject("usage")
                val warning=(quota?.optDouble("percent",0.0)?:0.0)>=90
                Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp,24.dp,8.dp,8.dp))
                    .pressFeedback{edit(p)}.background(if(warning)lerp(colors.surface,Color(0xffffa339),.18f) else colors.primaryContainer)
                    .padding(16.dp),verticalArrangement=gap){
                    Line("folder",p.getString("title"),"当前订阅 · "+p.text("source_host").ifEmpty{if(p.optString("source_type")=="demo")"示例" else "本地"}){Tool("more","管理当前订阅"){edit(p)}}
                    val usage=p.optJSONObject("usage")
                    if(usage!=null && !usage.isNull("remaining")){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Box(Modifier.weight(1f)){Hint("剩余流量")}
                            if(warning)Tag("额度将用尽",colors.error)
                        }
                        Title(bytes(usage.getLong("remaining")),30)
                    }
                    Usage(p)
                }
                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    listOf(1,3).forEach { tab ->
                        val left=tab==1
                        val shape=if(left)RoundedCornerShape(8.dp,8.dp,8.dp,24.dp) else RoundedCornerShape(8.dp,8.dp,24.dp,8.dp)
                        Row(Modifier.weight(1f).clip(shape).background(lerp(colors.surface,blue,.075f))
                            .pressFeedback{m.navigate(tab)}.heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.Center){
                            Symbol(if(left)"send" else "route",size=18)
                            Text(if(left)"  ${p.optInt("proxy_count")} 个节点" else "  ${ws.modules.count{it.enabled}} 个模块已开",
                                color=blue,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                        }
                    }
                }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Symbol("clock",muted,16)
                    Box(Modifier.weight(1f).padding(start=5.dp)){Hint("更新于 "+localTime(p.text("refreshed_at")))}
                    if(p.optString("source_type")=="url")Button({m.editProfile(p,"更新")}){Text("更新订阅")}
                }
            }
        }else item{Panel{Title("添加第一份订阅",21);Hint(if(BuildConfig.PREVIEW)"预览版独立保存配置，不读取正式版数据。可先导入离线示例查看界面。" else "请导入订阅链接或本地配置。原生版使用独立配置目录，升级后需重新导入。")}}
        item{Row(verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.weight(1f)){Title("其他订阅  "+(ws.profiles.size-1).coerceAtLeast(0))}
            FilledTonalButton(onClick=::add){Symbol("plus");Text(" 添加订阅")}
        }}
        items(ws.profiles.filter{it.optString("id")!=ws.id},key={it.getString("id")}){other->
            Panel(click={edit(other)}){
                Line("folder",other.getString("title"),"${other.optInt("proxy_count")} 个节点"){Tool("more","管理订阅"){edit(other)}}
                Usage(other)
                OutlinedButton({m.switchTo(other.getString("id"))},Modifier.align(Alignment.End)){Text("切换")}
            }
        }
    }
    if(sheet!="")Sheet(sheet,{sheet=""}){
        when(sheet){
            "添加订阅"->{
                Line("link","订阅链接","仅支持 HTTPS",{sheet="订阅链接"})
                Line("qr","扫描二维码","识别后确认导入",{sheet="";scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setPrompt("扫描订阅二维码"))})
                Line("folder","本地 YAML","最多 8 MB",{sheet="";open.launch(arrayOf("*/*"))})
                Line("code","粘贴配置","Clash YAML",{sheet="粘贴配置"})
                if(BuildConfig.PREVIEW)Line("info","离线示例","仅查看界面，不提供实际代理",{sheet="";m.add("示例订阅","demo")})
            }
            "删除订阅"->{
                Text("确认删除「$title」及其分流配置？此操作无法撤回。")
                Button({sheet="";m.editProfile(selected!!,"删除")}){Text("确认删除")}
            }
            else->{
                OutlinedTextField(title,{title=it.take(100)},label={Text("订阅名称")},singleLine=true)
                if(sheet!="重命名")OutlinedTextField(input,{input=it},Modifier.fillMaxWidth().heightIn(max=180.dp),
                    label={Text(if(sheet=="订阅链接")"https://" else "YAML")},singleLine=sheet=="订阅链接")
                Button({
                    if(sheet=="重命名")m.editProfile(selected!!,sheet,title)
                    else m.add(title,if(sheet=="订阅链接")"url" else "file",input)
                    sheet="";input=""
                },enabled=title.isNotBlank()&&(sheet=="重命名"||input.isNotBlank())){Text("保存")}
            }
        }
    }
}

@Composable internal fun ProxyScreen(m:StudioModel,probe:FrameProbe?){
    val w=m.work
    val group=w.groups.firstOrNull{it.name==m.groupName}?:w.groups.firstOrNull()
    if(group==null){Button({m.navigate(2)}){Text("先添加订阅")};return}
    var query by rememberSaveable{mutableStateOf("")}
    var fav by rememberSaveable{mutableStateOf(false)}
    var sorted by rememberSaveable{mutableStateOf(false)}
    var single by remember{mutableStateOf(m.prefs.getBoolean("single",false))}
    var filters by remember{mutableStateOf(false)}
    var type by rememberSaveable{mutableStateOf("")}
    var region by rememberSaveable(group.name){mutableStateOf("")}
    val regions=w.regions
    val starred=if(fav)m.favorites else emptySet()
    val filtered=remember(group.members,region,regions,fav,starred,type,w.types,query){
        if(region.isEmpty()&&!fav&&type.isEmpty()&&query.isBlank())group.members
        else group.members.filter { name->
            (region.isEmpty()||regions[name]==region)&&(!fav||name in starred)&&(type==""||w.types[name]==type)&&
                (name.contains(query,true)||w.types[name].orEmpty().contains(query,true))
        }
    }
    // Batch tests update many rows. Keep their positions stable until the batch ends.
    val testing=sorted && m.probes.testingActive
    val list=remember(filtered,sorted,testing,m.probes.sortRevision){
        if(!sorted)filtered else filtered.sortedBy{n->m.probes.delays[n]?.takeIf{it>0}?:Int.MAX_VALUE}
    }
    val favorites=m.favorites
    val favoriteCount=remember(group.members,favorites){
        if(favorites.isEmpty())0 else group.members.count{it in favorites}
    }
    val groupNames=remember(w.groups){w.groups.map{it.name}}
    val running=m.runtime.running
    val state=rememberLazyGridState()
    if(BuildConfig.PREVIEW && probe?.running==true && m.screen==Screen(1)){
        LaunchedEffect(state,probe) {
            try {
                snapshotFlow { state.isScrollInProgress }.collect { probe.gridScrolling(it) }
            } finally {
                probe.gridScrolling(false)
            }
        }
    }
    var initialized by remember{mutableStateOf(false)}
    LaunchedEffect(group.name,query,fav,type,region){
        if(initialized)state.scrollToItem(0)
        initialized=true
    }
    LazyVerticalGrid(if(single)GridCells.Fixed(1) else GridCells.Adaptive(154.dp),state=state,
        contentPadding=bottomSpace,horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        item(contentType="header",span={GridItemSpan(maxLineSpan)}){
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                LazyRow(horizontalArrangement=Arrangement.spacedBy(7.dp)){
                    items(groupNames.size){index->
                        val name=groupNames[index]
                        FilterChip(name==group.name,{m.groupName=name;query="";type="";fav=false},
                            {Text(name)},shape=CircleShape)
                    }
                }
                Panel(selected=true){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){
                            Hint(w.profile?.text("title").orEmpty()+" · "+when{
                                m.mode=="direct"->"直连模式，已选节点待用"
                                !group.manual->"自动策略 · 只读"
                                running->"当前出口"
                                else->"已选节点"
                            })
                            Title(group.selected.ifEmpty{"未选择"})
                            m.probes.delays[group.selected]?.takeIf{it>0}?.let{Tag("$it ms",if(it>100)muted else green)}
                        }
                        Button({m.test(group.members)},contentPadding=PaddingValues(horizontal=12.dp)){Symbol("bolt",colors.onPrimary,16);Text(if(m.probes.testing.isEmpty())" 全部测速" else " 取消测速")}
                    }
                    if(m.probes.testing.isNotEmpty()){
                        val progress=animateFloatAsState(1f-m.probes.testing.size.toFloat()/m.probes.testCount.coerceAtLeast(1),
                            if(LocalMotionEnabled.current)tween(200) else snap(),label="测速")
                        LinearProgressIndicator(progress={progress.value},modifier=Modifier.fillMaxWidth())
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically){
                    OutlinedTextField(query,{query=it},Modifier.weight(1f),leadingIcon={Symbol("find",muted)},placeholder={Text("搜索地区、节点或协议",fontSize=14.sp)},singleLine=true,shape=RoundedCornerShape(16.dp))
                    Tool("edit","筛选与布局"){filters=true}
                }
                Row(verticalAlignment=Alignment.CenterVertically){
                    FilterChip(!fav,{fav=false},{Text("全部 ${group.members.size}")},shape=CircleShape)
                    Spacer(Modifier.width(5.dp))
                    FilterChip(fav,{fav=true},{Text("收藏 $favoriteCount")},shape=CircleShape)
                    Spacer(Modifier.weight(1f))
                    TextButton({sorted=!sorted}){Text(if(sorted)"延迟升序" else "延迟排序")}
                }
                if(region!=""||type!="")TextButton({region="";type=""}){Text(listOf(region,type).filter{it!=""}.joinToString(" · ")+"  ×")}
                if(list.isEmpty())Hint("无匹配节点，请调整搜索或筛选")
            }
        }
        items(list.size,contentType={if(single)"row" else "tile"}){i->
            val name=list[i]
            val selected=name==group.selected
            fun info(){m.navigate(1,"节点详情",name)}
            if(single){
                Surface(shape=RoundedCornerShape(18.dp),color=if(selected)colors.primaryContainer else colors.surface,
                    border=BorderStroke(1.dp,if(selected)blue else colors.outlineVariant)){
                    Row(Modifier.fillMaxWidth().clickable(enabled=group.manual&&!selected){m.select(group,name)}
                        .padding(start=14.dp,end=4.dp).heightIn(min=66.dp),verticalAlignment=Alignment.CenterVertically){
                        if(selected)Symbol("check",size=17)
                        Column(Modifier.weight(1f).padding(horizontal=6.dp)){
                            Title(name,15)
                            Hint(w.types[name]?:"策略组或内置出口")
                        }
                        if(name in w.types) NodeDelay(m,name)
                        Tool("info","查看 $name 详情",::info)
                        Favorite(m,name)
                    }
                }
            }else NodeTile(selected,group.manual&&!selected,{m.select(group,name)}){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.weight(1f)){Title(name,15)}
                    if(selected)Symbol("check",size=16)
                    Favorite(m,name)
                }
                Hint(w.types[name]?:if(name=="DIRECT"||name=="REJECT")"内置出口" else "策略组")
                Row(verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.weight(1f)){if(name in w.types)NodeDelay(m,name)}
                    Tool("info","查看 $name 详情",::info)
                }
            }
        }
    }
    if(filters)Sheet("筛选与布局",{filters=false}){
        Line("dock","紧凑单列"){Switch(single,{single=it;m.prefs.edit().putBoolean("single",it).apply()})}
        val choices=remember(group.members,regions){group.members.mapNotNull{regions[it]}.filter{it.isNotEmpty()}.distinct()}
        if(choices.isNotEmpty()){
            Hint("地区 · 按节点名称识别")
            Options(listOf("全部")+choices,region.ifEmpty{"全部"}){region=if(it=="全部")"" else it}
        }
        Hint("协议")
        Options(listOf("全部")+w.types.values.distinct(),type.ifEmpty{"全部"}){type=if(it=="全部")"" else it}
        Button({filters=false}){Text("完成")}
    }
}

@Composable private fun NodeDelay(m:StudioModel,name:String){
    val ms=remember(m,name){derivedStateOf { m.probes.delays[name] }}.value
    val pending by remember(m,name){derivedStateOf { name in m.probes.testing }}
    val status=when{ pending->"测速中";ms==null->"测速";ms<=0->"超时";else->"$ms ms" }
    Box(Modifier.heightIn(min=44.dp).clickable(enabled=!m.probes.testingActive){m.test(listOf(name))},contentAlignment=Alignment.CenterStart){
        Tag(status,when{ms==null||pending->blue;ms<=0->colors.error;ms>100->if(colors.surface.luminance()<.5f)Color(0xffffbf79) else Color(0xff985215);else->green})
    }
}

private fun localTime(raw:String)=runCatching {
    java.time.Instant.parse(raw).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
}.getOrDefault("未知")

private val regionNames = listOf(
    "香港" to "香港|港区|🇭🇰|Hong Kong|HK", "台湾" to "台湾|台灣|🇹🇼|Taiwan|TW",
    "日本" to "日本|东京|大阪|🇯🇵|Japan|JP", "新加坡" to "新加坡|狮城|🇸🇬|Singapore|SG",
    "美国" to "美国|美國|洛杉矶|🇺🇸|United States|US|USA", "韩国" to "韩国|首尔|🇰🇷|Korea|KR",
    "英国" to "英国|伦敦|🇬🇧|London|GB|UK", "德国" to "德国|🇩🇪|Germany|DE"
).map { (label,pattern)-> label to Regex("(?<![a-z])($pattern)(?![a-z])",RegexOption.IGNORE_CASE) }
internal fun nodeRegion(name:String)=regionNames.firstOrNull{it.second.containsMatchIn(name)}?.first.orEmpty()

// Let Material handle the ripple and clipping. No per-cell press animation or shadow layer.
@Composable private fun NodeTile(selected:Boolean, enabled:Boolean, select:()->Unit,
                                 content:@Composable ColumnScope.()->Unit) {
    val shape=RoundedCornerShape(20.dp)
    val border=BorderStroke(if(selected)1.5.dp else .6.dp,if(selected)blue else colors.outlineVariant)
    val fill=if(selected)colors.primaryContainer else colors.surface
    val body:@Composable ()->Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=13.dp),
            verticalArrangement=Arrangement.spacedBy(6.dp),content=content)
    }
    if(enabled) Surface(onClick=select,shape=shape,color=fill,border=border,content=body)
    else Surface(shape=shape,color=fill,border=border,content=body)
}

@Composable private fun Favorite(m:StudioModel,name:String) {
    val selected by remember(m,name){derivedStateOf { name in m.favorites }}
    val motion=LocalMotionEnabled.current
    var pop by remember(name){mutableStateOf<Animatable<Float,AnimationVector1D>?>(null)}
    val scope=rememberCoroutineScope()
    IconToggleButton(selected,{checked->
        m.favorite(name)
        pop=null
        if(motion && checked){
            val animation=Animatable(.8f)
            pop=animation
            scope.launch {
                animation.animateTo(1f,keyframes{durationMillis=340;1.24f at 140})
                if(pop===animation)pop=null
            }
        }
    },Modifier.size(40.dp)){
        val animation=pop
        Box(if(animation==null)Modifier else Modifier.graphicsLayer{
            scaleX=animation.value;scaleY=scaleX;rotationZ=(scaleX-1f)*45f
        }){Symbol("star",if(selected)Color(0xffdd9014) else muted,18)}
    }
}
