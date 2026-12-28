package studio.clash.android;
import org.json.*;
import java.util.Locale;
final class CnDirect {
    static void apply(JSONObject config,JSONObject dns,boolean manageDns)throws Exception {
        JSONArray rules=config.optJSONArray("rules");if(rules==null)return;
        JSONObject p=config.optJSONObject("rule-providers");if(p==null){if(config.has("rule-providers"))throw new JSONException("invalid rule-providers");p=new JSONObject();config.put("rule-providers",p);}
        JSONArray out=new JSONArray();int at=rules.length();
        for(int i=0;i<rules.length();i++){String t=rules.optString(i).split(",",2)[0].trim().toUpperCase(Locale.ROOT);if(t.equals("MATCH")||t.equals("FINAL")){at=i;break;}}
        for(int i=0;i<at;i++)out.put(rules.get(i));
        for(String key:new String[]{"geosite","geoip"}) {
            String name="ClashStudio-CN-"+key;while(p.has(name))name+="_";
            p.put(name,new JSONObject().put("type","file").put("format","mrs").put("behavior",key.equals("geosite")?"domain":"ipcidr").put("path","studio-cn/"+key+".mrs"));
            out.put("RULE-SET,"+name+",DIRECT");
        }
        for(int i=at;i<rules.length();i++)out.put(rules.get(i));config.put("rules",out);
        JSONObject policy=dns.optJSONObject("nameserver-policy"); boolean cnSystem=false;
        if(policy!=null)for(String k:new String[]{"+.cn","*.cn",".cn","geosite:cn"})cnSystem|=CoreConfig.usesSystemDns(policy.opt(k));
        if(manageDns&&!dns.has("direct-nameserver")&&!dns.has("direct-nameserver-follow-policy")&&cnSystem)
            dns.put("direct-nameserver",new JSONArray().put("system")).put("direct-nameserver-follow-policy",true);
    }
}
