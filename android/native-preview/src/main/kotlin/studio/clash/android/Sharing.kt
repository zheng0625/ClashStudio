package studio.clash.android

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface

internal fun disableSharing()=obj("allow_lan" to false,"lan_auth" to false,
    "lan_username" to "","lan_password" to "")

@Composable internal fun LocalEndpoints(port:Int) {
    val addresses by produceState<List<String>>(emptyList(),port) {
        value=withContext(Dispatchers.IO){
            runCatching {
                NetworkInterface.getNetworkInterfaces().toList()
                    .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !it.name.startsWith("tun") }
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }
                    .map { "${it.hostAddress}:$port" }.distinct()
            }.getOrDefault(emptyList())
        }
    }
    Hint("局域网 IP 与端口 · "+addresses.joinToString(" / ").ifBlank { "未检测到私有 IPv4 地址" })
}

@Composable internal fun SharingSheet(m:StudioModel,s:JSONObject,close:()->Unit){
    val context=LocalContext.current
    var user by remember {mutableStateOf(s.optString("lan_username").ifEmpty{"studio"})}
    var password by remember {mutableStateOf("")}
    var denied by remember {mutableStateOf(false)}
    fun enable(){
        if(!PreviewNetwork.validCredentials(user,password))return
        m.saveSettings(obj("allow_lan" to true,"lan_auth" to true,"lan_username" to user,"lan_password" to password))
        close()
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){
        if(it)enable() else denied=true
    }
    Sheet("局域网共享",close){
        LocalEndpoints(s.getInt("mixed_port"))
        Hint("仅在可信网络使用。其他设备可用此账号连接手机的 HTTP 或 SOCKS 混合代理。请勿复用重要密码。")
        OutlinedTextField(user,{user=it.take(64)},Modifier.fillMaxWidth(),singleLine=true,label={Text("用户名 · 字母、数字、下划线或短横线")})
        OutlinedTextField(password,{password=it.take(64)},Modifier.fillMaxWidth(),singleLine=true,
            visualTransformation=PasswordVisualTransformation(),label={Text("密码 · 8–64 位可见 ASCII 字符，不含冒号")})
        if(denied)Hint("未获得本地网络权限，请在系统应用权限中允许。",colors.error)
        Button({
            if(Build.VERSION.SDK_INT>=37 && !context.canShare())permission.launch(LAN_PERMISSION)
            else enable()
        },enabled=PreviewNetwork.validCredentials(user,password)&&m.busy.isEmpty()){
            Text(if(s.optBoolean("allow_lan"))"更新共享账号" else "启用共享")
        }
    }
}
