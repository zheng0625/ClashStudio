package studio.clash.android;

import android.content.Context;
import android.net.*;
import android.os.Build;
import android.os.CancellationSignal;
import java.net.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

/** Android-specific system DNS. Never use the VPN network or its synthetic DNS. */
final class PhysicalDns {
    private final ConnectivityManager manager;
    private volatile Network observed;
    private volatile SystemDnsRelay relay;
    PhysicalDns(Context context) { manager=context.getSystemService(ConnectivityManager.class); }
    void observe(Network network) { observed=network; }
    void lost(Network network) { if (network.equals(observed)) observed=null; }
    private boolean eligible(Network n) {
        if(n==null || manager==null)return false;
        NetworkCapabilities c=manager.getNetworkCapabilities(n);
        return c!=null && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }
    Network current() {
        if(manager==null)return null;
        Network n=manager.getActiveNetwork();
        if(eligible(n))return n;
        n=observed;
        if(eligible(n))return n;
        // Initial snapshot before the passive callback fires. Normally active network
        // is physical before VPN setup; after setup the best-match callback is authoritative.
        Network fallback=null;
        for(Network x:manager.getAllNetworks())if(eligible(x)) {
            NetworkCapabilities c=manager.getNetworkCapabilities(x);
            if(c!=null&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)){
                if(c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))return x;
                fallback=x;
            } else if(fallback==null)fallback=x;
        }
        return fallback;
    }
    synchronized void disable() {
        if (relay != null) { relay.close(); relay=null; }
    }
    synchronized String endpoint() throws Exception {
        if(Build.VERSION.SDK_INT>=29) {
            if(relay==null)relay=new SystemDnsRelay(this::query);
            return relay.endpoint();
        }
        Network n=current(); LinkProperties properties=n==null?null:manager.getLinkProperties(n);
        // API 28 supports Private DNS, but no public rawQuery API. Do not downgrade
        // a configured strict/private transport to UDP on those devices.
        if(properties==null || (Build.VERSION.SDK_INT>=28 && (properties.isPrivateDnsActive() || properties.getPrivateDnsServerName()!=null)))return "";
        ArrayList<String> addresses=new ArrayList<>();
        for(InetAddress ip:properties.getDnsServers()) {
            if(ip.isAnyLocalAddress()||ip.isLoopbackAddress()||ip.isMulticastAddress()||ip.isLinkLocalAddress())continue;
            String literal=ip.getHostAddress();
            if(literal.startsWith("198.19.")||literal.toLowerCase(Locale.ROOT).startsWith("fdfe:dcba:987"))continue;
            addresses.add(ip instanceof Inet6Address?"["+literal+"]:53":literal+":53");
        }
        return String.join(",",addresses);
    }
    @android.annotation.TargetApi(29)
    private byte[] query(byte[] data) throws Exception {
        Network n=current();
        if(n==null)throw new IllegalStateException("No physical DNS upstream");
        CancellationSignal cancellation=new CancellationSignal();
        CompletableFuture<byte[]> reply=new CompletableFuture<>();
        DnsResolver.getInstance().rawQuery(n,data,DnsResolver.FLAG_EMPTY,Runnable::run,cancellation,
            new DnsResolver.Callback<byte[]>() {
                @Override public void onAnswer(byte[] answer,int rcode){reply.complete(answer);}
                @Override public void onError(DnsResolver.DnsException error){reply.completeExceptionally(error);}
            });
        try { byte[] answer=reply.get(4, TimeUnit.SECONDS);
            if (!n.equals(current())) throw new IOException("DNS upstream changed");
            return answer; }
        finally { cancellation.cancel(); }
    }
}
