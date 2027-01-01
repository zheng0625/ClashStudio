package studio.clash.android

import androidx.compose.runtime.*
import kotlinx.coroutines.*

// Keep headroom below the core's global limit, even when a cancelled call is draining.
internal const val PROBE_CONCURRENCY=8
@OptIn(ExperimentalCoroutinesApi::class)
private val probeDispatcher=Dispatchers.IO.limitedParallelism(PROBE_CONCURRENCY)

// One owner per model. Only its main-thread workers publish results.
internal class NodeProbes(private val scope:CoroutineScope,private val measure:(Workspace,String)->Int) {
    val latencyHistory=mutableStateMapOf<String,List<Int>>()
    val delays=mutableStateMapOf<String,Int>()
    val testing=mutableStateSetOf<String>()
    val testingActive by derivedStateOf { testing.isNotEmpty() }
    var testCount by mutableIntStateOf(0)
        private set
    var sortRevision by mutableIntStateOf(0)
        private set
    private var job:Job?=null

    fun cancel(){
        val old=job
        job=null
        old?.cancel()
        testing.clear()
    }
    fun reset(){
        cancel()
        delays.clear()
        latencyHistory.clear()
        sortRevision++
    }
    fun toggle(ws:Workspace,names:List<String>):Boolean {
        if(job!=null){cancel();return true}
        val pending=names.filter { it in ws.types }.distinct()
        testing.addAll(pending)
        testCount=testing.size
        if(testCount==0)return false
        val queue=pending.iterator()
        val task=scope.launch(start=CoroutineStart.LAZY) {
            try {
                val owner=coroutineContext.job
                coroutineScope {
                    repeat(minOf(PROBE_CONCURRENCY,pending.size)){
                        launch {
                            // Queue access stays on the model dispatcher. Only the blocking call runs on IO.
                            while(isActive && job===owner && queue.hasNext()){
                                val name=queue.next()
                                val ms=withContext(probeDispatcher){
                                    try { measure(ws,name) }
                                    catch(e:CancellationException){throw e}
                                    catch(_:Exception){-1}
                                }
                                if(job!==owner)break
                                delays[name]=ms
                                latencyHistory[name]=(latencyHistory[name].orEmpty()+ms).takeLast(8)
                                testing.remove(name)
                            }
                        }
                    }
                }
            } finally {
                if(job===coroutineContext[Job]){
                    job=null
                    testing.clear()
                    sortRevision++
                }
            }
        }
        job=task
        task.start()
        return true
    }
}
