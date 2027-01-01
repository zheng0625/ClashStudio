package studio.clash.android

import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshTest {
    private val current = ScreenMode(1080, 2400, 60f)

    @Test fun highestAtCurrentResolution() {
        val modes = listOf(current.copy(hz = 120f), current, current.copy(hz = 90f),
            ScreenMode(720, 1600, 144f))
        assertEquals(120f, refreshTarget(current, modes), 0f)
    }

    @Test fun preserveFractionalRate() {
        assertEquals(119.88f, refreshTarget(current, listOf(current.copy(hz = 119.88f))), 0f)
    }

    @Test fun noVoteForStandardOrUnknownModes() {
        assertEquals(0f, refreshTarget(current, emptyList()), 0f)
        assertEquals(0f, refreshTarget(current, listOf(current, current.copy(hz = 60.01f),
            current.copy(hz = Float.NaN), current.copy(hz = Float.POSITIVE_INFINITY))), 0f)
    }
}
