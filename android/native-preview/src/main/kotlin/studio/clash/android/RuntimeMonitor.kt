package studio.clash.android

import android.os.SystemClock
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal data class Sample(val down:Long=0,val up:Long=0)
internal data class Meter(val running:Boolean=false,val total:Sample=Sample(),val count:Int=0,
                          val elapsed:Long=0,val history:List<Sample> = emptyList())


internal fun Screen.needsConnections() = (depth==0 && (page==0 || page==4)) ||
    (page==4 && title=="连接")


internal class RuntimeMonitor(private val sample:(Boolean)->JSONObject?) {
    private val observer=Mutex()
    var meter by mutableStateOf(Meter())
        private set
    val running by derivedStateOf { meter.running }
    val count by derivedStateOf { meter.count }
    var links by mutableStateOf<List<JSONObject>>(emptyList())
        private set
    private var session=""
    private var started=0L
    private var sampled=0L
    private var generation=0L

    var reapplying by mutableStateOf(false)
        private set
    fun pauseUpdates(value:Boolean){reapplying=value;invalidate()}
    fun invalidate() { generation++ }

    fun accept(data:JSONObject,now:Long,count:Int?) {
        if(!data.optBoolean("running")){
            session=""
            if(running)meter=Meter()
            links=emptyList()
            return
        }
        val same=running && session==data.optString("session")
        if(!same)started=now
        session=data.optString("session")
        val total=Sample(data.optLong("download"),data.optLong("upload"))
        val ms=(now-sampled).coerceAtLeast(1)
        val rate=if(same)Sample((total.down-meter.total.down).coerceAtLeast(0)*1000/ms,
            (total.up-meter.total.up).coerceAtLeast(0)*1000/ms) else Sample()
        sampled=now
        meter=Meter(true,total,count ?: if(same)meter.count else 0,(now-started)/1000,
            (if(same)meter.history+rate else listOf(rate)).takeLast(15))
    }

    // Serialize collectors across Activity recreation. Cancellation releases the lock.
    suspend fun observe(screen:()->Screen,onMode:(String)->Unit,onDisconnect:()->Unit,onError:()->Unit) {
        observer.withLock {
            var reported=false
            while(currentCoroutineContext().isActive) {
                if(reapplying){delay(150);continue}
                val route=screen()
                val token=generation
                try {
                    val reading=withContext(Dispatchers.IO) {
                        val data=sample(route.needsConnections()) ?: return@withContext null
                        val entries=data.optJSONArray("entries")
                        val rows=if(route.title=="连接")entries?.objects().orEmpty() else emptyList()
                        Triple(data,entries?.length(),rows)
                    }
                    if(reading==null || token!=generation){ delay(100); continue }
                    val (data,size,rows)=reading
                    val wasRunning=running
                    accept(data,SystemClock.elapsedRealtime(),size)
                    links=if(running && route==screen())rows else emptyList()
                    if(running)onMode(data.optString("routing_mode","rule"))
                    else if(wasRunning)onDisconnect()
                    reported=false
                } catch(e:CancellationException){throw e}
                catch(_:Exception){
                    if(!reported)onError()
                    reported=true
                }
                delay(1000)
            }
        }
    }
}
