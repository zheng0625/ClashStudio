use crate::{
    config,
    error::{Error, Result},
    runtime::Runtime,
    settings::Settings,
    util,
};
use serde_json::{json, Value};
use std::{
    collections::{HashMap, HashSet},
    sync::{
        atomic::{AtomicU64, AtomicUsize, Ordering},
        Arc, Mutex,
    },
    time::{Duration, Instant},
};
pub fn catalog(config: &Value) -> Value {
    let mut proxies = json!({});
    for proxy in config::array(&config["proxies"]) {
        let name = proxy["name"].as_str().unwrap_or("");
        proxies[name] = json!({"name":name,"type":proxy["type"]});
    }
    proxies["DIRECT"] = json!({"name":"DIRECT","type":"Direct"});
    proxies["REJECT"] = json!({"name":"REJECT","type":"Reject"});
    for group in config::array(&config["proxy-groups"]) {
        let name = group["name"].as_str().unwrap_or("");
        let kind = match group["type"].as_str().unwrap_or("select") {
            "select" => "Selector",
            "url-test" => "URLTest",
            "fallback" => "Fallback",
            "load-balance" => "LoadBalance",
            other => other,
        };
        let mut members = config::array(&group["proxies"]).to_vec();
        if config::truthy(&group["include-all"]) || config::truthy(&group["include-all-proxies"]) {
            members.extend(
                config::array(&config["proxies"])
                    .iter()
                    .map(|p| p["name"].clone()),
            );
        }
        let mut seen = HashSet::new();
        members.retain(|v| seen.insert(v.to_string()));
        proxies[name] = json!({"name":name,"type":kind,"all":members});
        if kind == "Selector" && !members.is_empty() {
            proxies[name]["now"] = members[0].clone();
        }
    }
    json!({"proxies":proxies,"has_providers":config::truthy(&config["proxy-providers"])})
}
pub fn dns_summary(config: &Value) -> Value {
    let dns = &config["dns"];
    if !dns.is_object() || !config::truthy(&dns["enable"]) {
        return json!({"status":"disabled","nameservers":[]});
    }
    let mut servers = Vec::new();
    for value in config::array(&dns["nameserver"]).iter().take(32) {
        let Some(raw) = value.as_str() else {
            continue;
        };
        let raw = raw.split(['#', '?']).next().unwrap_or("").trim();
        let display = if raw.contains("://") {
            let Ok(url) = url::Url::parse(raw) else {
                continue;
            };
            let Some(host) = url.host_str() else {
                continue;
            };
            let mut display = format!("{}://{}", url.scheme(), host);
            if let Some(port) = url.port() {
                display.push_str(&format!(":{port}"));
            }
            display
        } else {
            raw.rsplit('@')
                .next()
                .unwrap_or("")
                .split('/')
                .next()
                .unwrap_or("")
                .into()
        };
        let display = display.chars().take(256).collect::<String>();
        if !display.is_empty() && !servers.contains(&display) {
            servers.push(display);
        }
    }
    json!({"status":if servers.is_empty(){"unavailable"}else{"ok"},"nameservers":servers})
}
pub fn usage(raw: &Value) -> Value {
    let headers = if let Some(s) = raw.as_str() {
        serde_json::from_str(s).unwrap_or(Value::Null)
    } else {
        raw.clone()
    };
    let Some(raw) = headers
        .as_object()
        .and_then(|h| {
            h.iter()
                .find(|(k, _)| k.eq_ignore_ascii_case("subscription-userinfo"))
        })
        .and_then(|(_, v)| v.as_str())
    else {
        return Value::Null;
    };
    let mut values = HashMap::new();
    for part in raw.split(';') {
        if let Some((key, value)) = part.trim().split_once('=') {
            let key = key.to_lowercase();
            if !["upload", "download", "total", "expire"].contains(&key.as_str()) {
                continue;
            }
            let value = value.trim();
            if value.is_empty()
                || value.len() > 16
                || !value.bytes().all(|c| c.is_ascii_digit())
                || values.contains_key(&key)
            {
                return Value::Null;
            }
            values.insert(key, value.parse::<u64>().unwrap_or(u64::MAX));
        }
    }
    let (Some(upload), Some(download), Some(total)) = (
        values.get("upload"),
        values.get("download"),
        values.get("total"),
    ) else {
        return Value::Null;
    };
    let Some(used) = upload.checked_add(*download) else {
        return Value::Null;
    };
    if used.max(*total) > 9_007_199_254_740_991 {
        return Value::Null;
    }
    json!({"used":used,"total":if *total>0{Some(total)}else{None},"remaining":if *total>0{Some(total.saturating_sub(used))}else{None},"percent":if *total>0{Some((used as f64/ *total as f64*100.).min(100.))}else{None}})
}

pub struct Network {
    cache: Mutex<HashMap<String, (Instant, Value)>>,
    lock: Mutex<()>,
}
impl Default for Network {
    fn default() -> Self {
        Self {
            cache: Mutex::new(HashMap::new()),
            lock: Mutex::new(()),
        }
    }
}
impl Network {
    pub fn lookup(&self, runtime: &Runtime, route: &str, refresh: bool) -> Result<Value> {
        if !["system", "proxy"].contains(&route) {
            return Err(Error::invalid("检测路由无效"));
        }
        let _guard = self.lock.lock().unwrap();
        let identity = runtime.observe_identity()?;
        let key = format!("{route}:{identity}");
        if !refresh {
            if let Some((at, value)) = self.cache.lock().unwrap().get(&key) {
                if at.elapsed()
                    < Duration::from_secs(if value["status"] == "unavailable" {
                        10
                    } else {
                        60
                    })
                {
                    let mut value = value.clone();
                    value["cached"] = json!(true);
                    return Ok(value);
                }
            }
        }
        let active = runtime.active();
        let proxy = route == "proxy";
        if proxy && active.is_null() {
            return Err(Error::new(409, "请先启动本程序内核，再检测代理出口"));
        }
        let start = Instant::now();
        let mut result = json!({"status":"unavailable","ip":"","country":"","region":"","city":"","isp":"","asn":"","family":"","provider":"ippure.com","route":route,"country_code":"","is_residential":null,"is_broadcast":null,"route_label":if proxy{"本程序代理 · 按当前规则分流"}else{"系统路由 · 不使用应用代理设置"},"profile":if proxy{active["title"].as_str().unwrap_or("")}else{""},"checked_at":util::stamp(),"cached":false,"message":"IPPure 查询暂不可用，请稍后重试"});
        let query = (|| -> Result<Value> {
            let mut builder = reqwest::blocking::Client::builder()
                .no_proxy()
                .timeout(Duration::from_secs(8))
                .connect_timeout(Duration::from_secs(4))
                .user_agent(format!("ClashStudio/{}", crate::application_version()));
            if proxy {
                builder = builder.proxy(
                    reqwest::Proxy::http(format!("http://127.0.0.1:{}", active["mixed_port"]))
                        .map_err(|_| Error::invalid("代理端口无效"))?,
                );
            }
            let client = builder
                .build()
                .map_err(|_| Error::new(503, "网络客户端初始化失败"))?;
            use std::io::Read;
            let response = client
                .get("https://my.ippure.com/v1/info")
                .send()
                .and_then(reqwest::blocking::Response::error_for_status)
                .map_err(|_| Error::new(502, "IPPure 查询失败"))?;
            let mut bytes = Vec::new();
            response.take(32769).read_to_end(&mut bytes)?;
            if bytes.len() > 32768 {
                return Err(Error::new(502, "IPPure 响应过大"));
            }
            Ok(serde_json::from_slice(&bytes)?)
        })();
        if let Ok(value) = query {
            if let Some(ip) = value["ip"]
                .as_str()
                .and_then(|v| v.parse::<std::net::IpAddr>().ok())
            {
                let mut complete = false;
                for key in ["country", "region", "city"] {
                    let s = value[key]
                        .as_str()
                        .unwrap_or("")
                        .chars()
                        .take(100)
                        .collect::<String>();
                    complete |= !s.is_empty();
                    result[key] = json!(s);
                }
                let residential = value["isResidential"].as_bool();
                let broadcast = value["isBroadcast"].as_bool();
                complete &= residential.is_some() && broadcast.is_some();
                result["status"] = json!(if complete { "ok" } else { "partial" });
                result["ip"] = json!(ip.to_string());
                result["family"] = json!(if ip.is_ipv6() { "IPv6" } else { "IPv4" });
                result["is_residential"] = json!(residential);
                result["is_broadcast"] = json!(broadcast);
                result["country_code"] = json!(value["countryCode"]
                    .as_str()
                    .unwrap_or("")
                    .chars()
                    .take(2)
                    .collect::<String>());
                result["isp"] = json!(value["asOrganization"]
                    .as_str()
                    .unwrap_or("")
                    .chars()
                    .take(160)
                    .collect::<String>());
                result["asn"] =
                    json!(value["asn"].as_str().map(str::to_owned).unwrap_or_else(|| {
                        if value["asn"].is_number() {
                            value["asn"].to_string()
                        } else {
                            String::new()
                        }
                    }));
                result["message"] = json!(if complete {
                    ""
                } else {
                    "IPPure 未返回部分地址或属性信息"
                });
            }
        }
        if runtime.observe_identity()? != identity {
            return Err(Error::new(409, "检测期间出口发生变化，请重新检测"));
        }
        result["elapsed_ms"] = json!(start.elapsed().as_millis() as u64);
        result["egress_version"] = identity[3].clone();
        let mut cache = self.cache.lock().unwrap();
        if cache.len() >= 8 {
            cache.clear();
        }
        cache.insert(key, (Instant::now(), result.clone()));
        Ok(result)
    }
}

struct ProbeState {
    core: Option<Arc<Runtime>>,
    fingerprint: String,
    touched: Instant,
}
pub struct Probe {
    main: Arc<Runtime>,
    state: Mutex<ProbeState>,
    pending: Mutex<Option<Arc<Runtime>>>,
    pub epoch: AtomicU64,
    pub slots: AtomicUsize,
    names: Mutex<HashSet<String>>,
}
pub struct ProbeSlot<'a> { probe: &'a Probe, key: String }
impl Drop for ProbeSlot<'_> {
    fn drop(&mut self) {
        self.probe.names.lock().unwrap().remove(&self.key);
        self.probe.slots.fetch_sub(1, Ordering::SeqCst);
    }
}
impl Probe {
    /// Claim a slot before preparing or composing an on-demand core.
    pub fn claim(&self, key: String, ticket: u64) -> Result<ProbeSlot<'_>> {
        self.check(ticket)?;
        let mut names = self.names.lock().unwrap();
        if names.contains(&key) { return Err(Error::new(429, "该节点已在测速，请稍后重试")); }
        if self.slots.fetch_add(1, Ordering::SeqCst) >= 16 {
            self.slots.fetch_sub(1, Ordering::SeqCst);
            return Err(Error::new(429, "已有 16 个节点正在测速，请稍后重试"));
        }
        names.insert(key.clone());
        Ok(ProbeSlot { probe: self, key })
    }
    pub fn new(main: Arc<Runtime>) -> Self {
        Self {
            main,
            state: Mutex::new(ProbeState {
                core: None,
                fingerprint: String::new(),
                touched: Instant::now(),
            }),
            pending: Mutex::new(None),
            epoch: AtomicU64::new(0),
            slots: AtomicUsize::new(0),
            names: Mutex::new(HashSet::new()),
        }
    }
    pub fn cancel(&self) {
        self.epoch.fetch_add(1, Ordering::SeqCst);
        if let Some(core) = self.pending.lock().unwrap().as_ref() {
            core.cancel();
        }
        if let Ok(state) = self.state.try_lock() {
            if let Some(core) = &state.core {
                core.cancel();
            }
        }
    }
    pub fn check(&self, ticket: u64) -> Result<()> {
        if self.epoch.load(Ordering::SeqCst) != ticket {
            Err(Error::fields(
                409,
                json!({"code":"OPERATION_CANCELLED","message":"测速已停止，请重新发起测速"}),
            ))
        } else {
            Ok(())
        }
    }
    pub fn stop(&self) {
        self.cancel();
        let mut state = self.state.lock().unwrap();
        if let Some(core) = state.core.take() {
            core.cleanup();
        }
        state.fingerprint.clear();
    }
    pub fn idle(&self) {
        if self.slots.load(Ordering::SeqCst) == 0 {
            if let Ok(mut state) = self.state.try_lock() {
                if state.touched.elapsed() > Duration::from_secs(120) {
                    if let Some(core) = state.core.take() {
                        core.cleanup();
                    }
                    state.fingerprint.clear();
                }
            }
        }
    }
    pub fn ensure(&self, config: &Value, ticket: u64) -> Result<Arc<Runtime>> {
        let fingerprint = util::hash(config.to_string());
        let mut state = self.state.lock().unwrap();
        self.check(ticket)?;
        state.touched = Instant::now();
        if state.fingerprint == fingerprint {
            if let Some(core) = state.core.as_ref().filter(|c| c.alive()) {
                return Ok(core.clone());
            }
        }
        if let Some(core) = state.core.take() {
            core.cleanup();
        }
        let core = Runtime::with_launcher(
            &self.main.root,
            &self.main.data.join("probe/data"),
            &self.main.executable,
        )?;
        let preferences = self.main.settings();
        *core.preferences.lock().unwrap() = Settings {
            ipv6: preferences.ipv6,
            ipv6_auto: preferences.ipv6_auto,
            dns_override: preferences.dns_override,
            ..Settings::default()
        };
        let mut selected = json!({"rules":["MATCH,DIRECT"]});
        for key in ["proxies", "proxy-groups", "proxy-providers", "ipv6"] {
            if let Some(value) = config.get(key) {
                selected[key] = value.clone();
            }
        }
        let mut dns = json!({});
        for key in [
            "nameserver",
            "default-nameserver",
            "proxy-server-nameserver",
            "direct-nameserver",
            "ipv6",
        ] {
            if let Some(value) = config["dns"].get(key) {
                dns[key] = value.clone();
            }
        }
        selected["dns"] = dns;
        if let Some(providers) = selected
            .get_mut("proxy-providers")
            .and_then(Value::as_object_mut)
        {
            for provider in providers.values_mut() {
                provider["health-check"] = json!({"enable":false});
                if provider["type"] == "http" {
                    provider["path"] = json!(core.directory.join("providers").join(format!(
                        "{}.yaml",
                        util::hash(provider["url"].as_str().unwrap_or(""))
                    )));
                }
            }
        }
        if let Some(groups) = selected
            .get_mut("proxy-groups")
            .and_then(Value::as_array_mut)
        {
            for group in groups {
                if ["url-test", "fallback", "load-balance"]
                    .contains(&group["type"].as_str().unwrap_or(""))
                {
                    group["type"] = json!("select");
                }
            }
        }
        // Publish the pending core so cancellation can invalidate validation/startup.
        *self.pending.lock().unwrap() = Some(core.clone());
        let epoch = core.cancel.load(Ordering::SeqCst);
        let port = util::free_mixed_port()?;
        let result = core.apply(
            json!({"config":selected,"errors":[],"workspace_revision":1}),
            json!({"id":"isolated-probe","title":"独立节点测速","enabled":true,"revision":1}),
            port,
            false,
            "mixed",
            None,
            epoch,
            "probe",
            || self.check(ticket),
        );
        *self.pending.lock().unwrap() = None;
        if let Err(e) = result.and_then(|_| self.check(ticket)) {
            core.cleanup();
            state.core = None;
            return Err(e);
        }
        state.core = Some(core.clone());
        state.fingerprint = fingerprint;
        Ok(core)
    }
    pub fn read_catalog(&self, config: &Value) -> Value {
        let published = catalog(config);
        let state = self.state.lock().unwrap();
        if state.fingerprint == util::hash(config.to_string()) {
            if let Some(core) = &state.core {
                if let Ok(mut live) = core.request("GET", "/proxies", None, Duration::from_secs(8))
                {
                    if let Some(proxies) = live["proxies"].as_object_mut() {
                        for (name, value) in proxies {
                            if published["proxies"][name].get("all").is_some() {
                                value["type"] = published["proxies"][name]["type"].clone();
                            }
                        }
                    }
                    let mut result = json!({"has_providers":published["has_providers"]});
                    result["proxies"] = live.get_mut("proxies").map(Value::take).unwrap_or(Value::Null);
                    return result;
                }
            }
        }
        published
    }
    pub fn measure(
        &self,
        runtime: &Runtime,
        name: &str,
        endpoint: &str,
        timeout: u64,
        ticket: u64,
    ) -> Result<Value> {
        self.check(ticket)?;
        let url = match endpoint {
            "cloudflare" => "https://cp.cloudflare.com/generate_204",
            "gstatic" => "https://www.gstatic.com/generate_204",
            _ => return Err(Error::invalid("测速地址无效")),
        };
        if !(1000..=10000).contains(&timeout) {
            return Err(Error::invalid("测速超时参数无效"));
        }
        let pid = runtime.pid();
        let proxies = runtime.request("GET", "/proxies", None, Duration::from_secs(8))?;
        let node = &proxies["proxies"][name];
        if node.is_null() {
            return Err(Error::new(404, "节点已不在运行配置中"));
        }
        if node.get("all").is_some()
            || ["direct", "reject", "rejectdrop", "pass", "dns"]
                .contains(&node["type"].as_str().unwrap_or("").to_lowercase().as_str())
        {
            return Err(Error::invalid("请选择实际代理节点测速"));
        }
        let query = url::form_urlencoded::Serializer::new(String::new())
            .append_pair("url", url)
            .append_pair("timeout", &timeout.to_string())
            .finish();
        let value = runtime.request(
            "GET",
            &format!("/proxies/{}/delay?{query}", util::segment(name)),
            None,
            Duration::from_millis(timeout + 2000),
        );
        self.check(ticket)?;
        if runtime.pid() != pid || !runtime.alive() {
            return Err(Error::new(409, "测速期间内核已停止或重启"));
        }
        let delay = value
            .ok()
            .and_then(|v| v["delay"].as_f64())
            .filter(|n| *n >= 0.);
        Ok(
            json!({"name":name,"endpoint":endpoint,"timeout_ms":timeout,"status":if delay.is_some(){"ok"}else{"unreachable"},"delay_ms":delay.map(|n|n.round()as u64),"checked_at":util::stamp()}),
        )
    }
}

pub fn lan_addresses() -> Vec<String> {
    let mut addresses = Vec::new();
    let system = sysinfo::Networks::new_with_refreshed_list();
    for (name, network) in &system {
        if name == "ClashStudio" { continue; }
        for ip in network.ip_networks() {
            match ip.addr {
                std::net::IpAddr::V4(ip) if ip.is_private() => addresses.push(ip.to_string()),
                std::net::IpAddr::V6(ip) if !ip.is_loopback() && !ip.is_unspecified()
                    && !ip.is_unicast_link_local() && !ip.is_multicast()
                    && ip.to_ipv4_mapped().is_none() =>
                    addresses.push(ip.to_string()),
                _ => {}
            }
        }
    }
    addresses.sort();
    addresses.dedup();
    addresses
}

pub fn lan_peer_allowed(peer: std::net::IpAddr) -> bool {
    match peer {
        std::net::IpAddr::V4(ip) => ip.is_private() || ip.is_loopback(),
        std::net::IpAddr::V6(ip) => {
            if let Some(v4) = ip.to_ipv4_mapped() {
                return v4.is_private() || v4.is_loopback();
            }
            if ip.is_loopback() { return true; }
            if ip.is_multicast() || ip.is_unspecified() { return false; }
            let system = sysinfo::Networks::new_with_refreshed_list();
            system.iter().filter(|(name, _)| name.as_str() != "ClashStudio").any(|(_, network)| {
                network.ip_networks().iter().any(|addr| {
                    let std::net::IpAddr::V6(local) = addr.addr else { return false; };
                    !local.is_loopback() && (64..=128).contains(&addr.prefix)
                        && ipnet::Ipv6Net::new(local, addr.prefix).is_ok_and(|prefix| prefix.contains(&ip))
                })
            })
        }
    }
}
pub fn network_addresses() -> Vec<String> {
    let mut addresses = Vec::new();
    let networks = sysinfo::Networks::new_with_refreshed_list();
    for (_, network) in &networks {
        for ip in network.ip_networks() {
            if !ip.addr.is_loopback() && !ip.addr.is_unspecified() {
                let excluded = match ip.addr {
                    std::net::IpAddr::V4(v) => {
                        v.is_link_local() || (u32::from(v) & 0xfffe0000) == 0xc6120000
                    }
                    std::net::IpAddr::V6(v) => v.is_unicast_link_local(),
                };
                if !excluded {
                    addresses.push(ip.addr.to_string());
                }
            }
        }
    }
    addresses.sort();
    addresses.dedup();
    addresses
}

/// Read-only observation on explicit diagnostics request, never on the status polling path.
pub fn route_diagnostics() -> Value {
    #[cfg(windows)]
    {
        let script = r#"$ErrorActionPreference='Stop'; [Console]::OutputEncoding=[Text.UTF8Encoding]::new($false); $routes=@(Get-NetRoute | Where-Object {$_.DestinationPrefix -in '0.0.0.0/0','::/0','0.0.0.0/1','128.0.0.0/1','::/1','8000::/1' -or $_.InterfaceAlias -eq 'ClashStudio'} | Select-Object InterfaceAlias,AddressFamily,DestinationPrefix,RouteMetric); $dns=@(Get-DnsClientServerAddress | Select-Object InterfaceAlias,AddressFamily,ServerAddresses); @{routes=$routes;dns=$dns} | ConvertTo-Json -Compress -Depth 5"#;
        let result = util::output(util::command("powershell.exe").args(["-NoProfile","-NonInteractive","-Command",script]),Duration::from_secs(5));
        if let Ok(output) = result {
            if output.status.success() {
                if let Ok(value) = serde_json::from_slice::<Value>(&output.stdout) {
                    return json!({"status":"observed","routes":value["routes"],"dns":value["dns"]});
                }
            }
        }
        return json!({"status":"unknown"});
    }
    #[cfg(not(windows))]
    {
        let v4 = std::fs::read_to_string("/proc/net/route").ok();
        let v6 = std::fs::read_to_string("/proc/net/ipv6_route").ok();
        let dns = std::fs::read_to_string("/etc/resolv.conf").ok();
        json!({"status":if v4.is_some()||v6.is_some(){"observed"}else{"unknown"},
            "routes_v4":v4.map(|text|text.lines().filter(|line|line.contains("00000000")||line.contains("ClashStudio")).collect::<Vec<_>>().join("\n")),
            "routes_v6":v6.map(|text|text.lines().filter(|line|line.starts_with("00000000000000000000000000000000 00")||line.contains("ClashStudio")).collect::<Vec<_>>().join("\n")),
            "resolver":dns.map(|text|text.lines().filter(|line|line.starts_with("nameserver ")).collect::<Vec<_>>().join("\n"))})
    }
}
