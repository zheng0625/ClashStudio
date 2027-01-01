package studio.clash.android

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject

@Composable internal fun Settings(m:StudioModel,look:Appearance,peak:Float,route:Screen,probe:FrameProbe?){
    val s=m.work.settings
    val dns=s.optJSONObject("dns_override")?:JSONObject()
    var query by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf("")}
    var sharing by remember{ mutableStateOf(false) }
    var port by remember{mutableStateOf(false)}
    val detail=if(route.title=="连接详情")m.connection else null
    var editDns by remember { mutableStateOf(false) }
    fun match(text:String)=text.contains(query.trim(),ignoreCase=true)
    @Composable fun option(symbol:String,label:String,field:String,hint:String){
        Line(symbol,label,hint){
            Switch(s.optBoolean(field),{m.saveSettings(obj(field to it))})
        }
    }
    LazyColumn(verticalArrangement=gap,contentPadding=if(route.depth==0)bottomSpace else PaddingValues(bottom=30.dp)){
        if(BuildConfig.PREVIEW && probe!=null && route.title=="帧耗时检测")item{FramePanel(probe,look,peak)}
        else when(route.title){
            "连接详情"->Unit
            "操作记录"->{
                item{SummaryCard("history","本次会话","${m.history.size} 项操作","仅保留本次使用期间的记录。")}
                items(m.history){entry->Panel{Line("clock",entry)}}
                if(m.history.isNotEmpty())item{TextButton({m.history.clear()}){Text("清空记录")}}
            }
            "连接"->{
                item{SummaryCard("pulse","当前会话","${m.runtime.count} 个活跃连接","点开连接查看匹配路径，或添加到分流模块。")}
                if(m.runtime.links.isEmpty())item{Hint("暂无连接")}
                items(m.runtime.links){c->
                    val meta=c.optJSONObject("metadata")?:JSONObject()
                    Panel(click={m.connection=c;m.navigate(4,"连接详情")}){
                        Title(meta.text("host").ifEmpty{meta.text("destinationIP")},15)
                        Hint(meta.text("network")+" · "+c.optJSONArray("chains")?.optString(0).orEmpty())
                        Hint("↓ "+bytes(c.optLong("download"))+"    ↑ "+bytes(c.optLong("upload")))
                    }
                }
            }
            "代理与局域网"->item{
                SummaryCard("server","本机代理","127.0.0.1:"+s.optInt("mixed_port"),"HTTP 和 SOCKS 共用混合端口")
                Spacer(Modifier.height(12.dp))
                Segments(listOf("端口与共享","路由")){section->Panel{
                    if(section==0){
                    Line("server","混合代理端口",s.optInt("mixed_port").toString(),{port=true})
                    HorizontalDivider()
                    val shared=s.optBoolean("allow_lan")
                    Line("globe","局域网共享",if(shared)"已开启 · 需要用户名和密码" else "仅本机可用",{sharing=true}){
                        Switch(shared,{if(it)sharing=true else m.saveSettings(disableSharing())},enabled=m.busy.isEmpty())
                    }
                    if(shared)LocalEndpoints(s.getInt("mixed_port"))
                    Hint("运行中修改设置会自动重新连接，网络可能短暂中断。")
                    }else{
                    Hint("IPv6")
                    Options(listOf("自动","开启","关闭"),if(s.optBoolean("ipv6_auto"))"自动" else if(s.optBoolean("ipv6"))"开启" else "关闭"){
                        m.saveSettings(obj("ipv6_auto" to (it=="自动"),"ipv6" to (it!="关闭")))
                    }
                    Line("shield","DNS 设置",click={m.navigate(4,"DNS 设置")})
                    }
                }}
            }
            "DNS 设置"->item{
                val protect=s.optBoolean("dns_leak_prevention")
                val enabled=dns.optBoolean("enabled")
                val policy=when{protect->"防泄漏优先";enabled->dns.optString("mode");else->"跟随订阅"}
                SummaryCard("shield","解析策略",policy,when{
                    protect->"仅覆盖内核查询，优先于订阅与覆写设置。"
                    enabled->"使用自定义服务器解析域名。"
                    else->"使用当前订阅的解析配置。"
                })
                Spacer(Modifier.height(12.dp))
                Segments(listOf("域名解析","隧道与分流","解析路径")){section->
                when(section){
                0->Panel{
                    Line("globe","覆盖订阅 DNS","启用后使用自定义解析模式"){
                        Switch(dns.optBoolean("enabled"), { enable ->
                            if (enable) editDns = true
                            else m.saveSettings(obj("dns_override" to JSONObject(dns.toString()).put("enabled", false)))
                        })
                    }
                    if (dns.optBoolean("enabled")) Line("server", "解析服务器",
                        dns.optJSONArray("nameserver")?.strings()?.joinToString(" · ").orEmpty(), { editDns = true })
                    if(dns.optBoolean("enabled"))Options(listOf("fake-ip","redir-host"),dns.optString("mode")){
                        m.saveSettings(obj("dns_override" to JSONObject(dns.toString()).put("mode",it)))
                    }
                    HorizontalDivider()
                    option("shield","DNS 防泄漏","dns_leak_prevention","优先于订阅和覆写 DNS，仅处理内核查询。")
                }
                1->Panel{
                    if(android.os.Build.VERSION.SDK_INT>=33)
                        option("route","TUN 严格模式","tun_strict_route","将局域网和链路本地流量也交给 VPN 路由，可能影响投屏、局域网共享和无线调试。断线后不会阻止联网。")
                    else Line("route","TUN 严格模式","此系统版本默认包含局域网路由"){Tag("已包含")}
                    HorizontalDivider()
                    option("home","国内直连增强","cn_direct_enhanced","规则模式下，在兜底前追加中国大陆域名与 IP 直连规则。")
                }
                else->Panel{
                    Line("send","应用请求","由内核处理的域名查询")
                    Line("shield",policy,when{
                        protect->"主解析经代理使用加密 DNS"
                        enabled->dns.optJSONArray("nameserver")?.strings()?.joinToString(" · ").orEmpty()
                        else->m.work.profile?.text("title")?:"尚未选择订阅"
                    })
                    Line("route","路由匹配","解析结果交给当前路由策略")
                    HorizontalDivider()
                    Hint("配置优先级 · 防泄漏 → 自定义 DNS → 订阅 DNS")
                }
                }
                Hint("VPN 运行时保存会自动重新连接，网络可能短暂中断。")
                }
            }
            "外观与交互"->item{
                SummaryCard("paint","界面预览",listOf("冰川蓝","薄荷青","紫罗兰","玫瑰粉","琥珀橙")[look.tone]+if(look.dark)" · 深色" else " · 浅色","返回一级页面可查看 Dock")
                Spacer(Modifier.height(12.dp))
                Segments(listOf("颜色与导航","动态效果")){section->Panel{
                if(section==0){
                Title("主题色")
                Row{brandColors.forEachIndexed{i,c->IconButton({look.tone=i;look.persist()}){
                    Box(Modifier.size(28.dp).background(c,CircleShape),contentAlignment=Alignment.Center){if(i==look.tone)Symbol("check",Color.White)}
                }}}
                Line("shield","隐藏首页 IP","同时隐藏归属地"){Switch(m.masked,m::maskIp)}
                Line("moon","深色模式"){Switch(look.dark,{look.dark=it;look.persist()})}
                Hint("Dock 文字")
                val labels=listOf("始终显示","仅选中","隐藏")
                Options(labels,labels[look.labels]){look.labels=labels.indexOf(it);look.persist()}
                }else{
                Line("pulse","优先高刷新率",when {
                    peak==0f -> "当前分辨率未检测到高刷模式"
                    !look.highRefresh -> "跟随系统"
                    else -> "请求 "+java.lang.Math.round(peak)+" Hz，实际由系统调度"
                }){Switch(look.highRefresh,{look.highRefresh=it;look.persist()},enabled=peak>0f)}
                if(android.os.Build.VERSION.SDK_INT>=31)Line("dock","Dock 实时模糊","关闭时保留半透明底色，减少滚动和切页的绘制开销。"){
                    Switch(look.liveBlur,{look.liveBlur=it;look.persist()},enabled=probe?.running!=true)
                }
                Line("video","减少动效"){Switch(!look.animate,{look.animate=!it;look.persist()})}
                }
            }}}
            "关于"->item{Panel{
                Title(if(BuildConfig.PREVIEW)"Clash Studio · 原生预览" else "Clash Studio")
                Hint(BuildConfig.VERSION_NAME+" · ARM64")
                Hint("Kotlin / Jetpack Compose / Material 3")
                Hint("启动本应用的 VPN 将替换当前系统 VPN。")
                Hint(BuildConfig.APPLICATION_ID)
            }}
            else->{
                item{OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("搜索设置")},leadingIcon={Symbol("find")},shape=RoundedCornerShape(20.dp))}
                if(match("分应用代理 应用范围 连接 活跃连接 代理与局域网 共享 IP 地址 IPv6 端口 DNS 设置 防泄漏 严格模式 国内直连增强"))item{
                    Panel{
                        if(match("连接 活跃连接"))Line("pulse","连接","${m.runtime.count} 个活跃连接",{m.navigate(4,"连接")})
                        if(match("分应用代理 应用范围"))Line("dock","分应用代理",m.work.policy.summary,{m.navigate(4,"分应用代理")})
                        if(match("代理与局域网 共享 IP 地址 IPv6 端口"))Line("server","代理与局域网","端口 "+s.optInt("mixed_port"),{m.navigate(4,"代理与局域网")})
                        if(match("DNS 设置 防泄漏 严格模式 国内直连增强")){
                            val summary=listOfNotNull(if(s.optBoolean("dns_leak_prevention"))"防泄漏" else if(dns.optBoolean("enabled"))dns.optString("mode") else "跟随订阅",
                                if(s.optBoolean("tun_strict_route"))"严格路由" else null,
                                if(s.optBoolean("cn_direct_enhanced"))"国内增强" else null).joinToString(" · ")
                            Line("shield","DNS 设置",summary,{m.navigate(4,"DNS 设置")})
                        }
                    }
                }
                val maintenance=listOf("自动化" to "bolt","备份与迁移" to "folder","网络诊断" to "pulse","运行日志" to "history","地理数据" to "globe").filter{match(it.first)}
                if(maintenance.isNotEmpty())item{
                    Hint("运行与维护")
                    Panel{maintenance.forEach{(name,icon)->Line(icon,name,click={m.navigate(4,name)})}}
                }
                if(match("个性化 外观与交互 主题色 深色模式 Dock 动效 高刷 刷新率"))item{Panel{
                    Line("paint","外观与交互",if(look.dark)"深色" else "浅色",{m.navigate(4,"外观与交互")})
                }}
                if(BuildConfig.PREVIEW && probe!=null && match("帧耗时检测 帧率 卡顿 FPS"))item{Panel{Line("pulse","帧耗时检测",if(probe.running)"正在采样" else "15 秒本地采样",{m.navigate(4,"帧耗时检测")})}}
                if(match("操作记录"))item{Panel{Line("history","操作记录",click={m.navigate(4,"操作记录")})}}
                if(match("关于 Clash Studio"))item{Panel{Line("info","关于 Clash Studio",BuildConfig.VERSION_NAME,{m.navigate(4,"关于")})}}
            }
        }
    }
    detail?.let { connection ->
        val meta=connection.optJSONObject("metadata") ?: JSONObject()
        val host=meta.text("host").trim().trimEnd('.')
        val destination=meta.text("destinationIP")
        val rule=connectionMatch(host,destination)
        val modules=m.work.modules
        var selected by remember { mutableIntStateOf(-1) }
        val module=modules.getOrNull(selected)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=28.dp),verticalArrangement=gap){
            val chain=connection.optJSONArray("chains")?.strings().orEmpty()
            val proto=listOf(meta.text("network").uppercase(),meta.text("destinationPort")).filter{it.isNotBlank()}.joinToString(" · ")
            SummaryCard("globe",proto,host.ifEmpty{destination},chain.firstOrNull().orEmpty())
            Segments(listOf("连接信息","匹配路径")){section->Panel{
                if(section==0){
                    Line("globe","目标地址",destination.ifEmpty{host})
                    Line("pulse","传输流量","下载 "+bytes(connection.optLong("download"))+" · 上传 "+bytes(connection.optLong("upload")))
                    if(connection.text("start").isNotEmpty())Line("clock","开始时间",connection.text("start"))
                }else{
                    Line("route","代理链",chain.joinToString(" → ").ifEmpty{"暂无记录"})
                    Line("code","命中规则",connection.text("rule")+" "+connection.text("rulePayload"))
                    Line("folder","所属订阅",m.work.profile?.text("title").orEmpty())
                }
            }}
            if(rule!=null){
                Title("添加到分流模块",16)
                Hint(rule.kind+" · "+rule.value)
                if(modules.isEmpty()) {
                    Hint("此订阅暂无模块，请先在分流页创建。")
                    TextButton({m.navigate(3)}){Text("前往分流")}
                } else {
                    Options(modules.map{it.title},module?.title.orEmpty()){ title ->
                        selected=modules.indexOfFirst{it.title==title}
                    }
                    if(module!=null){
                        Hint("出口 · "+module.target+if(module.enabled)"" else "（模块已关闭）")
                        val duplicate=module.rules.any { it.kind==rule.kind && it.value.equals(rule.value,true) }
                        when {
                            duplicate -> Hint("此模块已有相同规则，请在模块详情查看。")
                            else -> Button({
                                m.saveModules(modules.toMutableList().apply {
                                    set(selected,module.copy(rules=module.rules+rule))
                                })
                                m.back()
                            },enabled=m.busy.isEmpty()){Text("保存到模块")}
                        }
                    }
                }
            }
        }
    }
    if(sharing) SharingSheet(m,s){sharing=false}
    if (editDns) Sheet("解析服务器", { editDns = false }) {
        fun current(key: String) = dns.optJSONArray(key)?.strings()?.joinToString("\n").orEmpty()
        var primary by remember { mutableStateOf(current("nameserver").ifEmpty {
            "https://223.5.5.5/dns-query\nhttps://1.1.1.1/dns-query"
        }) }
        var bootstrap by remember { mutableStateOf(current("bootstrap").ifEmpty { "223.5.5.5\n1.1.1.1" }) }
        Hint("每行一个地址。引导 DNS 用于解析主 DNS 的域名。")
        OutlinedTextField(primary, { primary = it }, Modifier.fillMaxWidth(), label = { Text("主 DNS") }, maxLines = 4)
        OutlinedTextField(bootstrap, { bootstrap = it }, Modifier.fillMaxWidth(), label = { Text("引导 DNS") }, maxLines = 4)
        Button({
            fun addresses(value: String) = org.json.JSONArray(value.lines().map { it.trim() }.filter { it.isNotEmpty() })
            val updated = JSONObject(dns.toString()).put("enabled", true)
                .put("nameserver", addresses(primary)).put("bootstrap", addresses(bootstrap))
            m.saveSettings(obj("dns_override" to updated))
            editDns = false
        }, enabled = primary.isNotBlank() && bootstrap.isNotBlank()) { Text("保存并启用") }
    }
    if(port)Sheet("混合代理端口",{port=false}){
        var value by remember{mutableStateOf(s.optInt("mixed_port").toString())}
        OutlinedTextField(value,{value=it.take(5)},label={Text("1024 – 65535")},singleLine=true)
        Button({m.saveSettings(obj("mixed_port" to value.toInt()));port=false},enabled=(value.toIntOrNull()?:0) in 1024..65535){Text("保存")}
    }
}

internal fun connectionMatch(host:String,ip:String):Match? {
    val value=host.ifBlank { ip }.trim().trimEnd('.')
    return when {
        value.isEmpty() -> null
        ':' in value -> Match("IP-CIDR6",value.removeSurrounding("[","]")+"/128")
        value.all { it.isDigit() || it=='.' } -> Match("IP-CIDR","$value/32")
        else -> Match("DOMAIN",value.lowercase())
    }
}
