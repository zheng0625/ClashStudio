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
import java.util.Locale
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId

import androidx.compose.ui.input.pointer.pointerInput

@Composable internal fun Dashboard(m:StudioModel,connect:()->Unit,look:Appearance,editLayout:()->Unit){
    val w=m.work
    val profile=w.profile
    val group=w.groups.firstOrNull{it.name==m.groupName}?:w.groups.firstOrNull()
    val active=m.runtime.running
    val visible by remember(m){derivedStateOf { m.page==0 && m.child.isEmpty() }}
    val pending=m.busy=="连接中" || m.runtime.reapplying
    BoxWithConstraints(Modifier.fillMaxSize()){
        val available=constraints.maxHeight
        val compact=maxHeight<675.dp
        val spacing=if(compact)8.dp else 12.dp
        Layout(modifier=Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),content={
        Box {
            val illuminated=active||pending
            val shine=if(visible && illuminated && look.animate) rememberInfiniteTransition(label="流光")
                .animateFloat(0f,1f,infiniteRepeatable(tween(7000,easing=CubicBezierEasing(.42f,0f,.58f,1f)),
                    RepeatMode.Reverse),label="平移") else null
            val base=colors.primaryContainer
            val peak=lerp(base,colors.surface,.38f)
            val end=lerp(base,blue,.23f)
            val rest=lerp(colors.surface,muted,.08f)
            Row(Modifier.fillMaxWidth().graphicsLayer().clip(RoundedCornerShape(24.dp)).drawWithCache {
                val span=size.width*1.6f
                val brush=Brush.linearGradient(0.18f to base,.59f to peak,1f to end,
                    start=Offset.Zero,end=Offset(span,size.height))
                val area=Size(span,size.height)
                onDrawBehind {
                    if(!illuminated) drawRect(rest) else {
                        translate(-size.width*.6f*(shine?.value?:0f),0f) {
                            drawRect(brush,size=area)
                        }
                    }
                }
            }.padding(horizontal=17.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=gap){
                        val dot=if(pending)blue else if(active)green else muted
                        val pulse=if(visible && active && look.animate) rememberInfiniteTransition(label="运行").animateFloat(
                            0f,1f,infiniteRepeatable(tween(2800)),label="呼吸") else null
                        Box(Modifier.size(9.dp).graphicsLayer().drawBehind{
                            val phase=pulse?.value?:0f
                            drawCircle(dot.copy(.17f*(1-phase)),(8+5*phase).dp.toPx())
                        }.background(dot,CircleShape))
                        Title(if(m.runtime.reapplying)"正在应用配置" else if(pending)"连接中" else if(active)"运行中" else "已停止",20)
                    }
                    SessionClock(m.runtime)
                }
                Flower(active,pending){
                    when{
                        active||pending->m.stop()
                        profile==null->m.navigate(2)
                        profile.optString("source_type")=="demo"->m.notifyUser("示例仅用于查看界面，请导入可用订阅")
                        m.busy.isEmpty()->connect()
                    }
                }
            }
        }
        if(look.hidden and 31 == 31) Box { OutlinedButton(editLayout,Modifier.fillMaxWidth()){Text("＋ 添加首页卡片")} }
        look.order.filter { look.hidden and (1 shl it)==0 }.forEach { card -> key(card) {
            when(card) {
            0 -> {
            Panel(click={m.navigate(2)}){
                val quota=profile?.optJSONObject("usage")
                val total=quota?.optLong("total")?:0
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=gap){
                    Symbol("folder")
                    Box(Modifier.weight(1f)){Title(profile?.optString("title")?:"添加第一份订阅")}
                    if(total>0)Hint(bytes(quota!!.optLong("used"))+" / "+bytes(total))
                    Symbol("right",muted)
                }
                if(profile==null)Hint("支持 HTTPS、扫码、YAML 文件或粘贴配置")
                else if(total>0){
                    QuotaBar(quota!!,total)
                    if(!compact)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        Hint("剩余 "+bytes(quota.optLong("remaining")))
                        Expiry(profile)
                    }
                }else Usage(profile)
            }
        }
            1 -> {
            val modes=listOf("rule","global","direct")
            BoxWithConstraints(Modifier.fillMaxWidth().background(colors.primaryContainer,CircleShape).padding(4.dp)){
                val width=maxWidth/3
                val pos by animateDpAsState(width*modes.indexOf(m.mode).coerceAtLeast(0),if(look.animate)spring() else snap(),label="mode")
                Box(Modifier.graphicsLayer{translationX=pos.toPx()}.width(width).height(42.dp).shadow(1.dp,CircleShape).background(colors.surface,CircleShape))
                Row{
                    modes.forEachIndexed { i,value->
                        Row(Modifier.width(width).height(42.dp).clip(CircleShape).pressFeedback{m.changeMode(value)},
                            horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
                            if(look.animate){
                                androidx.compose.animation.AnimatedVisibility(m.mode==value,
                                    enter=fadeIn()+expandHorizontally(),exit=fadeOut()+shrinkHorizontally()){
                                    Symbol("check",size=16)
                                }
                            }else if(m.mode==value)Symbol("check",size=16)
                            Text(listOf("规则","全局","直连")[i],color=if(m.mode==value)blue else muted,fontWeight=FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
            2 -> LiveTraffic(m.runtime,active,compact){m.navigate(4,"连接")}
            3 -> {
            Row(horizontalArrangement=gap,modifier=Modifier.height(IntrinsicSize.Min)){
                Panel(Modifier.weight(1f).fillMaxHeight(),click={m.navigate(1)}){
                    Tile("send","当前代理")
                    Title(if(m.mode=="direct")"直连" else group?.selected?.ifEmpty{"未选择"}?:"未配置")
                    val ms=m.probes.delays[group?.selected]
                    if(m.mode=="direct") Hint("不经过节点") else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                        if(ms!=null && ms>0)Tag("$ms ms",if(ms>100) muted else green)
                        Hint(w.types[group?.selected]?:group?.name?:"选择节点")
                    }
                }
                ExitCard(m,Modifier.weight(1f).fillMaxHeight())
            }
        }
            4 -> {
            Surface(shape=RoundedCornerShape(20.dp),color=colors.surface,shadowElevation=1.dp){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Row(Modifier.weight(.42f).pressFeedback{m.navigate(4,"连接")}.padding(12.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                        Tile("pulse","连接")
                        Title(m.runtime.count.toString(),15)
                        Symbol("right",muted,16)
                    }
                    VerticalDivider(Modifier.height(24.dp))
                    Row(Modifier.weight(.58f).pressFeedback{m.navigate(3)}.padding(10.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                        Tile("route","分流模块")
                        Tag("已开 ${w.modules.count{it.enabled}} 个")
                        Symbol("right",muted,16)
                    }
                }
            }
            }
            }
        }}
        }) { children,c ->
            val space=spacing.roundToPx()
            val reserve=if(look.labels==2)84.dp.roundToPx() else 90.dp.roundToPx()
            val fixed=children.filter{it.layoutId!="chart"}.associateWith{it.measure(c)}
            val chart=chartHeight(available,reserve,space*fixed.size,fixed.values.sumOf{it.height},
                (if(compact)154 else 179).dp.roundToPx(),320.dp.roundToPx())
            val rows=children.map{fixed[it]?:it.measure(c.copy(minHeight=chart,maxHeight=chart))}
            layout(c.maxWidth,rows.sumOf { it.height }+space*(rows.size-1)+reserve){
                var y=0
                rows.forEach { it.placeRelative(0,y);y+=it.height+space }
            }
        }
    }
}

internal data class ExitAddress(val ip:String,val location:String){
    companion object {
        fun from(result:JSONObject):ExitAddress {
            val parts=listOf("country","region","city").map { result.text(it).trim() }
                .filter { it.isNotEmpty() }.distinct()
            return ExitAddress(result.text("ip"),parts.joinToString(" · "))
        }
    }
}

@Composable private fun ExitCard(m:StudioModel,modifier:Modifier) {
    val result=m.exit
    val route=if(m.runtime.running)"当前规则" else "系统网络"
    Panel(modifier,click=if(m.querying)null else m::lookup){
        Tile("globe","出口 IP")
        val text=when {
            m.querying -> "查询中…"
            result==null -> "点击查询"
            result.ip.isBlank() -> "点击重试"
            m.masked -> "••••••"
            else -> result.ip
        }
        Text(text,fontSize=if(text.length>15)13.sp else 16.sp,fontWeight=FontWeight.Bold,lineHeight=18.sp)
        Hint(when {
            m.querying || result==null -> "$route · ipwho.is"
            result.ip.isBlank() -> "查询暂不可用"
            m.masked -> "已隐藏 · $route"
            else -> result.location.ifBlank { route }
        })
    }
}

@Composable internal fun Tile(icon:String,title:String){
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Symbol(icon,size=18);Hint(title)
    }
}
@Composable internal fun Usage(p:JSONObject) {
    val usage=p.optJSONObject("usage")
    val total=usage?.optLong("total")?:0L
    if(total>0){
        val used=usage!!.optLong("used")
        QuotaBar(usage,total)
        Hint("已用 "+bytes(used)+" / "+bytes(total))
    }else Hint(if(p.optString("source_type")=="demo")"示例配置 · 不提供实际代理" else "未提供流量额度")
    Expiry(p)
}

@Composable private fun Speed(icon:String,value:Long,tint:Color,compact:Boolean){
    val rate=bytes(value).split(" ")
    Column(Modifier.padding(horizontal=15.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
            Symbol(icon,tint,17)
            Hint(if(icon=="down")"下载" else "上传")
        }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Title(rate.first(),if(compact)21 else 25)
            Text(rate.last()+"/s",fontSize=11.sp,color=muted)
        }
    }
}

@Composable private fun SessionClock(runtime:RuntimeMonitor) {
    val duration=runtime.meter.elapsed
    Text(String.format(Locale.US,"%02d:%02d:%02d",duration/3600,duration/60%60,duration%60),
        Modifier.padding(start=21.dp),color=muted,fontSize=14.sp,letterSpacing=.6.sp)
}

@Composable private fun LiveTraffic(runtime:RuntimeMonitor,active:Boolean,compact:Boolean,open:()->Unit) {
    TrafficCard(runtime.meter,active,compact,open)
}

@Composable private fun TrafficCard(meter:Meter,active:Boolean,compact:Boolean,open:()->Unit){
    var index by remember(active){mutableIntStateOf(-1)}
    var snapshot by remember(active){mutableStateOf<List<Sample>?>(null)}
    val latest by rememberUpdatedState(meter.history)
    val values=snapshot?:meter.history
    val sample=values.getOrNull(index)?:values.lastOrNull()?:Sample()
    fun inspect(fraction:Float){
        if(!active||latest.isEmpty())return
        val frozen=snapshot?:latest
        snapshot=frozen
        index=(fraction.coerceIn(0f,1f)*frozen.lastIndex+.5f).toInt()
    }
    LaunchedEffect(index){if(index>=0){kotlinx.coroutines.delay(3000);index=-1;snapshot=null}}
    Surface(Modifier.layoutId("chart").fillMaxWidth(),shape=RoundedCornerShape(20.dp),
        border=BorderStroke(.6.dp,colors.outlineVariant),color=colors.surface,shadowElevation=1.dp){
        Column {
            Row(Modifier.fillMaxWidth().padding(top=if(compact)9.dp else 14.dp),verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.weight(1f)){Speed("down",sample.down,blue,compact)}
                VerticalDivider(Modifier.height(40.dp))
                Box(Modifier.weight(1f)){Speed("up",sample.up,green,compact)}
            }
            val primary=blue
            val secondary=green
            val grid=colors.outlineVariant
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()){
                Canvas(Modifier.fillMaxSize().graphicsLayer().pointerInput(active){
                    detectTapGestures{inspect(it.x/size.width)}
                }.pointerInput(active){
                    detectHorizontalDragGestures { change,_ -> change.consume();inspect(change.position.x/size.width) }
                }){
                    for(n in 1..3)drawLine(grid,Offset(0f,size.height*n/3),Offset(size.width,size.height*n/3))
            val peak=(values.maxOfOrNull{maxOf(it.up,it.down)}?:0L).coerceAtLeast(1)
            for(color in listOf(primary,secondary)){
                val path=Path()
                val dx=size.width/(values.size-1).coerceAtLeast(1)
                var last=size.height-2
                if(values.size<2)path.moveTo(0f,last)
                values.forEachIndexed { i,v->
                    val y=size.height-2-(size.height-5)*(if(color==primary)v.down else v.up)/peak
                    if(i==0)path.moveTo(0f,y) else path.cubicTo(dx*(i-.5f),last,dx*(i-.5f),y,dx*i,y)
                    last=y
                }
                if(values.size<2)path.lineTo(size.width,last)
                drawPath(path,color,style=Stroke(1.6.dp.toPx()))
                path.lineTo(size.width,size.height);path.lineTo(0f,size.height);path.close()
                drawPath(path,Brush.verticalGradient(listOf(color.copy(.28f),Color.Transparent)))
            }

                    if(index in values.indices){
                        val x=index*size.width/values.lastIndex.coerceAtLeast(1)
                        drawLine(primary,Offset(x,0f),Offset(x,size.height))
                    }
                }
                if(index>=0)Box(Modifier.align(Alignment.TopCenter)){Tag("约 ${values.lastIndex-index} 秒前")}
            }
            Row(Modifier.fillMaxWidth().background(blue.copy(.04f)).pressFeedback(open)
                .padding(horizontal=13.dp,vertical=if(compact)5.dp else 9.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                Tile("usage","本次流量")
                Box(Modifier.weight(1f)){Title(bytes(meter.total.up+meter.total.down),15)}
                if(!compact)Column{Hint("下载 "+bytes(meter.total.down));Hint("上传 "+bytes(meter.total.up))}
                Symbol("right",muted,16)
            }
        }
    }
}

@Composable internal fun Expiry(profile:JSONObject){
    val time=profile.optJSONObject("usage")?.optLong("expire")?:0L
    if(time !in 1L..253402300799L)return
    val date=java.time.Instant.ofEpochSecond(time).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    val days=date.toEpochDay()-java.time.LocalDate.now().toEpochDay()
    val color=if(days<=7)colors.error else muted
    Row(verticalAlignment=Alignment.CenterVertically){
        Symbol("calendar",color,15)
        Hint(if(days<0)" 已到期" else " ${date.monthValue} 月 ${date.dayOfMonth} 日到期",color)
    }
}

@Composable private fun QuotaBar(usage:JSONObject,total:Long){
    val fraction=(usage.optLong("used").toFloat()/total).coerceIn(0f,1f)
    Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(blue.copy(.12f))){
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(CircleShape)
            .background(if(fraction>=.9f)Color(0xffce7521) else blue))
    }
}

internal fun chartHeight(viewport:Int,dock:Int,gaps:Int,otherCards:Int,minimum:Int,maximum:Int):Int =
    (viewport-dock-gaps-otherCards).coerceIn(minimum,maximum)
