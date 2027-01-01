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
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import kotlin.math.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState

internal val LocalMotionEnabled = staticCompositionLocalOf { true }

internal fun Modifier.pressFeedback(click:()->Unit):Modifier = composed {
    val interaction=remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val motion=LocalMotionEnabled.current
    val scale=animateFloatAsState(if(pressed && motion) .966f else 1f,
        if(!motion) snap() else if(pressed) tween(85) else spring(.58f,480f),label="按压")
    graphicsLayer { scaleX=scale.value;scaleY=scale.value }
        .clickable(interactionSource=interaction,indication=LocalIndication.current,onClick=click)
}

private val paths = mapOf(
    "home" to "M3 10.5Q3 9.5 4 8.7L10.7 3.4Q12 2.4 13.3 3.4L20 8.7Q21 9.5 21 10.5V19Q21 21 19 21H15V15Q15 14 14 14H10Q9 14 9 15V21H5Q3 21 3 19Z",
    "globe" to "M21.5 12a9.5 9.5 0 1 1-19 0 9.5 9.5 0 1 1 19 0M2.5 12h19M12 2.5C6.5 7 6.5 17 12 21.5 17.5 17 17.5 7 12 2.5",
    "folder" to "M2.5 7A2.5 2.5 0 0 1 5 4.5H9L12 7H19A2.5 2.5 0 0 1 21.5 9.5V17A2.5 2.5 0 0 1 19 19.5H5A2.5 2.5 0 0 1 2.5 17Z",
    "pulse" to "M2 12h5l3-9 4 18 3-9h5",
    "gear" to "M9.4 3.8 10 2.5h4l.6 1.3q.5 1.5 2.3 1.4l1.7-.2 2.2 3.6-1 1.3q-1.2 2.1 0 4.2l1 1.3-2.2 3.6-1.7-.2q-1.8-.1-2.3 1.4l-.6 1.3h-4l-.6-1.3q-.5-1.5-2.3-1.4l-1.7.2-2.2-3.6 1-1.3q1.2-2.1 0-4.2l-1-1.3L5.4 5l1.7.2q1.8.1 2.3-1.4ZM15.5 12a3.5 3.5 0 1 1-7 0 3.5 3.5 0 1 1 7 0",
    "history" to "M3 5v5h5M3 10a9 9 0 1 1 1 7M12 7v5l3 2",
    "power" to "M12 2.5v9M6.2 5.7a8.7 8.7 0 1 0 11.6 0",
    "shield" to "M12 2 3 6v5q0 7 9 11 9-4 9-11V6Z M8 12l3 3 5-6",
    "down" to "M12 4v16m-6.5-6.5L12 20l6.5-6.5",
    "right" to "M9 6l6 6-6 6",
    "check" to "M4 12l5 5L20 6",
    "send" to "M2 10 22 2l-7 20-5-8-8-4Zm8 4L22 2",
    "close" to "M6 6l12 12M6 18 18 6",
    "moon" to "M21 14A10 10 0 0 1 10 3a9 9 0 1 0 11 11Z",
    "route" to "M5 21V9Q5 5 9 5H20M16 1.8 20 5 16 8.5M5 11Q5 16 10 16H20M16 12.5 20 16 16 19.5",
    "edit" to "M3 7h5m4 0h9M3 17h10m4 0h4M12 7a2 2 0 1 1-4 0 2 2 0 1 1 4 0M17 17a2 2 0 1 1-4 0 2 2 0 1 1 4 0",
    "chip" to "M5 5h14v14H5ZM9 9h6v6H9ZM9 2v3m6-3v3M9 19v3m6-3v3M2 9h3m-3 6h3m14-6h3m-3 6h3",
    "refresh" to "M20 5v6h-6M4 19v-6h6M20 11a8 8 0 0 0-14-4M4 13a8 8 0 0 0 14 4",
    "calendar" to "M6 5h12q3 0 3 3v10q0 3-3 3H6q-3 0-3-3V8q0-3 3-3ZM8 3v4m8-4v4M3 10h18M8 15h2",
    "plus" to "M12 5v14M5 12h14",
    "link" to "M10 14a5 5 0 0 0 7 0l3-3a5 5 0 0 0-7-7l-2 2m3 4a5 5 0 0 0-7 0l-3 3a5 5 0 0 0 7 7l2-2",
    "paint" to "M12 2a10 10 0 1 0 0 20q3 0 2-3t3-4q5 0 5-4a10 10 0 0 0-10-9ZM7 11v.7M11 7v.7M16 9v.7",
    "qr" to "M3 3h7v7H3ZM14 3h7v7h-7ZM3 14h7v7H3ZM14 14h3v3h4v4M14 20h2M21 14v1",
    "dock" to "M8 2.5h8q3 0 3 3v13q0 3-3 3H8q-3 0-3-3v-13q0-3 3-3ZM9 17.5h6",
    "info" to "M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M12 11v6M12 7v.4",
    "clock" to "M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M12 6v6l4 2",
    "star" to "M12 2l3 6.5 7 1-5 5 1.2 7L12 18l-6.2 3.5 1.2-7-5-5 7-1Z",
    "find" to "M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0Zm-2 5 6 6",
    "bolt" to "M14 2 4 14h7l-1 8 10-12h-7Z",
    "code" to "M8 6l-6 6 6 6M16 6l6 6-6 6M14 3l-4 18",
    "video" to "M6 4h12q3 0 3 3v10q0 3-3 3H6q-3 0-3-3V7q0-3 3-3ZM10 9l5 3-5 3Z",
    "sun" to "M17 12a5 5 0 1 1-10 0 5 5 0 1 1 10 0M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1 1m12 12 1 1M5 19l1-1M18 6l1-1",
    "back" to "M20 12H4m7-7-7 7 7 7",
    "up" to "M12 20V4M5.5 10.5 12 4l6.5 6.5",
    "sort" to "M7 20V4M3 8l4-4 4 4m6-4v16m-4-4 4 4 4-4",
    "usage" to "M3 12a9 9 0 0 0 18 0h-9V3a9 9 0 0 0-9 9ZM15 2.5V9h6.5A8 8 0 0 0 15 2.5Z",
    "trash" to "M3 6h18M9 6V3h6v3M5 6l1 13q0 2 2 2h8q2 0 2-2l1-13M10 10v7m4-7v7",
    "pencil" to "M4 16 16 4q1.5-1.5 3 0l1 1q1.5 1.5 0 3L8 20l-5 1ZM14 6l4 4",
    "server" to "M5 3h14q2 0 2 2v3q0 2-2 2H5q-2 0-2-2V5q0-2 2-2ZM5 14h14q2 0 2 2v3q0 2-2 2H5q-2 0-2-2v-3q0-2 2-2ZM7 6.5h.5M7 17.5h.5"
)

internal val brandColors=listOf(0xFF3156E9,0xFF007F72,0xFF7650CF,0xFFBA3B70,0xFFB95618).map{ Color(it) }
internal val colors @Composable get()=MaterialTheme.colorScheme
internal val blue @Composable get()=colors.primary
internal val muted @Composable get()=colors.onSurfaceVariant
internal val green @Composable get()=if(colors.surface.luminance()<.5f) Color(0xff76e1bc) else Color(0xff08765d)
internal val gap=Arrangement.spacedBy(12.dp)

// Paths are read-only after parsing and reused across lazy items and tab changes.
private val iconCache=mutableMapOf<String,Path>()
@Composable internal fun Symbol(name:String,tint:Color=blue,size:Int=20) {
    val path=remember(name){paths[name]?.let{iconCache.getOrPut(name){PathParser().parsePathString(it).toPath()}}}
    Canvas(Modifier.size(size.dp)){
        scale(this.size.width/24f,pivot=Offset.Zero){
            if(path==null) for(y in listOf(5f,12f,19f))drawCircle(tint,1.8f,Offset(12f,y))
            else drawPath(path,tint,style=Stroke(1.9f,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}
@Composable internal fun Tool(name:String,label:String,click:()->Unit) {
    IconButton(onClick=click,modifier=Modifier.semantics{contentDescription=label}){Symbol(name,colors.onSurface,22)}
}
@Composable internal fun Title(value:String,size:Int=17) {
    Text(value,fontSize=size.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
}
@Composable internal fun Hint(value:String,color:Color=muted) {
    Text(value,fontSize=13.sp,color=color,lineHeight=18.sp)
}
@Composable internal fun Tag(text:String,tint:Color=blue) {
    Box(Modifier.clip(CircleShape).background(tint.copy(alpha=.12f)).padding(horizontal=9.dp,vertical=4.dp)){
        Text(text,fontSize=12.sp,fontWeight=FontWeight.SemiBold,color=tint)
    }
}
@Composable internal fun Panel(modifier:Modifier=Modifier,selected:Boolean=false,click:(()->Unit)?=null,
                               content:@Composable ColumnScope.()->Unit){
    val shape=RoundedCornerShape(20.dp)
    val fill by animateColorAsState(if(selected)colors.primaryContainer else colors.surface,
        if(LocalMotionEnabled.current)tween(210) else snap(),label="卡片选中")
    Surface(modifier.fillMaxWidth().then(if(click!=null) Modifier.clip(shape).pressFeedback(click) else Modifier),
        shape=shape,color=fill,shadowElevation=if(selected)0.dp else 1.dp,
        border=BorderStroke(if(selected)1.5.dp else .6.dp,if(selected)blue else colors.outlineVariant)){
        Column(Modifier.padding(horizontal=15.dp,vertical=13.dp),verticalArrangement=Arrangement.spacedBy(6.dp),content=content)
    }
}
@Composable internal fun Line(icon:String,title:String,caption:String="",click:(()->Unit)?=null,
                              tail:@Composable ()->Unit={ if(click!=null)Symbol("right",muted,17) }){
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).then(if(click!=null)Modifier.pressFeedback(click) else Modifier),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=gap){
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(colors.primaryContainer),contentAlignment=Alignment.Center){Symbol(icon)}
        Column(Modifier.weight(1f)){Title(title,15);if(caption.isNotBlank())Hint(caption)}
        tail()
    }
}
@Composable internal fun Options(list:List<String>,current:String,onSelect:(String)->Unit){
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){
        list.forEach{value->FilterChip(value==current,{onSelect(value)},{Text(value)},shape=CircleShape)}
    }
}

@Composable internal fun Sheet(title:String,close:()->Unit,content:@Composable ColumnScope.()->Unit){
    val motion=LocalMotionEnabled.current
    val appear=remember{Animatable(if(motion)0f else 1f)}
    LaunchedEffect(Unit){appear.animateTo(1f,spring(.78f,440f))}
    androidx.compose.ui.window.Dialog(onDismissRequest=close,properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
        Box(Modifier.fillMaxSize().imePadding().clickable(interactionSource=null,indication=null,onClick=close).padding(14.dp),
            contentAlignment=Alignment.BottomCenter){
            Surface(Modifier.widthIn(max=520.dp).fillMaxWidth().graphicsLayer{
                alpha=appear.value.coerceIn(0f,1f)
                translationY=48.dp.toPx()*(1-appear.value)
            }.clickable(interactionSource=null,indication=null){},
                shape=RoundedCornerShape(26.dp),color=colors.surface){
                Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=gap){
                    Box(Modifier.align(Alignment.CenterHorizontally).size(34.dp,4.dp).background(muted.copy(.28f),CircleShape))
                    Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.weight(1f)){Title(title,20)};Tool("close","关闭",close)}
                    content()
                }
            }
        }
    }
}

@Composable internal fun Flower(connected:Boolean,pending:Boolean,click:()->Unit){
    val motion=LocalMotionEnabled.current
    val bg by animateColorAsState(if(connected)blue else muted,if(motion)tween(230) else snap(),label="电源")
    val pop=remember{Animatable(1f)}
    LaunchedEffect(connected,pending,motion){
        if(motion) {
            pop.snapTo(.83f)
            pop.animateTo(1f,keyframes{durationMillis=350;1.16f at 185})
        } else pop.snapTo(1f)
    }
    val ink=colors.onPrimary
    Box(Modifier.size(58.dp).graphicsLayer{scaleX=pop.value;scaleY=pop.value}.clip(CircleShape).pressFeedback(click)
        .semantics{contentDescription=if(pending)"取消连接" else if(connected)"断开 VPN" else "连接 VPN"},contentAlignment=Alignment.Center){
        if(pending)CircularProgressIndicator(Modifier.size(38.dp))
        else{
            Canvas(Modifier.fillMaxSize()){
                val shape=Path()
                for(i in 0..180){
                    val a=i*PI/90
                    val r=center.x*(.935+.065*cos(10*a))
                    val x=center.x+(r*cos(a)).toFloat()
                    val y=center.y+(r*sin(a)).toFloat()
                    if(i==0)shape.moveTo(x,y) else shape.lineTo(x,y)
                }
                shape.close();drawPath(shape,bg)
            }
            Symbol("power",ink,28)
        }
    }
}
