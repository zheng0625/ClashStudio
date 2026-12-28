use crate::{
    error::{Error, Result},
    util,
};
use serde_json::{json, Value};
use std::path::Path;
const FILES: [(&str, &[u8]); 2] = [
    (
        "geosite",
        include_bytes!("../../../android/app/src/main/assets/cn-direct/geosite.mrs"),
    ),
    (
        "geoip",
        include_bytes!("../../../android/app/src/main/assets/cn-direct/geoip.mrs"),
    ),
];
pub fn seed(home: &Path) -> Result<()> {
    let dir = home.join("studio-cn");
    std::fs::create_dir_all(&dir)?;
    for (name, data) in FILES {
        let p = dir.join(format!("{name}.mrs"));
        if std::fs::read(&p).ok().as_deref() != Some(data) {
            util::atomic(&p, data)?;
        }
    }
    Ok(())
}
fn uses_system(v: &Value) -> bool {
    match v {
        Value::String(s) => {
            s.eq_ignore_ascii_case("system") || s.to_ascii_lowercase().starts_with("system://")
        }
        Value::Array(a) => a.iter().any(uses_system),
        Value::Object(m) => m.values().any(uses_system),
        _ => false,
    }
}
pub fn apply(config: &mut Value, dns: &mut Value, manage_dns: bool) -> Result<()> {
    let Some(rules) = config["rules"].as_array() else {
        return Ok(());
    };
    let at = rules
        .iter()
        .position(|v| {
            v.as_str().is_some_and(|r| {
                matches!(
                    r.split(',')
                        .next()
                        .unwrap_or("")
                        .trim()
                        .to_ascii_uppercase()
                        .as_str(),
                    "MATCH" | "FINAL"
                )
            })
        })
        .unwrap_or(rules.len());
    if config["rule-providers"].is_null() {
        config["rule-providers"] = json!({})
    }
    let p = config["rule-providers"]
        .as_object_mut()
        .ok_or_else(|| Error::invalid("invalid rule-providers"))?;
    let mut added = vec![];
    for (key, behavior) in [("geosite", "domain"), ("geoip", "ipcidr")] {
        let mut name = format!("ClashStudio-CN-{key}");
        while p.contains_key(&name) {
            name.push('_');
        }
        p.insert(name.clone(),json!({"type":"file","behavior":behavior,"format":"mrs","path":format!("studio-cn/{key}.mrs")}));
        added.push(json!(format!("RULE-SET,{name},DIRECT")));
    }
    config["rules"]
        .as_array_mut()
        .unwrap()
        .splice(at..at, added);
    // Add post-route DNS only for profiles that already trust the physical network resolver.
    if manage_dns
        && dns.get("direct-nameserver").is_none()
        && dns.get("direct-nameserver-follow-policy").is_none()
        && ["+.cn", "*.cn", ".cn", "geosite:cn"]
            .iter()
            .any(|k| uses_system(&dns["nameserver-policy"][*k]))
    {
        dns["direct-nameserver"] = json!(["system"]);
        dns["direct-nameserver-follow-policy"] = json!(true);
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn priority_and_postroute_dns_contract() {
        let f: Value = serde_json::from_str(include_str!(
            "../../../tests/fixtures/cn-direct-contract.json"
        ))
        .unwrap();
        let config = json!({"rules":f["before"],"rule-providers":{"ClashStudio-CN-geosite":{"type":"http","url":"https://example.invalid/set"}}});
        for (p, manage, expected) in [
            (json!({"+.cn":["system"]}), true, true),
            (json!({"+.cn":["system"]}), false, false),
            (json!({"+.private":["system"]}), true, false),
        ] {
            let mut c = config.clone();
            let mut d = json!({"nameserver-policy":p});
            apply(&mut c, &mut d, manage).unwrap();
            assert_eq!(c["rules"], f["after"]);
            assert_eq!(d["direct-nameserver"] == json!(["system"]), expected);
            assert_eq!(
                c["rule-providers"]["ClashStudio-CN-geosite_"]["path"],
                "studio-cn/geosite.mrs"
            );
        }
        let mut d = json!({"nameserver-policy":{"+.cn":["system"]},"direct-nameserver":["tcp://127.0.0.1:12345"]});
        let old = d.clone();
        apply(&mut config.clone(), &mut d, true).unwrap();
        assert_eq!(old, d);
    }
    #[test]
    fn offline_seed_and_repair() {
        let d = tempfile::tempdir().unwrap();
        seed(d.path()).unwrap();
        let f = d.path().join("studio-cn/geosite.mrs");
        assert_eq!(std::fs::read(&f).unwrap(), FILES[0].1);
        std::fs::write(&f, b"damaged").unwrap();
        seed(d.path()).unwrap();
        assert_eq!(std::fs::read(&f).unwrap(), FILES[0].1);
    }
}
