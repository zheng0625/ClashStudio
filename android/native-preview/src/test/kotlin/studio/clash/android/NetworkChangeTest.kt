package studio.clash.android

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class NetworkChangeTest {
    private fun settings()=ProfileStore.defaults().put("allow_lan",true)
        .put("lan_auth",true).put("lan_username","studio").put("lan_password","example-fixture")
        .put("tun_strict_route",true)

    @Test fun subscriptionCannotOpenListenerOrBypassAuthentication() {
        val config=JSONObject("""{"allow-lan":true,"skip-auth-prefixes":["0.0.0.0/0"],"authentication":["bad:user"]}""")
        assertFalse(PreviewNetwork.configure(config,ProfileStore.defaults(),"rule",true))
        assertFalse(config.getBoolean("allow-lan"))
        assertEquals("127.0.0.1",config.getString("bind-address"))
        assertFalse(config.has("authentication"))
        assertTrue(PreviewNetwork.configure(config,settings(),"global",true))
        assertEquals("global",config.getString("mode"))
        assertEquals("studio:example-fixture",config.getJSONArray("authentication").getString(0))
        assertEquals(listOf("127.0.0.1/32","::1/128"),config.getJSONArray("skip-auth-prefixes").strings())
        assertFalse("0.0.0.0/0" in config.getJSONArray("lan-allowed-ips").strings())
    }

    @Test fun refusesMissingPermissionAndUnsafeCredentials() {
        assertThrows(IllegalStateException::class.java){PreviewNetwork.configure(JSONObject(),settings(),"rule",false)}
        for(secret in listOf("short","bad:password","bad\npassword"))
            assertThrows(IllegalStateException::class.java){
                PreviewNetwork.configure(JSONObject(),settings().put("lan_password",secret),"rule",true)
            }
    }

    @Test fun settingsRoundTripAndDisableClearsCredentials() {
        val dir=Files.createTempDirectory("preview-network").toFile()
        try {
            ProfileStore(dir).saveSettings(settings())
            val store=ProfileStore(dir)
            val saved=store.settings()
            assertTrue(saved.getBoolean("tun_strict_route"))
            val off=disableSharing()
            off.keys().forEach { saved.put(it,off.get(it)) }
            store.saveSettings(saved)
            assertEquals("",store.settings().getString("lan_password"))
            assertFalse(store.settings().getBoolean("allow_lan"))
        }finally {dir.deleteRecursively()}
    }

    @Test fun disconnectedEditsNeverStartVpnAndRunningAppliesOnce() = runBlocking {
        val calls=mutableListOf<String>()
        for(active in listOf(false,true)) {
            reapplyChange(active,{true},{fail()},{calls.add("apply")},{fail()})
            assertEquals(if(active)1 else 0,calls.size)
        }
    }

    @Test fun failureRestoresBeforeRestartAndStopWins() = runBlocking {
        for(stopped in listOf(false,true)){
            val calls=mutableListOf<String>()
            var current=true
            val result=runCatching {
                reapplyChange(true,{current},{calls.add("restore")},{
                    current=!stopped
                    error("invalid")
                },{calls.add("restart")})
            }
            assertTrue(result.isFailure)
            assertEquals(if(stopped)listOf("restore") else listOf("restore","restart"),calls)
        }
    }

    @Test fun cancelledTransactionDoesNotRestart() = runBlocking {
        var restored=false
        val result=runCatching{
            reapplyChange(true,{true},{restored=true},{throw CancellationException()},{fail()})
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertTrue(restored)
    }

    @Test fun exitAddressIncludesDistinctLocationAndWorksWithIpv6() {
        val result=obj("ip" to "2001:db8::1","country" to "日本","region" to "东京","city" to "东京")
        assertEquals(ExitAddress("2001:db8::1","日本 · 东京"),ExitAddress.from(result))
        assertEquals(ExitAddress("",""),ExitAddress.from(JSONObject()))
    }
}
