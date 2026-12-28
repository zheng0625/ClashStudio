package studio.clash.android;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.atomic.AtomicReference;

public class SystemDnsRelayTest {
    private static byte[] query(int type) {
        return new byte[]{1,2,1,0,0,1,0,0,0,0,0,0,1,120,0,0,(byte)type,0,1};
    }
    private static byte[] udp(SystemDnsRelay relay, byte[] query) throws Exception {
        int port=Integer.parseInt(relay.endpoint().split(":")[1]);
        try(DatagramSocket s=new DatagramSocket()) {
            s.setSoTimeout(3000);s.send(new DatagramPacket(query,query.length,InetAddress.getLoopbackAddress(),port));
            DatagramPacket answer=new DatagramPacket(new byte[1024],1024);s.receive(answer);
            return java.util.Arrays.copyOf(answer.getData(),answer.getLength());
        }
    }
    @Test public void rawQuestionsAndAnswersTravelUnchangedOnBothTransports() throws Exception {
        AtomicReference<byte[]> received=new AtomicReference<>();
        try(SystemDnsRelay relay=new SystemDnsRelay(q->{received.set(q);byte[] a=q.clone();a[2]=(byte)0x81;a[3]=(byte)0x80;return a;})) {
            for(int type:new int[]{1,28,5}) {
                byte[] q=query(type);byte[] result=udp(relay,q);assertArrayEquals(q,received.get());assertEquals(0,result[3]&15);
                int port=Integer.parseInt(relay.endpoint().split(":")[1]);
                try(Socket s=new Socket("127.0.0.1",port)) {
                    s.setSoTimeout(3000);DataOutputStream out=new DataOutputStream(s.getOutputStream());out.writeShort(q.length);out.write(q);out.flush();
                    DataInputStream in=new DataInputStream(s.getInputStream());byte[] answer=new byte[in.readUnsignedShort()];in.readFully(answer);
                    assertArrayEquals(result,answer);assertArrayEquals(q,received.get());
                }
            }
        }
    }
    @Test public void failedAndChangedUpstreamDoesNotReusePreviousAnswer() throws Exception {
        AtomicReference<Integer> upstream=new AtomicReference<>(1);
        try(SystemDnsRelay relay=new SystemDnsRelay(q->{ if(upstream.get()==0)throw new IOException("lost");byte[] a=q.clone();a[2]=(byte)0x81;a[3]=(byte)0x80;a[0]=0;a[1]=0;a[a.length-1]=upstream.get().byteValue();return a;})) {
            byte[] q=query(28);byte[] a=udp(relay,q);assertEquals(q[0],a[0]);assertEquals(q[1],a[1]);assertEquals(1,a[a.length-1]);
            upstream.set(0);byte[] failure=udp(relay,q);assertEquals(2,failure[3]&15);
            upstream.set(2);a=udp(relay,q);assertEquals(2,a[a.length-1]);
        }
    }
}
