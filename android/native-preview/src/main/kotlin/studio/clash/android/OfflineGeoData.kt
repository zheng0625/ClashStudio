package studio.clash.android

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import org.json.JSONObject

// Called on IO workers only. The same Mihomo home is shared by VPN and delay probes.
internal class OfflineGeoData(private val home:File, private val open:(String)->InputStream) {
    private val names=mapOf(
        "Country.mmdb" to "Country.mmdb", "ASN.mmdb" to "ASN.mmdb",
        "geoip.dat" to "GeoIP.dat", "geosite.dat" to "GeoSite.dat"
    )
    private val manifest by lazy {
        JSONObject(open("source.json").bufferedReader().use { it.readText() })
            .getJSONArray("files").objects().associateBy { it.getString("name") }
    }

    private companion object { val lock=Any() }
    private val hashes get()=File(home,"verified.json")
    private fun hash(file:File):String{
        val md=MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer=ByteArray(65536)
            while(true){
                val n=input.read(buffer)
                if(n<0)break
                md.update(buffer,0,n)
            }
        }
        return md.digest().joinToString(""){"%02x".format(it)}
    }
    fun verify():Map<String,Boolean> = synchronized(lock){
        val recorded=runCatching{JSONObject(hashes.readText())}.getOrNull()
        names.mapValues{(asset,name)->
            val file=File(home,name)
            file.isFile && hash(file)==(recorded?.optString(name)?:manifest.getValue(asset).getString("sha256"))
        }
    }
    private fun download(url:String,file:File,max:Long){
        val connection=java.net.URL(url).openConnection() as javax.net.ssl.HttpsURLConnection
        try{
            connection.connectTimeout=10000
            connection.readTimeout=20000
            connection.instanceFollowRedirects=false
            check(connection.responseCode==200){"更新源暂不可用"}
            connection.inputStream.use{input->file.outputStream().buffered().use{out->
                val buffer=ByteArray(65536)
                var total=0L
                while(true){
                    val n=input.read(buffer)
                    if(n<0)break
                    total+=n
                    check(total<=max){"地理数据体积异常"}
                    out.write(buffer,0,n)
                }
            }}
        }finally{connection.disconnect()}
    }
    private val rollback get()=File(home,".geo-rollback")
    private fun recover(){
        if(!rollback.exists())return
        if(File(rollback,"pending").exists()){
            for(name in names.values+hashes.name){
                val old=File(rollback,name)
                if(old.exists())old.copyTo(File(home,name),overwrite=true)
                else Files.deleteIfExists(File(home,name).toPath())
            }
            Files.delete(File(rollback,"pending").toPath())
        }
        check(rollback.deleteRecursively())
    }
    fun refresh(remote:Boolean)=synchronized(lock){
        home.mkdirs()
        recover()
        val stage=Files.createTempDirectory(home.toPath(),"geo-update").toFile()
        try{
            val verified=JSONObject()
            for((asset,name) in names){
                val entry=manifest.getValue(asset)
                val output=File(stage,name)
                val digest=if(remote){
                    val url=entry.getString("url")
                    val sidecar=File(stage,"checksum")
                    download(url+".sha256sum",sidecar,16384)
                    download(url,output,67108864)
                    sidecar.readText().trim().take(64).lowercase()
                }else{
                    open(asset).use{source->output.outputStream().use{source.copyTo(it)}}
                    entry.getString("sha256")
                }
                check(output.length()>0 && hash(output)==digest){"地理数据校验失败，保留原文件"}
                verified.put(name,digest)
            }
            File(stage,hashes.name).writeText(verified.toString())
            check(rollback.mkdir())
            val files=names.values+hashes.name
            for(name in files)File(home,name).takeIf{it.exists()}?.copyTo(File(rollback,name))
            val marker=File(rollback,"pending")
            check(marker.createNewFile())
            try{
                for(name in files)Files.move(File(stage,name).toPath(),File(home,name).toPath(),
                    StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                Files.delete(marker.toPath())
            }finally{recover()}
        }finally{stage.deleteRecursively()}
    }
    fun prepare()=synchronized(lock) {
        recover()
        try {
            for((asset,name) in names) {
                val dest=File(home,name)
                if(dest.length()>0 || File(home,asset).length()>0)continue
                Files.createDirectories(home.toPath())
                val tmp=Files.createTempFile(home.toPath(),"geo-",".tmp")
                try {
                    val expected=manifest.getValue(asset)
                    val hash=MessageDigest.getInstance("SHA-256")
                    val length=DigestInputStream(open(asset),hash).use { input ->
                        Files.newOutputStream(tmp).buffered().use { output -> input.copyTo(output,65536) }
                    }
                    val actual=hash.digest().joinToString("") { "%02x".format(it) }
                    check(length==expected.getLong("bytes") && actual==expected.getString("sha256"))
                    if(dest.length()==0L) Files.move(tmp,dest.toPath(),StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING)
                } finally { Files.deleteIfExists(tmp) }
            }
        } catch(e:Exception) {
            throw IllegalStateException("离线地理数据准备失败，请检查存储空间或重新安装完整安装包",e)
        }
    }
}
