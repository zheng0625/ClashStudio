package studio.clash.android;

/** One address plan for VpnService, native DNS interception and Mihomo Fake-IP.
 * The synthetic IPv6 prefix is distinct from the virtual DNS/interface subnet. */
final class TunnelPlan {
    static final String V4 = "198.19.0.1", DNS4 = "198.19.0.2", FAKE4 = "198.19.0.1/16";
    static final String V6 = "fdfe:dcba:9876::1", DNS6 = "fdfe:dcba:9876::2";
    static final String FAKE6 = "fdfe:dcba:9877::1/64";
    static String addresses(boolean ipv6) { return V4 + "/30" + (ipv6 ? "," + V6 + "/126" : ""); }
    static String dns(boolean ipv6) { return DNS4 + (ipv6 ? "," + DNS6 : ""); }
    private TunnelPlan() {}
}
