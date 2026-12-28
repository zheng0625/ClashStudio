package studio.clash.android;
import android.content.Context;
import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
final class CnDirectSeed {
    static void install(Context ctx,File home)throws IOException {
        Path dir=home.toPath().resolve("studio-cn");Files.createDirectories(dir);
        for(String key:new String[]{"geosite","geoip"}){
            String name=key+".mrs";byte[] data;
            try(InputStream in=ctx.getAssets().open("cn-direct/"+name);ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[8192];for(int n;(n=in.read(buf))!=-1;)out.write(buf,0,n);data=out.toByteArray();
            }
            Path dest=dir.resolve(name);if(Files.exists(dest)&&Files.size(dest)==data.length&&Arrays.equals(data,Files.readAllBytes(dest)))continue;
            Path tmp=Files.createTempFile(dir,key,".tmp");try{Files.write(tmp,data);Files.move(tmp,dest,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(tmp);}
        }
    }
}
