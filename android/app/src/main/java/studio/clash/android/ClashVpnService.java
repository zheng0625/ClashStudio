package studio.clash.android;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import io.github.oviron.libmihomo.*;
import java.io.IOException;
import java.util.Locale;

/** Foreground VPN owner; mihomo takes and closes the detached TUN fd exactly once. */
public class ClashVpnService extends VpnService {
    public interface Extension {
        void filterApplications(VpnService.Builder builder) throws Exception;
        void customize(Notification.Builder notification);
        int notificationInterval();
    }
    private Extension extension() {
        return getApplication() instanceof Extension ? (Extension)getApplication() : null;
    }
    private static final String CHANNEL = "clash_vpn";
    private static final int NOTIFICATION = 27;
    private android.graphics.Bitmap notificationIcon;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ConnectivityManager.NetworkCallback upstreamObserver;
    private final Runnable refreshResolver = () -> CoreRuntime.INSTANCE.upstreamChanged(this);
    private void queueResolverRefresh() {
        handler.removeCallbacks(refreshResolver);
        handler.postDelayed(refreshResolver, 250);
    }
    // Passive: do not request a new radio, bind the process, replace profile DNS, or observe our own VPN.
    private void observeUplinks() {
        if (upstreamObserver != null) return;
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm == null) return;
        NetworkRequest networks = new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build();
        ConnectivityManager.NetworkCallback observer = new ConnectivityManager.NetworkCallback() {
            private final java.util.Map<Network,String> seen = new java.util.HashMap<>();
            @Override public void onLinkPropertiesChanged(Network n, LinkProperties p) {
                String path = p.getInterfaceName() + ":" + p.getLinkAddresses() + ":" + p.getRoutes() + ":" + p.getDnsServers();
                CoreRuntime.INSTANCE.observedUplink(n);
                if (!path.equals(seen.put(n, path))) queueResolverRefresh();
            }
            @Override public void onLost(Network n) {
                CoreRuntime.INSTANCE.lostUplink(n);
                if (seen.remove(n) != null) queueResolverRefresh();
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= 31) cm.registerBestMatchingNetworkCallback(networks, observer, handler);
            else cm.registerNetworkCallback(networks, observer, handler);
            upstreamObserver = observer;
        } catch (RuntimeException unavailable) {
            // Android OEMs can limit passive callbacks. A VPN can still start without this optimization.
            android.util.Log.w("ClashStudioCore", "Underlying network callbacks unavailable");
        }
    }
    private void stopObservingUplinks() {
        if (upstreamObserver != null) {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            if (cm != null) cm.unregisterNetworkCallback(upstreamObserver);
            upstreamObserver = null;
        }
        handler.removeCallbacks(refreshResolver);
    }
    private long tickUp, tickDown, tickAt;
    private final Runnable ticker = new Runnable() { @Override public void run() {
        // One hertz status-bar update: live rates plus session totals, sampled from the core counters.
        long[] totals = CoreRuntime.INSTANCE.trafficTotals();
        long now = SystemClock.elapsedRealtime();
        String text = tickAt > 0 && now > tickAt
            ? "↑ " + rate(totals[0] - tickUp, now - tickAt) + " · ↓ " + rate(totals[1] - tickDown, now - tickAt)
                + " · " + "累计 ↑ " + size(totals[0]) + " ↓ " + size(totals[1])
            : "VPN 已连接 · 正在统计流量";
        tickUp = totals[0]; tickDown = totals[1]; tickAt = now;
        getSystemService(NotificationManager.class).notify(NOTIFICATION, notification(text));
        handler.postDelayed(this, extension() == null ? 1000 : extension().notificationInterval());
    }};
    private static String rate(long bytes, long millis) { return size(Math.max(0, bytes * 1000 / Math.max(1, millis))) + "/s"; }
    private static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }
    @Override public void onCreate() {
        super.onCreate(); CoreRuntime.INSTANCE.attach(this);
        notificationIcon = android.graphics.BitmapFactory.decodeResource(getResources(), R.drawable.ic_brand);
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL, "VPN 连接", NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        observeUplinks();
        if (intent != null && "stop".equals(intent.getAction())) { CoreRuntime.INSTANCE.revoked(this); return START_NOT_STICKY; }
        startForeground(NOTIFICATION, notification("正在启动 VPN…"));
        CoreRuntime.INSTANCE.accept(this, intent == null ? null : intent.getStringExtra("request"));
        return START_NOT_STICKY;
    }
    private Notification notification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, ClashVpnService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder notification = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_launcher_foreground).setLargeIcon(notificationIcon).setContentTitle("Clash Studio VPN").setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text))
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE)
            .addAction(new Notification.Action.Builder(null, "停止", stop).build());
        if (extension() != null) extension().customize(notification);
        return notification.build();
    }
    void showRunning() { tickUp = 0; tickDown = 0; tickAt = 0; handler.removeCallbacks(ticker); handler.post(ticker); }
    interface CancellationCheck { void check() throws Exception; }
    void establishTunnel(Clash core, boolean ipv6, boolean strict, CancellationCheck cancellation) throws Exception {
        cancellation.check();
        Builder builder = new Builder().setSession("Clash Studio").setMtu(1500).setBlocking(false)
            .addAddress(TunnelPlan.V4, 30).addRoute("0.0.0.0", 0).addDnsServer(TunnelPlan.DNS4);
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false);
        if (ipv6) builder.addAddress(TunnelPlan.V6, 126).addRoute("::", 0).addDnsServer(TunnelPlan.DNS6);
        // Keep local network devices and wireless debugging reachable on Android 13+.
        if (!strict && Build.VERSION.SDK_INT >= 33) for (String route : new String[]{"10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16", "fe80::/10"}) {
            if (!ipv6 && route.contains(":")) continue; // Adding an IPv6 exclusion would enable IPv6 bypass.
            String[] parts = route.split("/");
            builder.excludeRoute(new IpPrefix(java.net.InetAddress.getByName(parts[0]), Integer.parseInt(parts[1])));
        }
        cancellation.check();
        if (extension() != null) extension().filterApplications(builder);
        cancellation.check();
        ParcelFileDescriptor descriptor = builder.establish();
        if (descriptor == null) throw new IOException("VPN permission revoked");
        try { cancellation.check(); } catch (Exception error) { descriptor.close(); throw error; }
        String startError = core.startTUN(descriptor.detachFd(), new TunInterface() {
            @Override public void protect(int fd) { ClashVpnService.this.protect(fd); }
            // The bridge cannot read /proc on Android 10+, so uid arrives as -1; the public
            // socket-owner lookup plus PackageManager gives per-connection app labels.
            private final java.util.Map<Integer,String> labels = new java.util.concurrent.ConcurrentHashMap<>();
            @Override public String resolverProcess(int protocol, String source, String target, int uid) {
                if (uid <= 0) uid = ownerUid(protocol, source, target);
                String label = resolveLabel(uid);
                if (label.isEmpty()) return "";
                return label;
            }
            private String resolveLabel(int uid) {
                if (uid <= 0) return "";
                String cached = labels.get(uid);
                if (cached != null) return cached;
                String resolved = "";
                try {
                    String[] packages = getPackageManager().getPackagesForUid(uid);
                    if (packages != null && packages.length > 0) {
                        // The kernel matches PROCESS-NAME against this value. Localized labels
                        // are presentation only; a package name remains stable across locales.
                        resolved = packages[0];
                    }
                } catch (Exception ignored) { }
                labels.put(uid, resolved);
                return resolved;
            }
            private int ownerUid(int protocol, String source, String target) {
                if (Build.VERSION.SDK_INT < 29) return 0;
                try {
                    android.net.ConnectivityManager manager = getSystemService(android.net.ConnectivityManager.class);
                    java.net.InetSocketAddress local = parseAddress(source), remote = parseAddress(target);
                    if (manager == null || local == null || remote == null) return 0;
                    // getConnectionOwnerUid protocol values: TCP = 6, UDP = 17 (public constants).
                    int[] order = protocol == 17 ? new int[]{17, 6} : new int[]{6, 17};
                    for (int candidate : order) {
                        int owner = manager.getConnectionOwnerUid(candidate, local, remote);
                        if (owner > 0) return owner;
                    }
                } catch (Exception ignored) { }
                return 0;
            }
            private java.net.InetSocketAddress parseAddress(String value) {
                if (value == null) return null;
                int port = value.lastIndexOf(':');
                if (port <= 0 || port == value.length() - 1) return null;
                try {
                    String host = value.indexOf(':') != port ? value.substring(value.indexOf('[') == 0 ? 1 : 0, value.lastIndexOf(']') > 0 ? value.lastIndexOf(']') : port) : value.substring(0, port);
                    return new java.net.InetSocketAddress(java.net.InetAddress.getByName(host), Integer.parseInt(value.substring(port + 1)));
                } catch (Exception error) { return null; }
            }
        }, "ClashStudio", "gvisor", TunnelPlan.addresses(ipv6), TunnelPlan.dns(ipv6), 1500);
        if (startError != null) throw new IOException("Native TUN start failed: " + startError);
    }
    void finishService() { handler.removeCallbacks(ticker); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); }
    @Override public void onRevoke() { CoreRuntime.INSTANCE.revoked(this); super.onRevoke(); }
    @Override public void onDestroy() { stopObservingUplinks(); handler.removeCallbacks(ticker); CoreRuntime.INSTANCE.revoked(this); super.onDestroy(); }
}
