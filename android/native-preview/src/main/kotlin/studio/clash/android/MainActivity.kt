package studio.clash.android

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
import android.Manifest
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.semantics.*
import androidx.lifecycle.*
import java.util.Locale
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalDensity

class MainActivity : ComponentActivity(){
    private var launchReport:LaunchReport?=null
    private val model:StudioModel by viewModels {
        androidx.lifecycle.viewmodel.viewModelFactory {
            addInitializer(StudioModel::class) { StudioModel(application) }
        }
    }
    private val consent=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){
        if(it.resultCode==RESULT_OK) model.start() else model.notifyUser("未授予 VPN 权限")
    }
    private val notification=registerForActivityResult(ActivityResultContracts.RequestPermission()){prepareVpn()}
    private fun prepareVpn(){
        runCatching {
            val intent=VpnService.prepare(this)
            if(intent==null)model.start() else consent.launch(intent)
        }.onFailure {model.notifyUser("系统无法打开 VPN 授权")}
    }
    private fun connect(){
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED &&
            !model.prefs.getBoolean("notification",false)){
            model.prefs.edit().putBoolean("notification",true).apply()
            notification.launch(Manifest.permission.POST_NOTIFICATIONS)
        }else prepareVpn()
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val report=LaunchReport(this)
        launchReport=report
        report.arm()
        if(report.showPrevious(this) { recreate() })return
        enableEdgeToEdge()
        if(intent.action==NODE_ACTION)model.navigate(1)
        setContent {
            LaunchedEffect(Unit){lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){model.observe()}}
            Studio(model,::connect,window)
        }
    }
    override fun onNewIntent(intent:android.content.Intent){
        super.onNewIntent(intent)
        if(intent.action==NODE_ACTION && model.interceptBack==null)model.navigate(1)
    }
    override fun onDestroy(){
        launchReport?.disarm()
        super.onDestroy()
    }
}

internal class Appearance(private val m:StudioModel){
    private val saved=m.prefs.all
    var tone by mutableIntStateOf((saved["tone"] as? Int)?.takeIf { it in brandColors.indices } ?: 0)
    var dark by mutableStateOf(saved["dark"] as? Boolean ?: false)
    var labels by mutableIntStateOf((saved["labels"] as? Int)?.takeIf { it in 0..2 } ?: 2)
    var liveBlur by mutableStateOf(saved["liveBlur"] as? Boolean ?: false)
    var highRefresh by mutableStateOf(saved["highRefresh"] as? Boolean ?: true)
    var animate by mutableStateOf(saved["animate"] as? Boolean ?: true)
    var order by mutableStateOf((saved["cards"] as? String).orEmpty().split(",").mapNotNull { it.toIntOrNull() }
        .filter { it in 0..4 }.distinct().let { it + ((0..4) - it.toSet()) })
    var hidden by mutableIntStateOf((saved["hidden"] as? Int ?: 0) and 31)
    fun persist(){ m.prefs.edit().putInt("tone",tone).putString("cards",order.joinToString(",")).putInt("hidden",hidden).putBoolean("dark",dark)
        .putBoolean("liveBlur",liveBlur).putBoolean("highRefresh",highRefresh).putInt("labels",labels).putBoolean("animate",animate).apply() }
}

internal val SlideCurve=CubicBezierEasing(.25f,.78f,.25f,1f)
private val tabs=listOf("首页","代理","订阅","分流","设置")
private val glyphs=listOf("home","globe","folder","route","gear")
@Composable private fun Studio(m:StudioModel,connect:()->Unit,window:android.view.Window){
    val look=remember{ Appearance(m) }
    val peak = refreshPreference(window,look.highRefresh)
    val glass = look.liveBlur && Build.VERSION.SDK_INT >= 31 && LocalView.current.isHardwareAccelerated
    val backdrop = if (glass) rememberGraphicsLayer() else null
    val probe=if(BuildConfig.PREVIEW)remember(window){FrameProbe(window)} else null
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    if(probe!=null)DisposableEffect(probe,lifecycle){
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)probe.stop()}
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer);probe.stop()}
    }
    var sourceSize by remember { mutableStateOf(IntSize.Zero) }
    val brand=brandColors[look.tone]
    val base=if(look.dark)Color(0xff101320) else Color.White
    val accent=if(look.dark)lerp(brand,Color.White,.53f) else brand
    val palette=(if(look.dark)darkColorScheme() else lightColorScheme()).copy(
        primary=accent,onPrimary=base,background=lerp(base,brand,if(look.dark).06f else .053f),
        surface=lerp(base,brand,if(look.dark).12f else 0f),
        primaryContainer=lerp(base,accent,if(look.dark).21f else .14f),
        onPrimaryContainer=accent,outlineVariant=lerp(base,accent,.16f),
        onSurface=if(look.dark)Color(0xfff0f2ff) else Color(0xff151d3c),
        onSurfaceVariant=if(look.dark)Color(0xffbfc8de) else Color(0xff555f78))
    val snack=remember{SnackbarHostState()}
    var dialog by remember { mutableStateOf("") }
    var tucked by remember { mutableStateOf(false) }
    LaunchedEffect(m.screen){ tucked=false }
    val density = LocalDensity.current.density
    val tracker = remember(m, density) {
        object : NestedScrollConnection {
            var tracked=m.screen
            var distance = 0f
            var delta = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if(tracked!=m.screen){tracked=m.screen;distance=0f;delta=0f}
                distance = (distance - consumed.y / density).coerceAtLeast(0f)
                delta += consumed.y / density
                if (kotlin.math.abs(delta) > 6 || distance < 8) {
                    tucked = distance > 54 && delta < 0
                    delta = 0f
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(Unit){m.events.collect{snack.currentSnackbarData?.dismiss();snack.showSnackbar(it)}}
    BackHandler(m.child.isNotEmpty()||m.page!=0){m.back()}
    CompositionLocalProvider(LocalMotionEnabled provides look.animate) {
        MaterialTheme(colorScheme=palette){
            Surface(Modifier.fillMaxSize(),color=colors.background,contentColor=colors.onSurface){
                Box(Modifier.safeDrawingPadding().imePadding(),contentAlignment=Alignment.TopCenter){
                    Box(Modifier.widthIn(max=680.dp).fillMaxSize()
                        .then(if(backdrop==null) Modifier else Modifier.onSizeChanged{sourceSize=it}.drawWithContent {
                            backdrop.record { this@drawWithContent.drawContent() }
                            drawLayer(backdrop)
                        }).clipToBounds()){
                        StudioNavigation(m.screen,look.animate,m.ready){ route ->
                            var more by remember{mutableStateOf(false)}
                            Column(Modifier.fillMaxSize().background(colors.background).padding(horizontal=16.dp)){
                            Row(Modifier.heightIn(min=60.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                if(route.title.isNotEmpty())Tool("back","返回"){m.back()}
                                Box(Modifier.weight(1f)){Title(route.title.ifEmpty{when(route.page){0->"Clash Studio";3->"精准分流";else->tabs[route.page]}},24)}
                                if(m.busy.isNotEmpty())CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp)
                                if(route==Screen())Tool("edit","首页布局"){dialog="首页布局"}
                                if(route.depth==0)Tool("history","操作记录"){m.navigate(4,"操作记录")}
                                Box {
                                    Tool("more","更多"){more=true}
                                    DropdownMenu(expanded=more,onDismissRequest={more=false}){
                                        DropdownMenuItem(text={Text("首页布局")},onClick={more=false;dialog="首页布局"})
                                        DropdownMenuItem(text={Text("外观与交互")},onClick={more=false;m.navigate(4,"外观与交互")})
                                        if(BuildConfig.PREVIEW)DropdownMenuItem(text={Text("帧耗时检测")},onClick={more=false;m.navigate(4,"帧耗时检测")})
                                        if(BuildConfig.PREVIEW)DropdownMenuItem(text={Text("重新加载")},onClick={more=false;m.reload()})
                                        DropdownMenuItem(text={Text(if(BuildConfig.PREVIEW)"关于原生预览" else "关于 Clash Studio")},onClick={more=false;m.navigate(4,"关于")})
                                    }
                                }
                            }
                                Box(Modifier.fillMaxSize().nestedScroll(tracker)){
                                    if(!m.ready) {
                                        if(m.busy.isNotEmpty())CircularProgressIndicator(Modifier.align(Alignment.Center))
                                        else Button(onClick=m::reload){Text("重试")}
                                    }else when(route.title){
                                        "分应用代理","选择应用","分流预演"->AppPicker(model=m,route=route)
                                        "自动化","备份与迁移","网络诊断","运行日志","地理数据"->Maintenance(m,route)
                                        else->when(route.page){
                                        0->Dashboard(m,connect,look){dialog="首页布局"}
                                        1->if(route.title.isEmpty())ProxyScreen(m,probe) else NodePage(m,route.id)
                                        2->Subscriptions(m,route)
                                        3->Routing(m,route)
                                        4->Settings(m,look,peak,route,probe)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    SnackbarHost(snack,Modifier.align(Alignment.BottomCenter).padding(bottom=89.dp))
                    androidx.compose.animation.AnimatedVisibility(m.child.isEmpty(),Modifier.align(Alignment.BottomCenter),
                        enter=slideInVertically(tween(if(look.animate)250 else 0)){it},
                        exit=slideOutVertically(tween(if(look.animate)180 else 0)){it}){
                        Dock(m,look,backdrop,sourceSize,tucked,probe,Modifier)
                    }
                    if(dialog=="首页布局") Sheet(dialog,{dialog=""}) {
                        val names=listOf("当前订阅","代理模式","实时速度与流量","当前代理与出口 IP","连接与分流")
                        look.order.forEachIndexed { index,id ->
                            val bit=1 shl id
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Checkbox(look.hidden and bit == 0,{look.hidden=look.hidden xor bit;look.persist()})
                                Box(Modifier.weight(1f)){Title(names[id],14)}
                                fun move(to:Int) {
                                    look.order=look.order.toMutableList().apply { add(to,removeAt(index)) }
                                    look.persist()
                                }
                                IconButton({move(index-1)},enabled=index>0){Symbol("up",LocalContentColor.current)}
                                IconButton({move(index+1)},enabled=index<4){Symbol("down",LocalContentColor.current)}
                            }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            TextButton({look.order=(0..4).toList();look.hidden=0;look.persist()}){Text("恢复默认")}
                            Button({dialog=""}){Text("完成")}
                        }
                    }
                }
            }
        }
    }
}

@androidx.annotation.RequiresApi(31)
private fun frostEffect(radius:Float):RenderEffect {
    val matrix=android.graphics.ColorMatrix().apply { setSaturation(1.65f) }
    val color=android.graphics.RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(matrix))
    return android.graphics.RenderEffect.createBlurEffect(radius,radius,color,android.graphics.Shader.TileMode.CLAMP)
        .asComposeRenderEffect()
}

@Composable private fun Dock(
    m:StudioModel, look:Appearance, backdrop:GraphicsLayer?, sourceSize:IntSize,
    tucked:Boolean, probe:FrameProbe?, modifier:Modifier
) {
    val travel = animateFloatAsState(m.page.toFloat(),
        if(look.animate) tween(360,easing=SlideCurve) else snap(),label="导航")
    val shrink = animateFloatAsState(if(tucked && look.animate) 1f else 0f,
        if(look.animate) tween(360,easing=CubicBezierEasing(.2f,.85f,.3f,1.2f)) else snap(),label="收起")
    val glass = backdrop!=null && sourceSize.width>0
    val paper=colors.background
    val tint = if(look.dark) Color(0xff242e43) else colors.surface
    val highlight = Color.White.copy(if(look.dark) .09f else .22f)
    val bottom=12.dp
    val h=if(look.labels==2)48.dp else 54.dp
    BoxWithConstraints(modifier.padding(bottom=bottom).widthIn(max=398.dp).fillMaxWidth(.77f)
        .height(h+4.dp).graphicsLayer {
            scaleX=1f-.085f*shrink.value
            scaleY=scaleX
            transformOrigin=TransformOrigin(.5f,1f)
            translationY=5.dp.toPx()*shrink.value
        }.shadow(9.dp,CircleShape).clip(CircleShape)
        .border(1.dp,Color.White.copy(if(look.dark).19f else .68f),CircleShape)) {
        // Replay the page beneath the island. Only this cropped background is blurred.
        if(glass && Build.VERSION.SDK_INT>=31) {
            val radius=with(LocalDensity.current){14.dp.toPx()}
            val frost=remember(radius){frostEffect(radius)}
            Box(Modifier.matchParentSize().graphicsLayer { renderEffect=frost;clip=true }.drawBehind {
                drawRect(paper)
                translate((size.width-sourceSize.width)/2f,size.height+bottom.toPx()-sourceSize.height) {
                    drawLayer(backdrop)
                }
            })
        }
        Box(Modifier.matchParentSize().background(tint.copy(
            alpha=if(!glass) .92f else if(look.dark) .81f else .69f))
            .background(Brush.linearGradient(listOf(highlight,Color.Transparent))))
        val item=(maxWidth-8.dp)/5
        Box(Modifier.padding(horizontal=4.dp).align(Alignment.CenterStart),contentAlignment=Alignment.CenterStart){
            Box(Modifier.width(item).height(h-6.dp).graphicsLayer{
                val pos=travel.value
                translationX=size.width*pos
            }.clip(CircleShape).background(blue))
            Row(verticalAlignment=Alignment.CenterVertically){
                tabs.forEachIndexed { i,name->
                    val active=m.page==i
                    val ink=if(active)colors.onPrimary else muted
                    Column(Modifier.size(item,h).clip(CircleShape).pressFeedback{if(m.page!=i){probe?.markDock();m.navigate(i)}}
                        .semantics{contentDescription=name;selected=active},
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                        if(look.labels==2){
                            Box{
                                Symbol(glyphs[i],muted,19)
                                Box(Modifier.drawWithContent {
                                    val start=(travel.value-i)*item.toPx()+(size.width-item.toPx())/2
                                    if(start<size.width && start+item.toPx()>0f) clipRect(left=start,right=start+item.toPx()){
                                        this@drawWithContent.drawContent()
                                    }
                                }){Symbol(glyphs[i],colors.onPrimary,19)}
                            }
                        }else Symbol(glyphs[i],ink,18)
                        if(look.labels==0||look.labels==1&&active)
                            Text(name,color=ink,fontSize=11.sp,lineHeight=14.sp,maxLines=1)
                    }
                }
            }
        }
    }
}
internal val bottomSpace=PaddingValues(bottom=88.dp)
internal fun bytes(n:Long):String{
    var v=n.toDouble()
    var i=0
    while(v>=1024 && i<4){v/=1024;i++}
    return String.format(Locale.US,if(i==0)"%.0f %s" else "%.2f %s",v,listOf("B","KB","MB","GB","TB")[i])
}
internal fun JSONObject.text(name:String)=if(isNull(name))"" else optString(name)
