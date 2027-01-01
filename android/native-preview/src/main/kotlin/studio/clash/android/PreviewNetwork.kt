package studio.clash.android

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

internal const val LAN_PERMISSION="android.permission.ACCESS_LOCAL_NETWORK"
internal fun Context.canShare() = Build.VERSION.SDK_INT<37 ||
    checkSelfPermission(LAN_PERMISSION)==PackageManager.PERMISSION_GRANTED

internal object PreviewNetwork {
    fun validCredentials(user:String,password:String) =
        user.matches(Regex("[A-Za-z0-9_-]{1,64}")) && password.length in 8..64 &&
            password.all { it in '!'..'~' && it!=':' }

    fun configure(config:JSONObject,settings:JSONObject,mode:String,permitted:Boolean):Boolean {
        check(mode in listOf("rule","global","direct")){"代理模式无效"}
        config.put("mode",mode)
        // Never import listener ACLs or authentication bypasses from a subscription.
        for(key in listOf("authentication","skip-auth-prefixes","lan-allowed-ips","lan-disallowed-ips"))
            config.remove(key)
        val share=settings.optBoolean("allow_lan")
        config.put("allow-lan",share).put("bind-address",if(share)"*" else "127.0.0.1")
        if(share){
            check(permitted){"请授权本地网络访问，或关闭局域网共享"}
            val user=settings.optString("lan_username")
            val password=settings.optString("lan_password")
            check(settings.optBoolean("lan_auth") && validCredentials(user,password)){"请设置局域网共享用户名和密码"}
            config.put("authentication",JSONArray().put("$user:$password"))
                .put("skip-auth-prefixes",JSONArray(listOf("127.0.0.1/32","::1/128")))
                .put("lan-allowed-ips",JSONArray(listOf("127.0.0.1/32","::1/128","10.0.0.0/8",
                    "172.16.0.0/12","192.168.0.0/16","fc00::/7")))
        }
        return settings.optBoolean("tun_strict_route")
    }
}

// Persisted edits are reverted before attempting recovery. A stop always supersedes recovery.
internal suspend fun reapplyChange(
    running:Boolean, stillCurrent:()->Boolean, restore:()->Unit,
    apply:suspend ()->Unit, recover:suspend ()->Unit
) {
    if(!running)return
    try {
        if(!stillCurrent())error("VPN 状态已变更")
        apply()
    } catch(failure:Exception){
        try { restore() }
        catch(e:Exception){throw IllegalStateException("应用失败，旧配置恢复失败，请检查配置后重试",e)}
        if(failure is kotlinx.coroutines.CancellationException)throw failure
        if(!stillCurrent())error("已取消重新应用，已还原配置")
        try { recover() }
        catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){throw IllegalStateException("已还原旧配置，VPN 未能恢复，请检查连接",e)}
        val reason=when(failure){
            is ProfileStore.Failure,is IllegalStateException -> failure.message.orEmpty().take(100)
            else -> "新配置应用失败"
        }
        throw IllegalStateException("已恢复原配置。$reason",failure)
    }
}
