package studio.clash.android

import org.junit.Assert.*
import org.junit.Test

class DesignInteractionTest {
    @Test fun detectRegion() {
        assertEquals("香港", nodeRegion("HK02 · 线路 A"))
        assertEquals("日本", nodeRegion("🇯🇵 03"))
        assertEquals("新加坡", nodeRegion("新加坡 · 01"))
        assertEquals("", nodeRegion("Business"))
    }

    @Test fun preferExactDomain() {
        assertEquals(Match("DOMAIN","a.example.org"),connectionMatch("A.Example.Org.","192.0.2.1"))
        assertNull(connectionMatch("",""))
    }

    @Test fun singleAddressOnly() {
        assertEquals(Match("IP-CIDR","192.0.2.1/32"),connectionMatch("","192.0.2.1"))
        assertEquals(Match("IP-CIDR6","2001:db8::1/128"),connectionMatch("[2001:db8::1]",""))
    }
}
