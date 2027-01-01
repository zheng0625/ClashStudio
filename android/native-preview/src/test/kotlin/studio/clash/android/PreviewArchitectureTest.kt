package studio.clash.android

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class PreviewArchitectureTest {
    @Test fun retainedTabsExcludePoppedDetailsAndDuplicateRoots() {
        val roots=(0..4).map { Screen(it) }
        val child=Screen(4,"帧耗时检测",parent=roots.last())
        assertEquals(roots,cachedRoutes(roots,PagePair(roots[1],roots[3])))
        assertEquals(roots+child,cachedRoutes(roots,PagePair(child,roots[4])))
        assertEquals(roots,cachedRoutes(roots,PagePair(roots[4],roots[4])))
    }

    @Test fun repeatedTapsKeepOnlyTheDominantPageAndTarget() {
        val pair=PagePair(Screen(0),Screen(1))
        assertEquals(listOf(Screen(0),Screen(3)),pair.retarget(Screen(3),.25f).first.pages)
        assertEquals(.25f,pair.retarget(Screen(3),.25f).second,0f)
        assertEquals(listOf(Screen(1),Screen(3)),pair.retarget(Screen(3),.75f).first.pages)
        val (reverse,p)=pair.retarget(Screen(0),.75f)
        assertEquals(PagePair(Screen(1),Screen(0)),reverse)
        assertEquals(.25f,p,0f)
        assertEquals(1,PagePair(Screen(),Screen()).pages.size)
    }

    @Test fun stopCancelsOnceAndWaitsForCleanup() = runBlocking {
        val gate=OperationGate(this)
        val events=mutableListOf<String>()
        val entered=CompletableDeferred<Unit>()
        assertTrue(gate.submit("start"){
            entered.complete(Unit)
            try { awaitCancellation() }
            finally { withContext(NonCancellable){yield();events.add("cleanup")} }
        })
        entered.await()
        assertFalse(gate.submit("second"){fail()})
        assertTrue(gate.submit("stop",true){events.add("stop")})
        assertFalse(gate.submit("stop",true){fail()})
        assertFalse(gate.submit("start"){fail()})
        withTimeout(3000){while(gate.stopping)yield()}
        assertEquals(listOf("cleanup","stop"),events)
        assertEquals("",gate.label)
    }

    @Test fun eightProbesRefillWithoutWaitingForTheSlowest() = runBlocking {
        val firstEight=CompletableDeferred<Unit>()
        val releaseOne=CountDownLatch(1)
        val releaseRest=CountDownLatch(1)
        val ninth=CompletableDeferred<Unit>()
        val started=java.util.concurrent.atomic.AtomicInteger()
        val calls=java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val names=(1..20).map{it.toString()}
        val ws=Workspace(types=names.associateWith{"socks5"})
        val probes=NodeProbes(this){_,name->
            check(calls.add(name))
            when(started.incrementAndGet()){
                8->firstEight.complete(Unit)
                9->ninth.complete(Unit)
            }
            if(name=="1")releaseOne.await(10,TimeUnit.SECONDS)
            else releaseRest.await(10,TimeUnit.SECONDS)
            if(name=="10")error("timeout")
            name.toInt()
        }
        try {
            assertTrue(probes.toggle(ws,names+listOf("1","unknown")))
            withTimeout(5000){firstEight.await()}
            assertEquals(8,started.get())
            assertEquals(20,probes.testCount)
            releaseOne.countDown()
            withTimeout(5000){ninth.await()}
            assertEquals(9,started.get())
            assertEquals(1,probes.delays["1"])
            assertEquals(19,probes.testing.size)
        } finally { releaseOne.countDown();releaseRest.countDown() }
        coroutineContext.job.children.toList().joinAll()
        assertEquals(20,started.get())
        assertEquals(20,probes.delays.size)
        assertEquals(-1,probes.delays["10"])
        assertFalse(probes.testingActive)
    }

    @Test fun staleProbeCannotReplaceNewSubscriptionLatency() = runBlocking {
        val entered=CompletableDeferred<Unit>()
        val release=CountDownLatch(1)
        val probes=NodeProbes(this){ws,_->
            if(ws.id=="old"){
                entered.complete(Unit)
                release.await(5,TimeUnit.SECONDS)
                900
            } else 12
        }
        val old=Workspace(id="old",types=mapOf("HK" to "socks5"))
        assertTrue(probes.toggle(old,listOf("HK")))
        withTimeout(3000){entered.await()}
        probes.reset()
        assertTrue(probes.toggle(old.copy(id="new"),listOf("HK")))
        release.countDown()
        coroutineContext.job.children.toList().joinAll()
        assertEquals(listOf(12),probes.latencyHistory["HK"])
        assertEquals(12,probes.delays["HK"])
        assertFalse(probes.testingActive)
    }

    @Test fun runtimeDoesNotMixSessionsOrResetOffscreenCounts() {
        val monitor=RuntimeMonitor { null }
        fun sample(id:String,total:Long)=obj("running" to true,"session" to id,"download" to total)
        monitor.accept(sample("a",100),1000,7)
        monitor.accept(sample("a",200),2000,null)
        assertEquals(7,monitor.count)
        assertEquals(100L,monitor.meter.history.last().down)
        monitor.accept(sample("b",1000),3000,null)
        assertEquals(0,monitor.count)
        assertEquals(listOf(Sample()),monitor.meter.history)
        monitor.accept(obj("running" to false),4000,null)
        assertEquals(Meter(),monitor.meter)
    }
}
