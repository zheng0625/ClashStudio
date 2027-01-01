package studio.clash.android

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.delay
import kotlin.math.round

internal data class Screen(val page:Int=0, val title:String="", val id:String="", val parent:Screen?=null) {
    val depth:Int get()=if(parent==null) 0 else 1+parent.depth
    fun back()=parent?:Screen()
}


internal fun pageOffset(route:Screen, focused:Screen):Float = when {
    route.depth < focused.depth -> -.25f
    route.depth > focused.depth -> 1f
    else -> route.page.compareTo(focused.page).toFloat()
}


internal data class PagePair(val from:Screen,val to:Screen) {
    val pages get()=if(from==to)listOf(to) else listOf(from,to)
    fun retarget(next:Screen,progress:Float):Pair<PagePair,Float> = when {
        next==to -> this to progress
        next==from -> PagePair(to,from) to (1f-progress)
        else -> {
            val anchor=if(progress<.5f)from else to
            val other=if(progress<.5f)to else from
            // Keep the dominant layer in place when replacing the page on the same side.
            val fraction=if(anchor.depth==0 && other.depth==0 && next.depth==0 &&
                pageOffset(anchor,other)==pageOffset(anchor,next)) minOf(progress,1f-progress) else 0f
            PagePair(anchor,next) to fraction
        }
    }
    val duration get()=when {
        from==to -> 0
        from.depth==0 && to.depth==0 -> 360
        to.depth>from.depth -> 300
        else -> 235
    }
}

private class Slide(val pair:PagePair,start:Float) {
    val progress=Animatable(start)
}

// Only Dock roots are retained. Detail pages are disposed after their transition.
internal fun cachedRoutes(roots:List<Screen>,pair:PagePair)=(roots+pair.pages).distinct()

@Composable internal fun StudioNavigation(target:Screen,animate:Boolean,ready:Boolean,content:@Composable (Screen)->Unit) {
    val saved=rememberSaveableStateHolder()
    var slide by remember { mutableStateOf(Slide(PagePair(target,target),1f)) }
    val roots=remember { mutableStateListOf<Screen>() }
    val focus=LocalFocusManager.current
    val context=androidx.compose.ui.platform.LocalContext.current.applicationContext
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var foreground by remember{mutableStateOf(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))}
    DisposableEffect(context,lifecycle){
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_START)foreground=true
            if(event==androidx.lifecycle.Lifecycle.Event.ON_STOP)foreground=false
        }
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer)}
    }
    LaunchedEffect(target,ready,foreground) {
        if(!foreground){roots.clear();return@LaunchedEffect}
        if(target.depth!=0)return@LaunchedEffect
        if(target !in roots)roots.add(target)
        if(!ready)return@LaunchedEffect
        // Cancel the remaining warmup as soon as navigation changes.
        delay(950)
        for(index in 1..4){
            val page=Screen(index)
            if(page !in roots){
                roots.add(page)
                delay(300)
            }
        }
    }
    LaunchedEffect(target,animate) {
        if(target!=slide.pair.to)focus.clearFocus()

        val (pair,start)=slide.pair.retarget(target,slide.progress.value)
        if(animate && pair.duration>0 && start<1f){
            val next=Slide(pair,start)
            slide=next
            next.progress.animateTo(1f,tween((pair.duration*(1f-start)).toInt(),easing=SlideCurve))
        }
        slide=Slide(PagePair(target,target),1f)
    }
    val active=slide
    val pair=active.pair
    val latest by rememberUpdatedState(target)
    val routes=cachedRoutes(roots,pair)
    Layout(modifier=Modifier.fillMaxSize(),content={
        for(route in routes)key(route){
            val id="${route.page}:${route.title}:${route.id}"
            DisposableEffect(id) {
                onDispose {
                    // Preserve root scroll positions and active ancestors, release popped details.
                    if(route.depth>0 && generateSequence(latest){it.parent}.none{it==route}) saved.removeState(id)
                }
            }
            saved.SaveableStateProvider(id){
                Box(Modifier.fillMaxSize()){content(route)}
            }
        }
    }) { children,constraints ->
        val pages=children.map { it.measure(constraints) }
        layout(constraints.maxWidth,constraints.maxHeight) {
            // Non-placed roots have no hit targets and submit no draw commands.
            for(route in pair.pages){
                val page=pages[routes.indexOf(route)]
                page.placeWithLayer(0,0,zIndex=route.depth.toFloat()) {
                    val p=active.progress.value
                    val x=if(route==pair.to)pageOffset(route,pair.from)*(1f-p)
                        else pageOffset(route,pair.to)*p
                    translationX=round(size.width*x)
                }
            }
        }
    }
}
