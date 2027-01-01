package studio.clash.android

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameSamplesTest {
    @Test fun scrollIncludesFlingAndDoesNotOverrideNewDockTap() {
        val windows=ActionWindows()
        windows.scrolling(10,true)
        assertEquals(2,windows.at(800_000_000L))
        windows.scrolling(900_000_000L,false)
        assertEquals(2,windows.at(949_999_999L))
        assertEquals(0,windows.at(950_000_000L))
        windows.scrolling(960_000_000L,true)
        windows.mark(970_000_000L,true)
        windows.scrolling(980_000_000L,false)
        assertEquals(1,windows.at(990_000_000L))
    }

    @Test fun reportsFrameDistributionAndPhaseMetrics() {
        val samples=FrameSamples()
        for(i in 100L downTo 1L)samples.add(i,-1,-1,0,delayNs=i,animationNs=i+10,swapNs=i+20)
        val r=samples.report(120f,false)
        assertEquals(listOf(50L,90L,95L,99L),listOf(r.p50,r.p90,r.p95,r.p99))
        assertEquals(listOf(95L,105L,115L),listOf(r.delayP95,r.animationP95,r.swapP95))
    }

    @Test fun onlyConnectionConsumersRequestSnapshots() {
        assertEquals(listOf(0,4),(0..4).filter{Screen(it).needsConnections()})
        assertEquals(true,Screen(4,"连接",parent=Screen(4)).needsConnections())
        assertEquals(false,Screen(4,"帧耗时检测",parent=Screen(4)).needsConnections())
        assertEquals(false,Screen(1,"节点详情",parent=Screen(1)).needsConnections())
    }

    @Test fun mixedOperationsUseLatestWindowWithoutDoubleCounting() {
        val windows=ActionWindows()
        windows.mark(100L,true)
        windows.mark(100_000_100L,false)
        assertEquals(0,windows.at(99L))
        assertEquals(0,windows.at(150_000_100L))
        val samples=FrameSamples()
        samples.add(12_000_000,-1,-1,0,timestamp=101)
        samples.add(6_000_000,-1,-1,0,timestamp=100_000_100)
        samples.add(30_000_000,-1,-1,0,timestamp=200_000_100)
        val result=samples.report(120f,false,windows)
        assertEquals(3,result.frames)
        assertEquals(SegmentStats(1,12_000_000,1),result.dock)
        assertEquals(SegmentStats(1,6_000_000,0),result.scroll)
    }

    @Test fun pageLayersFollowDockAndDetailDepth() {
        val home = Screen()
        val settings = Screen(4)
        val child = Screen(4, "帧耗时检测", parent=settings)
        assertEquals(0f, pageOffset(home, home))
        assertEquals(-1f, pageOffset(home, settings))
        assertEquals(1f, pageOffset(settings, home))
        assertEquals(-.25f, pageOffset(settings, child))
        assertEquals(1f, pageOffset(child, settings))
    }

    @Test fun phasePercentilesUseIndependentValidSamples() {
        val s = FrameSamples()
        s.add(0,-1,-1,0,990,990,990)
        s.add(500,-1,-1,0,110,20,-1)
        s.add(550,-1,-1,0,100,40,0)
        val r = s.report(120f,false)
        assertEquals(110L,r.layoutP95)
        assertEquals(40L,r.drawP95)
        assertEquals(0L,r.syncP95)
    }

    @Test fun targetBudgetIsSeparateFromSystemDeadline() {
        val s = FrameSamples()
        s.add(8_333_333, 8_000_000, 5_000_000, 0)
        s.add(8_333_334, 16_666_666, 4_000_000, 2)
        s.add(17_000_000, 16_666_666, -1, 0)
        val r = s.report(60f, false)
        assertEquals(2, r.over120)
        assertEquals(2, r.missed)
        assertEquals(3, r.deadlines)
        assertEquals(5_000_000L, r.gpuP95)
        assertEquals(2, r.droppedReports)
    }
    @Test fun ignoresUnsupportedCountersAndComputesNearestRank() {
        val s = FrameSamples()
        s.add(-1, -1, -1, 0)
        assertEquals(0, s.report(120f, false).frames)
        for(i in 100L downTo 1L) s.add(i, -1, -1, 0)
        val r = s.report(120f, false)
        assertEquals(95L, r.p95)
        assertEquals(-1L, r.gpuP95)
        assertEquals(0, r.deadlines)
    }
}
