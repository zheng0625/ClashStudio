package studio.clash.android

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import java.util.Locale

internal data class SegmentStats(val frames:Int,val p95:Long,val over120:Int)
internal class ActionWindows {
    private val starts=LongArray(4096)
    private val kinds=IntArray(starts.size)
    private var count=0
    fun mark(time:Long, dock:Boolean) = record(time,if(dock)1 else 2)
    fun scrolling(time:Long, active:Boolean) {
        if(active)record(time,3)
        else if(count>0 && kinds[count-1]==3)record(time,2)
    }
    private fun record(time:Long,kind:Int) {
        if(count==starts.size)return
        starts[count]=time
        kinds[count++]=kind
    }
    // Called on the worker only after the main thread seals this recording.
    fun at(time:Long):Int {
        val i=starts.binarySearch(time,0,count).let { if(it<0) -it-2 else it }
        if(i<0)return 0
        if(kinds[i]==3)return 2
        val span=if(kinds[i]==1)360_000_000L else 50_000_000L
        return if(time-starts[i]<span)kinds[i] else 0
    }
}

internal data class FrameReport(
    val frames: Int, val p95: Long, val over120: Int,
    val deadlines: Int, val missed: Int, val droppedReports: Int,
    val gpuP95: Long, val layoutP95: Long, val drawP95: Long, val syncP95: Long, val displayHz: Float, val blur: Boolean,
    val dock:SegmentStats, val scroll:SegmentStats,
    val p50:Long,val p90:Long,val p99:Long,val delayP95:Long,val animationP95:Long,val swapP95:Long
)

internal class FrameSamples {
    // One writer on the metrics thread. Sort only after unregistering.
    private val durations = LongArray(4096)
    private val vsync = LongArray(durations.size)
    private val gpu = LongArray(4096)
    private val layout = LongArray(durations.size)
    private val draw = LongArray(durations.size)
    private val sync = LongArray(durations.size)
    private val delays=LongArray(durations.size)
    private val animations=LongArray(durations.size)
    private val swaps=LongArray(durations.size)
    private var delayCount=0
    private var animationCount=0
    private var swapCount=0
    private var layoutCount = 0
    private var drawCount = 0
    private var syncCount = 0
    private var count = 0
    private var gpuCount = 0
    private var over120 = 0
    private var deadlines = 0
    private var missed = 0
    private var dropped = 0

    fun add(ns:Long, deadline:Long, gpuNs:Long, lost:Int,
            layoutNs:Long=-1, drawNs:Long=-1, syncNs:Long=-1, timestamp:Long=0,
            delayNs:Long=-1,animationNs:Long=-1,swapNs:Long=-1) {
        dropped += lost
        if (ns <= 0 || count >= durations.size) return
        vsync[count]=timestamp
        durations[count++] = ns
        if (ns > 1_000_000_000L / 120) over120++
        if (deadline > 0) {
            deadlines++
            if (ns >= deadline) missed++
        }
        if(delayNs>=0)delays[delayCount++]=delayNs
        if(animationNs>=0)animations[animationCount++]=animationNs
        if(swapNs>=0)swaps[swapCount++]=swapNs
        if (layoutNs >= 0) layout[layoutCount++] = layoutNs
        if (drawNs >= 0) draw[drawCount++] = drawNs
        if (syncNs >= 0) sync[syncCount++] = syncNs
        if (gpuNs >= 0) gpu[gpuCount++] = gpuNs
    }

    fun report(hz:Float, blur:Boolean, windows:ActionWindows=ActionWindows()): FrameReport {
        fun percentile(values:LongArray,n:Int):Long {
            if(n==0) return -1
            return values.copyOf(n).apply { sort() }[(n*95-1)/100]
        }
        fun segment(kind:Int):SegmentStats {
            val values=LongArray(count)
            var n=0
            var over=0
            for(i in 0 until count) if(windows.at(vsync[i])==kind) {
                values[n++]=durations[i]
                if(durations[i]>1_000_000_000L/120)over++
            }
            return SegmentStats(n,percentile(values,n),over)
        }
        val sorted=durations.copyOf(count).apply { sort() }
        fun rank(p:Int)=if(count==0)-1L else sorted[(count*p-1)/100]
        return FrameReport(count,rank(95),over120,deadlines,missed,dropped,
            percentile(gpu,gpuCount),percentile(layout,layoutCount),percentile(draw,drawCount),
            percentile(sync,syncCount),hz,blur,segment(1),segment(2),
            rank(50),rank(90),rank(99),percentile(delays,delayCount),
            percentile(animations,animationCount),percentile(swaps,swapCount))
    }
}

internal class FrameProbe(private val window:Window) {
    private val main = Handler(Looper.getMainLooper())
    private var actions:ActionWindows?=null
    fun markDock(){actions?.mark(System.nanoTime(),true)}
    fun gridScrolling(active:Boolean){actions?.scrolling(System.nanoTime(),active)}
    private var finish: Runnable? = null
    var running by mutableStateOf(false)
        private set
    var result by mutableStateOf<FrameReport?>(null)
        private set
    var failed by mutableStateOf(false)
        private set

    fun start(blur:Boolean) {
        if(running) return
        val samples=FrameSamples()
        val hz=window.decorView.display?.refreshRate ?: 0f
        val thread=HandlerThread("PreviewFrameMetrics").apply{start()}
        val worker=Handler(thread.looper)
        val listener=Window.OnFrameMetricsAvailableListener { _, frame, lost ->
            if(frame.getMetric(FrameMetrics.FIRST_DRAW_FRAME)==0L) {
                samples.add(frame.getMetric(FrameMetrics.TOTAL_DURATION),
                    if(Build.VERSION.SDK_INT>=31)frame.getMetric(FrameMetrics.DEADLINE) else -1L,
                    if(Build.VERSION.SDK_INT>=31)frame.getMetric(FrameMetrics.GPU_DURATION) else -1L,lost,
                    frame.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION),
                    frame.getMetric(FrameMetrics.DRAW_DURATION),
                    frame.getMetric(FrameMetrics.SYNC_DURATION),frame.getMetric(FrameMetrics.VSYNC_TIMESTAMP),
                    frame.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION),
                    frame.getMetric(FrameMetrics.ANIMATION_DURATION),
                    frame.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION))
            }
        }
        failed=false
        try {
            window.addOnFrameMetricsAvailableListener(listener,worker)
        } catch (_:RuntimeException) {
            thread.quitSafely()
            failed=true
            return
        }
        result=null
        val windows=ActionWindows()
        actions=windows
        running=true
        finish=Runnable {
            actions=null
            finish=null
            window.removeOnFrameMetricsAvailableListener(listener)
            worker.post {
                val report=samples.report(hz,blur,windows)
                main.post { result=report;running=false }
                thread.quitSafely()
            }
        }.also { main.postDelayed(it,15_000L) }
    }

    fun stop(){
        finish?.let { main.removeCallbacks(it); it.run() }
    }
}

@Composable internal fun FramePanel(probe:FrameProbe,look:Appearance,peak:Float) {
    val report=probe.result
    fun ms(time:Long)=String.format(Locale.US,"%.2f ms",time/1_000_000.0)
    fun rate(n:Int,total:Int)=String.format(Locale.US,"%.1f%%",n*100.0/total)
    Panel {
        Title("帧耗时检测")
        Hint("开始后返回首页，连续切换 Dock 并滚动节点列表。15 秒后回到此页查看结果。")
        if(peak>0 && look.highRefresh)Hint("窗口请求 ${Math.round(peak)} Hz")
        if(probe.failed)Hint("此窗口无法开启帧采样",colors.error)
        if(probe.running) {
            Hint("正在采样 · 切到后台将提前结束",blue)
            OutlinedButton({probe.stop()}){Text("结束采样")}
        } else {
            Button({probe.start(look.liveBlur)},Modifier.fillMaxWidth()){Text("开始 15 秒采样")}
        }
        if(report!=null) {
            HorizontalDivider()
            Hint("开始时系统报告 ${Math.round(report.displayHz)} Hz · "+if(report.blur)"实时模糊" else "轻量背景")
            if(report.frames>0) {
                Title("P95 帧耗时  "+ms(report.p95))
                Hint("P50 ${ms(report.p50)} · P90 ${ms(report.p90)} · P99 ${ms(report.p99)}")
                Hint("共 ${report.frames} 帧，超过 120 Hz 单帧预算（8.33 ms）的占比 "+rate(report.over120,report.frames))
                listOf("Dock 切页" to report.dock, "节点滚动" to report.scroll).forEach { (label,stats) ->
                    if(stats.frames>0) Hint("$label · ${stats.frames} 帧 · P95 ${ms(stats.p95)} · 超预算 ${rate(stats.over120,stats.frames)}")
                    else Hint("$label · 未采到对应操作")
                }
                Hint("按操作时间估算，统计切页后 360 ms、节点拖动与惯性滚动期间及结束后 50 ms。重叠帧归最近操作。")
                if(report.deadlines>0) Hint("未在系统时限内完成 "+rate(report.missed,report.deadlines))
                if(report.delayP95>=0) Hint("帧开始延迟 P95  "+ms(report.delayP95))
                if(report.animationP95>=0) Hint("动画回调 P95  "+ms(report.animationP95))
                if(report.swapP95>=0) Hint("缓冲区交换 P95  "+ms(report.swapP95))
                if(report.layoutP95>=0) Hint("测量与布局 P95  "+ms(report.layoutP95))
                if(report.drawP95>=0) Hint("绘制指令 P95  "+ms(report.drawP95))
                if(report.syncP95>=0) Hint("渲染同步 P95  "+ms(report.syncP95))
                if(report.gpuP95>=0) Hint("GPU P95  "+ms(report.gpuP95))
            } else Hint("未收到有效帧，请重试。")
            if(report.droppedReports>0)Hint("系统未交付 ${report.droppedReports} 条采样记录。")
        }
        Hint("各阶段 P95 可能来自不同帧，不能相加。仅统计本次主窗口渲染帧，结果保留在内存中。P95 表示约 95% 的采样帧在该时间内完成，不能直接换算为屏幕 FPS。")
    }
}
