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
pub fn apply(config: &mut Value) -> Result<Value> {
    let Some(rules) = config["rules"].as_array() else {
        return Ok(json!({"added_rules": [], "insertion_index": 0}));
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
        added.push(json!(format!("RULE-SET,{name},DIRECT{}", if key == "geoip" { ",no-resolve" } else { "" })));
    }
    config["rules"]
        .as_array_mut()
        .unwrap()
        .splice(at..at, added.clone());
    // No DNS changes: explicit IPs match the IP set; unknown domains never force DNS resolution.
    Ok(json!({"added_rules": added, "insertion_index": at}))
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
        let mut c = config.clone();
        let summary = apply(&mut c).unwrap();
        assert_eq!(c["rules"], f["after"]);
        assert_eq!(summary["insertion_index"], 3);
        assert_eq!(summary["added_rules"], json!([f["after"][3],f["after"][4]]));
        assert_eq!(c["rule-providers"]["ClashStudio-CN-geosite_"]["path"], "studio-cn/geosite.mrs");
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
