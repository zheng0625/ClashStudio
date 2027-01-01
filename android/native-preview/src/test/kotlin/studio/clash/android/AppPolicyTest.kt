package studio.clash.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AppPolicyTest {
    private val pkg="org.example.app"
    private val named=Match(PACKAGE_RULE,pkg)
    private val domain=Match("DOMAIN-SUFFIX","example.org")
    private val modules=listOf(RouteModule("A","DIRECT",rules=listOf(domain)),RouteModule("B","REJECT",rules=listOf(named)))

    @Test fun emptyAllowListRejectedAndBothSetsRetained(){
        val p=AppPolicy(AppMode.EXCLUDE,setOf(pkg),setOf("org.other.app"))
        assertFalse(p.admits(pkg))
        assertTrue(p.admits("com.example.any"))
        assertEquals(p,AppPolicy.decode(p.encode()))
        val only=p.copy(mode=AppMode.INCLUDE)
        assertFalse(only.admits(pkg))
        assertTrue(only.admit(setOf(pkg)).admits(pkg))
        assertEquals(setOf(pkg),only.exclude)
        assertThrows(IllegalStateException::class.java){only.withSelection(emptySet()).validate()}
        assertThrows(IllegalStateException::class.java){p.withSelection(setOf("foo,bar")).validate()}
    }
    @Test fun bindingMovesPackageAndPreservesUnrelatedRules(){
        val result=bindApps(modules,0,setOf(pkg))
        assertEquals(listOf(domain,named),result.first().rules)
        assertTrue(result.last().rules.isEmpty())
        assertEquals(result,bindApps(result,0,setOf(pkg)))
        assertEquals(listOf(domain),bindApps(result,0,emptySet())[0].rules)
        assertEquals(listOf(named),modules[1].rules)
    }
    @Test fun predictionUsesScopeThenModeThenOrderedEnabledRules(){
        val ws=Workspace(modules=modules)
        assertEquals("DIRECT",predict(ws,"rule",pkg,"API.Example.Org.").result)
        assertEquals("REJECT",predict(ws,"rule",pkg,"notexample.org").result)
        assertEquals("REJECT",predict(ws,"rule",pkg,"").result)
        assertEquals("全局策略",predict(ws,"global",pkg,"").result)
        assertEquals("绕过 VPN",predict(ws.copy(policy=AppPolicy(AppMode.EXCLUDE,setOf(pkg))),"global",pkg,"").result)
        assertNull(predict(ws.copy(modules=listOf(modules[1].copy(enabled=false))),"rule",pkg,"").index)
    }
    @Test fun backupIsVersionedAndRejectsInvalidIcons(){
        val before=PolicyBackup(modules,AppPolicy())
        assertEquals(before,PolicyBackup.decode(JSONObject(before.encode().toString())))
        assertThrows(IllegalStateException::class.java){PolicyBackup.decode(before.encode().put("format","unknown"))}
        val invalid=before.encode()
        invalid.getJSONArray("modules").getJSONObject(0).put("symbol",42)
        assertThrows(IllegalStateException::class.java){PolicyBackup.decode(invalid)}
    }
}
