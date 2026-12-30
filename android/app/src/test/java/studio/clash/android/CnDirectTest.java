package studio.clash.android;
import org.json.*;
import org.junit.Test;
import java.io.InputStream;
import static org.junit.Assert.*;
public class CnDirectTest {
    @Test public void contractAndPrivacy()throws Exception {
        JSONObject f;try(InputStream in=getClass().getResourceAsStream("/cn-direct-contract.json");java.util.Scanner scanner=new java.util.Scanner(in,"UTF-8").useDelimiter("\\A")){f=new JSONObject(scanner.next());}
        JSONObject source=new JSONObject().put("rules",f.getJSONArray("before")).put("rule-providers",new JSONObject().put("ClashStudio-CN-geosite",new JSONObject().put("type","http").put("url","https://example.invalid/set"))).put("dns",new JSONObject().put("nameserver-policy",new JSONObject().put("+.cn",new JSONArray().put("system"))));
        assertFalse(ProfileStore.defaults().getBoolean("cn_direct_enhanced"));
        JSONObject pref=ProfileStore.defaults().put("cn_direct_enhanced",true);
        JSONObject c=CoreConfig.prepare(source,pref,17890);assertEquals(f.getJSONArray("after").toString(),c.getJSONArray("rules").toString());
        assertEquals(f.getJSONArray("before").toString(),source.getJSONArray("rules").toString());
        assertFalse(c.getJSONObject("dns").has("direct-nameserver")); assertEquals("system",c.getJSONObject("dns").getJSONObject("nameserver-policy").getJSONArray("+.cn").getString(0));
        assertEquals("studio-cn/geosite.mrs",c.getJSONObject("rule-providers").getJSONObject("ClashStudio-CN-geosite_").getString("path"));
        assertTrue(c.getJSONObject("rule-providers").getJSONObject("ClashStudio-CN-geosite").getString("path").startsWith("providers/"));
        assertFalse(CoreConfig.prepare(source,ConfigEngine.copy(pref).put("dns_leak_prevention",true),17890).getJSONObject("dns").getBoolean("direct-nameserver-follow-policy"));
        for(String mode:new String[]{"direct","global"})assertFalse(CoreConfig.prepare(ConfigEngine.copy(source).put("mode",mode),pref,17890).getJSONObject("dns").has("direct-nameserver"));
        pref.getJSONObject("dns_override").put("enabled",true);assertFalse(CoreConfig.prepare(source,pref,17890).getJSONObject("dns").has("direct-nameserver"));
        assertEquals(f.getJSONArray("before").toString(),CoreConfig.prepare(source,ProfileStore.defaults(),17890).getJSONArray("rules").toString());
    }
}
