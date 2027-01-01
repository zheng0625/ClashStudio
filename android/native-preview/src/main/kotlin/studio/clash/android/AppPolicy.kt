package studio.clash.android

import android.content.Context
import android.net.VpnService
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal const val PACKAGE_RULE="PROCESS-NAME"
internal enum class AppMode { ALL, EXCLUDE, INCLUDE }
internal data class AppPolicy(val mode:AppMode=AppMode.ALL, val exclude:Set<String> = emptySet(),
                              val include:Set<String> = emptySet()) {
    val selected get()=when(mode){AppMode.ALL->emptySet();AppMode.EXCLUDE->exclude;AppMode.INCLUDE->include}
    val summary get()=when(mode){
        AppMode.ALL->"全部应用"
        AppMode.INCLUDE->"仅允许 ${include.size} 项"
        AppMode.EXCLUDE->"排除 ${exclude.size} 项"
    }
    fun admits(pkg:String)=mode==AppMode.ALL || (pkg in selected)==(mode==AppMode.INCLUDE)
    fun withSelection(names:Set<String>)=if(mode==AppMode.INCLUDE)copy(include=names) else copy(exclude=names)
    fun admit(names:Set<String>)=when(mode){
        AppMode.ALL->this
        AppMode.EXCLUDE->copy(exclude=exclude-names)
        AppMode.INCLUDE->copy(include=include+names)
    }
    fun encode()=obj("mode" to mode.name,"exclude" to JSONArray(exclude.sorted()),"include" to JSONArray(include.sorted()))
    fun validate(){
        check(mode!=AppMode.INCLUDE || include.isNotEmpty()){"请至少允许一个应用"}
        check((exclude+include).all{it.length<=255 && it.matches(packagePattern)}){"无效的应用包名"}
    }
    companion object {
        private val packagePattern=Regex("[A-Za-z0-9_]+(?:[.][A-Za-z0-9_]+)*")
        fun decode(json:JSONObject)=AppPolicy(AppMode.valueOf(json.getString("mode")),
            json.getJSONArray("exclude").strings().toSet(),json.getJSONArray("include").strings().toSet()).also{it.validate()}
    }
}
internal fun Context.policyFile()=File(noBackupFilesDir,"vpn-apps.json")
internal fun Context.readPolicy()=policyFile().let{if(it.exists())AppPolicy.decode(JSONObject(it.readText())) else AppPolicy()}
internal fun Context.installPolicy(policy:AppPolicy,builder:VpnService.Builder?=null){
    policy.validate()
    for(pkg in policy.selected){
        check(pkg!=packageName){"请移除 Clash Studio 本身"}
        try {
            if(builder==null)packageManager.getApplicationInfo(pkg,0)
            else if(policy.mode==AppMode.INCLUDE)builder.addAllowedApplication(pkg)
            else builder.addDisallowedApplication(pkg)
        }catch(_:android.content.pm.PackageManager.NameNotFoundException){
            error("所选应用已卸载或不可见，请取消选择后再试 · $pkg")
        }
    }
}

internal fun RouteModule.packages()=rules.filter{it.kind==PACKAGE_RULE}.map{it.value}.toSet()
internal fun bindApps(modules:List<RouteModule>,index:Int,packages:Set<String>):List<RouteModule>{
    require(index in modules.indices)
    return modules.mapIndexed { i,m ->
        val retained=m.rules.filter{it.kind!=PACKAGE_RULE || (it.value in packages)==(index==i)}
        val added=if(i==index)(packages-m.packages()).sorted().map{Match(PACKAGE_RULE,it)} else emptyList()
        m.copy(rules=retained+added)
    }
}
internal data class Prediction(val result:String,val reason:String,val index:Int?=null)
internal fun predict(ws:Workspace,mode:String,pkg:String,host:String):Prediction{
    if(!ws.policy.admits(pkg))return Prediction("绕过 VPN","不经过内核，系统可能限制直连")
    if(mode!="rule")return if(mode=="direct")Prediction("直连","直连模式") else Prediction("全局策略","不检查模块规则")
    val domain=java.net.IDN.toASCII(host.trim().trimEnd('.'),java.net.IDN.USE_STD3_ASCII_RULES).lowercase()
    ws.modules.forEachIndexed { i,m ->
        if(m.enabled) for(r in m.rules)if(r.enabled){
            val hit=when(r.kind){
                PACKAGE_RULE->pkg==r.value
                "DOMAIN","DOMAIN-SUFFIX"->{
                    val value=java.net.IDN.toASCII(r.value.trim()).lowercase()
                    domain==value || (r.kind=="DOMAIN-SUFFIX" && domain.endsWith("."+value))
                }
                else->false
            }
            if(hit)return Prediction(m.target,"${m.title} · ${r.value}",i)
        }
    }
    return Prediction("交给订阅规则","没有命中已启用的包名或域名规则")
}

internal data class PolicyBackup(val modules:List<RouteModule>,val policy:AppPolicy){
    fun encode()=obj("format" to "clash-studio-apps-v1","modules" to ModuleCodec.encode(modules),"apps" to policy.encode())
    companion object {
        fun decode(doc:JSONObject):PolicyBackup{
            check(doc.getString("format")=="clash-studio-apps-v1"){"不支持的备份格式"}
            val modules=ModuleCodec.decode(doc.getJSONArray("modules").toString())
            check(modules.all{it.symbol in 0..7 && it.hue in 0..4 && it.title.isNotBlank()}){"模块信息无效"}
            return PolicyBackup(modules,AppPolicy.decode(doc.getJSONObject("apps")))
        }
    }
}
