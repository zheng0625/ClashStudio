package studio.clash.android;

import org.json.*;
import java.util.*;

/** Network listeners and routing are owned by Android, never by an imported profile. */
final class CoreConfig {
    static JSONObject prepare(JSONObject source, JSONObject settings, int port) throws Exception {
        if (port < 1024 || port > 65535) throw new ProfileStore.Failure(422, "代理端口必须为 1024–65535");
        JSONObject config = ConfigEngine.copy(source);
        boolean ipv6Auto = settings.optBoolean("ipv6_auto", !settings.has("ipv6"));
        boolean dualStack = ipv6Auto ? source.optBoolean("ipv6", true) : settings.optBoolean("ipv6", true);
        JSONObject sourceDns = source.optJSONObject("dns");
        boolean dnsIpv6 = dualStack && (!ipv6Auto || sourceDns == null || sourceDns.optBoolean("ipv6", true));
        for (String field : Arrays.asList("external-controller", "external-controller-tls", "external-controller-unix", "external-controller-pipe", "external-ui", "external-ui-url", "secret", "listeners", "authentication", "interface-name", "routing-mark", "ss-config", "vmess-config", "tuic-server")) config.remove(field);
        for (String field : Arrays.asList("port", "socks-port", "redir-port", "tproxy-port")) config.put(field, 0);
        config.put("mixed-port", port).put("allow-lan", false).put("bind-address", "127.0.0.1")
            .put("tun", new JSONObject().put("enable", false)).put("find-process-mode", "off")
            .put("ipv6", dualStack).put("log-level", "warning")
            .put("profile", new JSONObject().put("store-selected", false).put("store-fake-ip", true));
        if (!Arrays.asList("rule", "global", "direct").contains(config.optString("mode"))) config.put("mode", "rule");
        JSONObject dns = config.optJSONObject("dns"); if (dns == null) dns = new JSONObject();
        dns.put("enable", true).put("listen", "").put("ipv6", dnsIpv6);
        if (!dns.has("enhanced-mode")) dns.put("enhanced-mode", "fake-ip");
        dns.put("fake-ip-range", TunnelPlan.FAKE4);
        if (!dns.has("nameserver")) dns.put("nameserver", new JSONArray().put("https://223.5.5.5/dns-query").put("https://1.1.1.1/dns-query"));
        if (!dns.has("default-nameserver")) dns.put("default-nameserver", new JSONArray().put("223.5.5.5").put("1.1.1.1"));
        JSONObject override = settings.optJSONObject("dns_override");
        if (override != null && override.optBoolean("enabled")) {
            dns.put("enhanced-mode", override.getString("mode"));
            String[][] fields = {{"nameserver","nameserver"},{"fallback","fallback"},{"bootstrap","default-nameserver"},{"proxy_nameserver","proxy-server-nameserver"},{"fake_ip_filter","fake-ip-filter"}};
            for (String[] pair : fields) dns.put(pair[1], override.getJSONArray(pair[0]));
        }
        // With no v6 pool Mihomo intentionally returns NODATA for AAAA in fake-ip mode.
        if (dnsIpv6 && "fake-ip".equals(dns.optString("enhanced-mode"))) dns.put("fake-ip-range6", TunnelPlan.FAKE6);
        else dns.remove("fake-ip-range6");
        // On a cold mobile resolver, a quick empty A may beat the only usable AAAA
        // by more than the core default (100ms). Preserve explicit profile policy.
        if (dualStack && !dns.has("ipv6-timeout")) dns.put("ipv6-timeout", 1000);
        if (settings.optBoolean("dns_leak_prevention", false)) {
            protectDns(config, dns);
        }
        config.put("dns", dns);
        // Prevent profile paths from escaping the private core directory.
        for (String field : Arrays.asList("proxy-providers", "rule-providers")) {
            JSONObject providers = config.optJSONObject(field);
            if (providers != null) for (String key : ConfigEngine.keys(providers)) {
                JSONObject provider = providers.getJSONObject(key);
                if (provider.optString("type").equals("file")) throw new ProfileStore.Failure(422, "安卓暂不支持引用外部文件的 Provider，请使用 HTTPS Provider");
                provider.put("path", "providers/" + UUID.nameUUIDFromBytes((field+key).getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".yaml");
            }
        }
        if(settings.optBoolean("cn_direct_enhanced",false)) CnDirect.apply(config);
        return config;
    }
    static boolean usesSystemDns(Object value) throws JSONException {
        if (value instanceof String) {
            String v=((String)value).trim().toLowerCase(Locale.ROOT);
            return v.equals("system") || v.startsWith("system://");
        }
        if (value instanceof JSONObject) {
            JSONObject object=(JSONObject)value;
            for (String k:ConfigEngine.keys(object)) if (usesSystemDns(object.get(k))) return true;
        } else if (value instanceof JSONArray) {
            JSONArray array=(JSONArray)value;
            for (int i=0;i<array.length();i++) if (usesSystemDns(array.get(i))) return true;
        }
        return false;
    }
    private static void protectDns(JSONObject config, JSONObject dns) throws Exception {
        JSONArray groups = config.optJSONArray("proxy-groups");
        if (groups == null) groups = new JSONArray();
        Set<String> names = new HashSet<>();
        for (String key : Arrays.asList("proxy-groups", "proxies")) {
            JSONArray values = config.optJSONArray(key);
            if (values != null) for (int i = 0; i < values.length(); i++) names.add(values.getJSONObject(i).getString("name"));
        }
        String name = "ClashStudio-DNS";
        while (names.contains(name)) name += "-protected";
        groups.put(new JSONObject().put("name", name).put("type", "url-test").put("include-all", true)
            .put("url", "https://www.gstatic.com/generate_204").put("interval", 300).put("lazy", true)
            .put("exclude-type", "Direct|Compatible|Pass|PassRule|Rematch|Dns").put("empty-fallback", "REJECT"));
        config.put("proxy-groups", groups);
        for (String key : Arrays.asList("nameserver-policy", "fallback", "fallback-filter", "proxy-server-nameserver-policy", "prefer-h3")) dns.remove(key);
        dns.put("enable", true).put("respect-rules", true)
            .put("nameserver", new JSONArray().put("https://1.1.1.1/dns-query#" + name).put("https://8.8.8.8/dns-query#" + name))
            .put("default-nameserver", new JSONArray().put("223.5.5.5"))
            .put("proxy-server-nameserver", new JSONArray().put("https://223.5.5.5/dns-query#DIRECT"))
            .put("direct-nameserver", new JSONArray().put("https://223.5.5.5/dns-query#DIRECT"))
            .put("direct-nameserver-follow-policy", false);
    }
}
