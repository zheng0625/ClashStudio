package studio.clash.android;
import org.json.*;
import java.util.Locale;
final class CnDirect {
    static JSONObject apply(JSONObject config)throws Exception {
        JSONArray rules=config.optJSONArray("rules");if(rules==null)return new JSONObject().put("added_rules",new JSONArray()).put("insertion_index",0);
        JSONObject p=config.optJSONObject("rule-providers");if(p==null){if(config.has("rule-providers"))throw new JSONException("invalid rule-providers");p=new JSONObject();config.put("rule-providers",p);}
        JSONArray out=new JSONArray(),added=new JSONArray();int at=rules.length();
        for(int i=0;i<rules.length();i++){String t=rules.optString(i).split(",",2)[0].trim().toUpperCase(Locale.ROOT);if(t.equals("MATCH")||t.equals("FINAL")){at=i;break;}}
        for(int i=0;i<at;i++)out.put(rules.get(i));
        for(String key:new String[]{"geosite","geoip"}) {
            String name="ClashStudio-CN-"+key;while(p.has(name))name+="_";
            p.put(name,new JSONObject().put("type","file").put("format","mrs").put("behavior",key.equals("geosite")?"domain":"ipcidr").put("path","studio-cn/"+key+".mrs"));
            String rule="RULE-SET,"+name+",DIRECT"+(key.equals("geoip")?",no-resolve":""); out.put(rule); added.put(rule);
        }
        for(int i=at;i<rules.length();i++)out.put(rules.get(i));config.put("rules",out);
        return new JSONObject().put("added_rules",added).put("insertion_index",at);
    }
}
