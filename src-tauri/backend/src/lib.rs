//! Native desktop backend migration. No Python, WebView or system state is used here.
pub mod config;
mod cn_direct;
pub mod contracts;
pub mod error;
pub mod geodata;
pub mod memory;
pub mod modules;
pub mod monitor;
pub mod platform;
pub mod runtime;
mod traffic;
pub mod service;
pub mod settings;
pub mod store;
pub mod util;

/// The native service and the packaged desktop share the application manifest.
pub fn application_version() -> &'static str {
    include_str!("../../Cargo.toml").lines().find_map(|line|
        line.strip_prefix(r#"version = ""#).and_then(|v| v.strip_suffix('"'))
    ).expect("desktop package version")
}
