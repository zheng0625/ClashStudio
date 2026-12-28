package studio.clash.android;

import java.io.*;
import java.net.*;
import java.util.Arrays;
import java.util.concurrent.*;

/** Private loopback transport for the native core's system resolver.
 * The platform lookup is explicitly scoped to a physical network by its owner.
 * No imported DNS rules are rewritten and no LAN listener is opened.
 */
final class SystemDnsRelay implements Closeable {
    interface Lookup { byte[] query(byte[] request) throws Exception; }
    private final DatagramSocket udp;
    private final ServerSocket tcp;
    private final ExecutorService workers = new ThreadPoolExecutor(2, 8, 30, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(32), daemon("system-dns-worker"), new ThreadPoolExecutor.AbortPolicy());
    private final Lookup lookup;
    private static ThreadFactory daemon(String name) {
        return r -> { Thread t = new Thread(r, name); t.setDaemon(true); return t; };
    }
    SystemDnsRelay(Lookup lookup) throws IOException {
        this.lookup = lookup;
        InetAddress loop = InetAddress.getByName("127.0.0.1");
        tcp = new ServerSocket(0, 16, loop);
        try { udp = new DatagramSocket(new InetSocketAddress(loop, tcp.getLocalPort())); }
        catch (IOException e) { tcp.close(); throw e; }
        daemon("system-dns-udp").newThread(this::serveUdp).start();
        daemon("system-dns-tcp").newThread(this::serveTcp).start();
    }
    String endpoint() { return "127.0.0.1:" + tcp.getLocalPort(); }
    private byte[] answer(byte[] request) {
        try {
            byte[] a = lookup.query(request);
            if (a != null && a.length >= 12 && a.length <= 65507) { a[0]=request[0]; a[1]=request[1]; return a; }
        } catch (Exception ignored) { }
        // Return a minimal SERVFAIL, not stale answers or a timeout.
        int end=12;
        while(end<request.length) {
            int n=request[end++]&255;
            if(n==0)break;
            if(n>63 || end+n>request.length){end=12;break;}
            end+=n;
        }
        if(end>12 && end+4<=request.length)end+=4;else end=12;
        byte[] result = Arrays.copyOf(request,end);
        result[2] = (byte)(0x80 | (request[2]&1)); result[3]=(byte)0x82;
        Arrays.fill(result,4,12,(byte)0); if(end>12)result[5]=1;
        return result;
    }
    private void serveUdp() {
        while (!udp.isClosed()) try {
            DatagramPacket p = new DatagramPacket(new byte[65507], 65507);
            udp.receive(p);
            if (p.getLength()<12 || !p.getAddress().isLoopbackAddress()) continue;
            byte[] request = Arrays.copyOfRange(p.getData(),p.getOffset(),p.getOffset()+p.getLength());
            try { workers.execute(() -> {
                byte[] a = answer(request);
                try { udp.send(new DatagramPacket(a,a.length,p.getSocketAddress())); } catch (IOException ignored) { }
            }); } catch (RejectedExecutionException ignored) { }
        } catch (IOException ignored) { if (!udp.isClosed()) break; }
    }
    private void serveTcp() {
        while (!tcp.isClosed()) try {
            Socket s = tcp.accept();
            try { workers.execute(() -> serveClient(s)); } catch (RejectedExecutionException refused) { s.close(); }
        } catch (IOException ignored) { if (!tcp.isClosed()) break; }
    }
    private void serveClient(Socket s) {
        try (Socket client = s) {
            client.setSoTimeout(5000);
            DataInputStream in = new DataInputStream(client.getInputStream());
            DataOutputStream out = new DataOutputStream(client.getOutputStream());
            while (!tcp.isClosed()) {
                int length=in.readUnsignedShort();
                if (length<12) return;
                byte[] q=new byte[length]; in.readFully(q);
                byte[] a=answer(q); out.writeShort(a.length);out.write(a);out.flush();
            }
        } catch (IOException ignored) { }
    }
    public void close() {
        udp.close();try { tcp.close(); } catch (IOException ignored) { }
        workers.shutdownNow();
    }
}
