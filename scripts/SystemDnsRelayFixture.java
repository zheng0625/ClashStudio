package studio.clash.android;
import java.net.*;
import java.util.Arrays;
public class SystemDnsRelayFixture {
    public static void main(String[] args) throws Exception {
        int port=Integer.parseInt(args[0]);
        try(SystemDnsRelay relay=new SystemDnsRelay(data->{
            try(DatagramSocket s=new DatagramSocket()){
                s.setSoTimeout(3000);
                s.send(new DatagramPacket(data,data.length,InetAddress.getByName("127.0.0.1"),port));
                DatagramPacket reply=new DatagramPacket(new byte[65507],65507);s.receive(reply);
                return Arrays.copyOf(reply.getData(),reply.getLength());
            }
        })){
            System.out.println(relay.endpoint());System.out.flush();
            System.in.read();
        }
    }
}
