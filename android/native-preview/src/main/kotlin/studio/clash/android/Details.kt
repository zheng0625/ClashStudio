package studio.clash.android

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

@Composable internal fun SummaryCard(icon:String,label:String,title:String,caption:String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(Brush.linearGradient(listOf(colors.primaryContainer,lerp(colors.surface,blue,.07f))))
        .padding(18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=gap) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.size(7.dp).background(blue,CircleShape))
                Hint("  $label",blue)
            }
            Title(title,22)
            if(caption.isNotBlank()) Hint(caption)
        }
        Symbol(icon,blue.copy(.72f),44)
    }
}

@Composable internal fun Segments(names:List<String>,onSelect:(Int)->Unit={},content:@Composable (Int)->Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val duration=if(LocalMotionEnabled.current)215 else 0
    Column(verticalArrangement=gap){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            names.forEachIndexed { i,name ->
                val active=page==i
                val fill by animateColorAsState(if(active)blue else lerp(colors.surface,blue,.08f),tween(duration))
                Box(Modifier.weight(1f).clip(CircleShape).background(fill).pressFeedback{page=i;onSelect(i)}
                    .semantics{selected=active}.heightIn(min=43.dp).padding(horizontal=3.dp),contentAlignment=Alignment.Center){
                    Text(name,fontSize=13.sp,color=if(active)colors.onPrimary else muted)
                }
            }
        }
        AnimatedContent(page,Modifier.fillMaxWidth(),transitionSpec={
            val sign=if(targetState>initialState)1 else -1
            (fadeIn(tween(duration))+slideInHorizontally(tween(duration, easing=SlideCurve)){sign*it/6})
                .togetherWith(fadeOut(tween(duration/2))+slideOutHorizontally(tween(duration)){-sign*it/6})
                .using(SizeTransform{_,_->tween(duration,easing=SlideCurve)})
        },label="详情分段"){ index -> Column(verticalArrangement=gap){content(index)} }
    }
}

@Composable internal fun NodePage(m:StudioModel,name:String){
    val w=m.work
    val group=w.groups.firstOrNull{it.name==m.groupName}?:w.groups.firstOrNull()
    if(group==null || name !in group.members){Hint("该节点已不在当前策略组中");return}
    val selected=name==group.selected
    val type=w.types[name]?:if(name in listOf("DIRECT","REJECT"))"内置出口" else "策略组"
    val times=m.probes.latencyHistory[name].orEmpty()
    val good=times.filter{it>0}
    val elapsed=times.lastOrNull()?.let{if(it>0)"$it ms" else "超时"}?:"未测速"
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=32.dp),verticalArrangement=gap){
        SummaryCard("send",if(selected)"已选节点" else "策略组成员",name,
            if(name in w.types)"$type · $elapsed" else type)
        Segments(listOf("节点信息","策略组")){ index ->
            Panel {
                if(index==0){
                    if(name in w.types){
                        Title("最近测速 · ${times.size} / 8",16)
                        if(good.isEmpty()) Hint("点击测速后显示本次使用期间的延迟记录。")
                        else {
                            val ink=blue
                            val grid=colors.outlineVariant
                            val error=colors.error
                            Canvas(Modifier.fillMaxWidth().height(86.dp).padding(6.dp)){
                                for(j in 0..3)drawLine(grid,Offset(0f,size.height*j/3),Offset(size.width,size.height*j/3))
                                var last:Offset?=null
                                val low=good.min()-4f
                                val high=good.max()+4f
                                times.forEachIndexed { i,v ->
                                    val x=if(times.size==1)center.x else size.width*i/(times.size-1)
                                    val p=Offset(x,if(v<=0)size.height else size.height*(high-v)/(high-low))
                                    if(v>0)last?.let{drawLine(ink,it,p,2.dp.toPx())}
                                    drawCircle(if(v>0)ink else error,3.dp.toPx(),p)
                                    last=if(v>0)p else null
                                }
                            }
                            Hint("最低 ${good.min()} ms · 均值 ${good.average().toInt()} ms · 最高 ${good.max()} ms")
                        }
                        Line("pulse","延迟",elapsed){
                            TextButton({m.test(listOf(name))},enabled=m.probes.testing.isEmpty()){
                                Text(if(name in m.probes.testing)"测速中…" else "测速")
                            }
                        }
                    }
                    Line("globe","服务器",type)
                    Line("star","收藏节点"){Switch(name in m.favorites,{m.favorite(name)})}
                }else{
                    Line("route",group.name,group.selected.ifEmpty{"未选择"})
                    Line("folder","订阅来源",w.profile?.text("title").orEmpty())
                }
            }
        }
        if(!group.manual)Hint("由策略组自动选择出口")
        else if(selected)Hint("已在「${group.name}」中使用此节点。")
        else Button({m.select(group,name)},Modifier.fillMaxWidth(),enabled=m.busy.isEmpty()){Text("使用此节点")}
    }
}
