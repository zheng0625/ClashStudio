package studio.clash.android

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class ModuleCodecTest {
    @get:Rule val folder=TemporaryFolder()
    private val dev=RouteModule("开发","DIRECT",symbol=1,hue=3,rules=listOf(
        Match("DOMAIN","a.example.org"),Match("DOMAIN","off.example.org",false)))
    private val media=RouteModule("媒体","REJECT",rules=listOf(Match("DOMAIN-SUFFIX","example.org")))

    @Test fun roundTripPreservesOrderAndDisabledRules(){
        val original=listOf(media,dev,dev.copy(enabled=false))
        val saved=ModuleCodec.encode(original).toString()
        val restored=ModuleCodec.decode(saved)
        assertEquals(original,restored)
        val flat=ModuleCodec.flatten(restored)
        assertEquals(5,flat.length())
        assertEquals("REJECT",flat.getJSONObject(0).getString("target"))
        assertTrue(flat.getJSONObject(1).getBoolean("enabled"))
        for(i in 2..4)assertFalse(flat.getJSONObject(i).getBoolean("enabled"))
    }
    @Test fun compiledOverlayIsPerProfileAndBeforeSubscription(){
        val routing=AndroidRouting(folder.root)
        val config=ConfigEngine.parse(NativeApi.DEMO)
        routing.save("a",1,ModuleCodec.flatten(listOf(dev,media)),config)
        val reopened=AndroidRouting(folder.root)
        val applied=reopened.overlay("a",config).getJSONArray("rules")
        assertEquals("DOMAIN,a.example.org,DIRECT",applied.getString(0))
        assertEquals("DOMAIN-SUFFIX,example.org,REJECT",applied.getString(1))
        assertEquals(3,applied.length())
        assertEquals(1,reopened.overlay("b",config).getJSONArray("rules").length())
    }
    @Test fun conflictingModuleExitIsRejected(){
        val routing=AndroidRouting(folder.root)
        assertThrows(ProfileStore.Failure::class.java){
            routing.save("a",1,ModuleCodec.flatten(listOf(dev,dev.copy(target="REJECT"))),ConfigEngine.parse(NativeApi.DEMO))
        }
        assertEquals(1,routing.revision())
    }
}
