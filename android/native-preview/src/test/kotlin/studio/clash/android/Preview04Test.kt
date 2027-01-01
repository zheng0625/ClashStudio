package studio.clash.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Preview04Test {
    @Test fun returnToEntryPoint() {
        val home = Screen()
        val connections = Screen(4, "连接", parent = home)
        val detail = Screen(4, "连接详情", parent = connections)
        assertEquals(2, detail.depth)
        assertEquals(connections, detail.back())
        assertEquals(home, detail.back().back())
        val proxy = Screen(1)
        assertEquals(proxy, Screen(1, "节点详情", "节点 A", proxy).back())
    }

    @Test fun chartRespectsDockAndGaps() {
        assertEquals(226, chartHeight(780, 84, 60, 410, 179, 320))
        assertEquals(320, chartHeight(1024, 90, 36, 245, 179, 320))
    }

    @Test fun compactScreenScrollsRatherThanCollapsingChart() {
        assertEquals(154, chartHeight(480, 84, 40, 370, 154, 320))
    }

    @Test fun optionalExpiryRetainsUsage() {
        val raw = "upload=20; download=7; total=100; expire=1893456000"
        val usage = NativeApi.usage(raw) as JSONObject
        assertEquals(1893456000L, usage.getLong("expire"))
        assertEquals(73L, usage.getLong("remaining"))
    }

    @Test fun unknownExpiryIsNotDisplayedAsExpired() {
        assertNull(NativeApi.usage(null))
        listOf("total=50", "expire=0", "expire=-1", "expire=invalid", "expire=9223372036854775807")
            .forEach { assertFalse((NativeApi.usage(it) as JSONObject).has("expire")) }
    }
}
