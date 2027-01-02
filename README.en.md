<p align="center"><img src="frontend/src/assets/brand.svg" width="84" alt="Clash Studio"></p>
<h1 align="center">Clash Studio</h1>
<p align="center"><strong>Precise routing, effortless connections.</strong></p>
<p align="center">Project maintenance and code contributions: <a href="https://github.com/zheng0625">zheng0625</a></p>
<p align="center"><a href="https://github.com/zheng0625/ClashStudio/releases/latest">Download the latest release</a> · <a href="README.md">简体中文</a> · <a href="docs/project-statement.md">Project statement</a> · <a href="CHANGELOG.md">Changelog</a> · <a href="LICENSE">GPL-3.0</a></p>

Clash Studio is an open-source Mihomo client for Windows, Linux and Android. We aim to make complex network configurations easier to manage through a clear interface and reusable modules, giving each traffic flow an explicit destination.

## 1.7 interface preview

**Windows / Linux desktop · Overview and routing**

<p align="center"><img src="docs/images/v1.7/windows-home-preview.png" width="49%" alt="Desktop overview"><img src="docs/images/v1.7/windows-routing-preview.png" width="49%" alt="Desktop routing management"></p>

**Android · Home, precise routing and settings (on-device screenshots)**

<p align="center"><img src="docs/images/v1.7/android-home-real.png" width="30%" alt="Android home on device">&nbsp;&nbsp;<img src="docs/images/v1.7/android-routing-real.png" width="30%" alt="Android precise routing on device">&nbsp;&nbsp;<img src="docs/images/v1.7/android-settings-real.png" width="30%" alt="Android settings on device"></p>

The desktop images are 1.7 design previews with sample data. The Android screenshots are from a real device, with the status bar cropped and subscription, usage, node names and port details redacted; the UI itself has not been redrawn.

## Precise routing comes first

- **Match domains, domain suffixes, process names, process paths, and IPv4 / IPv6 subnets**, and assign each routing module a policy group or exit. Actual matching capabilities depend on the platform and core.
- **Reusable modules:** enable, order and reuse modules on desktop. Enabled modules match by priority; their rules precede the source subscription rules.
- **Strict exit inspection:** inspect visible nested policy chains and reject reachable DIRECT exits, missing or cyclic references, and dynamic members that cannot be fully inspected.
- **Routing preview and actual results:** preview enabled modules' domain matches and inspect the actual rule, policy chain and exit in Mihomo's connection view. Android also provides per-app proxy and module app-scope controls.

Precision applies to traffic captured by the core, with identifiable matching conditions and rule priorities. Coverage depends on system proxy, TUN, VPN, process recognition and network conditions. Strict checks do not guarantee a fixed public IP or provide a firewall kill switch after the core exits.

## On-device checks: routing and DNS leak prevention

These three IPLeak screenshots were supplied by the user, who confirmed the test states. Images are cropped; opaque blocks cover IP addresses, DNS server addresses and mDNS host identifiers. Reported locations, providers and detection counts remain visible.

| Test state | Public IP / WebRTC | DNS results |
| --- | --- | --- |
| Proxy off | China Unicom exit; IPv4 and IPv6 detected; WebRTC shows the local ISP public IP | Page reports 19 servers and 37 tests; visible entries are domestic ISP servers |
| TUN on, DNS leak prevention off | Both show Singapore exits; IPv6 test unreachable | Page reports 23 servers and 5 tests; visible entries mix China Unicom and Singapore servers |
| DNS leak prevention on / routing result example | Both show Singapore exits; IPv6 test unreachable | Page reports 12 servers and 7 tests; all listed DNS servers are labeled Singapore / Amazon |

**Proxy off — local network baseline.** Public IP, WebRTC and visible DNS entries identify the local ISP.

![Proxy off: local ISP public exit and DNS results; addresses redacted](docs/screenshots/ipleak-no-proxy.png)

**TUN on, protection off — a proxy exit alone does not establish DNS protection.** Web access and WebRTC show Singapore, while the DNS list still includes China Unicom servers.

![TUN on, DNS leak prevention off: Singapore exit with mixed domestic and overseas DNS entries; addresses redacted](docs/screenshots/ipleak-tun-dns-off.png)

**Protection on — no local ISP DNS appears in this capture.** The tester also supplied this image as an exit result example for precise routing. Web access and WebRTC show Singapore; every listed DNS server is labeled Singapore / Amazon. Web access and WebRTC use different IP addresses. Verify the actual routing rule and chain in Clash Studio's connection view.

![DNS leak prevention on and routing exit example: Singapore exits and DNS entries; addresses redacted](docs/screenshots/ipleak-tun-dns-on-routing.png)

These are observations at capture time. Test counts differ, so server counts are not a performance metric. OS, application version and browser secure DNS settings were not supplied. An unreachable IPv6 test does not validate every IPv6 scenario. Protection covers DNS handled by the core, with explicit domestic DNS exceptions for node domains and direct exits; these captures do not establish leak prevention for every application or network.

## An all-new 1.7 interface

- **Desktop:** Glacier-blue colors, a default 16:10 window, side navigation and a consistent card layout, with redesigned home, proxy groups, subscriptions, connections and settings.
- **Android:** Native Kotlin / Jetpack Compose home, proxy, subscription, connection and settings experiences, replacing the legacy WebView-based home.
- Focus on relevant information first, with advanced controls revealed as needed. Each platform retains its own system capability boundaries.

## Edit subscriptions and keep your changes

The editor builds on [Clash Subscription Studio](https://github.com/zheng0625/clash-subscription-studio):

- Import URL / YAML, manage nodes, groups and rules, and refresh a local YAML or remote subscription from the desktop Profiles page.
- Store source subscriptions separately from personal edits, preserve changes on refresh, and inspect conflicts and validation results.
- Keep configuration edits, previews, publishing and core application separate; manage and export YAML and restore history. Desktop 1.7 no longer uses a separate configuration workbench.
- Manual group selections are stored per subscription; automatic groups continue to route through the core.

Desktop published profile copies are stored at `subscriptions/<profile-id>.yaml` in the data directory. Reimport externally edited YAML; before a full backup, exit the app and copy the complete data directory to preserve source subscriptions, edits, history and routing settings.

## Desktop features

| Capability | Implementation |
| --- | --- |
| Windows network capture | System proxy and TUN with an on-demand administrator helper |
| Linux network capture | GNOME system proxy and TUN; graphical authorization for the bundled core |
| Desktop integration | Tray, background operation, login startup; Linux logo and desktop entry |
| Node management | HTTP latency tests per node, group or all groups; manual node selection |
| Network overview | Live rates, captured traffic totals, active connections, public IP and approximate location |
| Network settings | Proxy port, LAN access and optional authentication, IPv6, DNS overrides, GeoData updates |

The native Windows administrator helper is integrated into `ClashStudio.exe`, with UAC launching a separate headless process to manage the core. The main interface stays at normal privilege, without Python or an extra WebView. The native Rust local service also launches through an internal entry point of the same EXE. Login startup launches the app without automatically starting network capture. See the [Rust backend migration notes](docs/rust-backend-migration.md) and the [Linux guide](docs/linux-preview.md).

## Native Android experience

- Native Compose home shows runtime status, subscription usage, live transfer rates and connections; the floating bottom navigation links home, proxies, subscriptions, precise routing and settings.
- Manage routing modules by subscription, set order, enable them independently and switch exits. Preview domains and app matches and configure per-app VPN scope.
- Settings include proxy/LAN, DNS, backup and migration, network diagnostics, logs and geographic data. Latency probes run with up to eight concurrent nodes, showing each result as it completes.
- Android 1.7 uses a separate native configuration directory and does not read or delete the previous subscription and routing files. Export important settings and reimport subscriptions when upgrading. Device and OS capabilities affect network transitions, actual TUN and permissions.

## Performance and experience

The native Rust desktop backend works with Mihomo and retrieves proxy, connection and statistics data on demand. Background windows, traffic sampling and probe status have been optimized. Android uses a native UI and a dedicated VPN service flow. These changes reduce unnecessary background activity; real memory usage, latency and stability vary with devices and network conditions.

## Platform support

Download the appropriate architecture from [GitHub Releases](https://github.com/zheng0625/ClashStudio/releases/latest) and verify the published SHA-256 checksum.

| Platform | Package | Requirements |
| --- | --- | --- |
| Windows x64 | EXE installer, portable ZIP | Requires system WebView2 Runtime; extract the portable package and launch ClashStudio.exe |
| Linux x64 | Portable tar.gz | Ubuntu 22.04 x64 baseline; requires GTK / WebKit; extract and run Start.sh |
| Android arm64-v8a | Signed APK | Android 8.0 or newer; update a previously signed release with the same certificate; export settings and check signatures for old debug builds |

The Windows installer is not Authenticode-signed. See the [Linux guide](docs/linux-preview.md) for system proxy and TUN permissions, and the [Android signing guide](docs/android-release-signing.md). Windows installed data defaults to the user's local app directory, portable data lives in adjacent data/, and Android uses private app storage. Export important configurations before an upgrade.

Clash Studio does not provide working subscriptions, proxy accounts or proxy servers. Subscription refreshes, latency tests, IP information and rule-data updates may access external networks as directed by user configuration and actions.

First use: import a subscription → inspect configuration → combine routing modules → select a node and capture mode → start the core and verify actual results in Connections. Exit and back up data before an upgrade; installed and portable data locations differ. Desktop packages bundle Mihomo v1.19.36, the native Rust backend and base rule databases, without requiring development toolchains; remote providers or rule sets still need network access.

## Source and development

Technology stack: **Tauri 2 / native Rust service + Vue 3 / TypeScript / Vite + Mihomo** for desktop, and **Kotlin / Jetpack Compose + libmihomo-android** for Android. Python remains for development regressions, build scripts and comparison with the old implementation.

See [BUILDING.md](BUILDING.md), [Rust migration](docs/rust-backend-migration.md) and the [component workshop](docs/component-workshop.md) for structure and development. The repository excludes personal data, subscription credentials, binary cores and local toolchains; releases supply corresponding app source, upstream Mihomo source and SHA-256 checksums.

## Open and independent

Maintained by [zheng0625](https://github.com/zheng0625), Clash Studio is independent of Clash, Mihomo, Clash Verge Rev, Tauri and similar projects. Its subscription editor builds on [Clash Subscription Studio](https://github.com/zheng0625/clash-subscription-studio). Thanks to [Mihomo](https://github.com/MetaCubeX/mihomo), Tauri, Vue, Android and libmihomo-android and their contributors.

Project source is licensed under [GPL-3.0-only](LICENSE); dependencies and datasets retain their own licenses. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and licenses/. Software is provided as is, without promises about proxy services, connectivity or all platform/configuration combinations.

For development and corresponding source, see [BUILDING.md](BUILDING.md), the [changelog](CHANGELOG.md) and the release page.

## Acknowledgments

Thanks to [Clash Subscription Studio](https://github.com/zheng0625/clash-subscription-studio), [Tauri](https://github.com/tauri-apps/tauri), Clash / Dreamacro and contributors, [Mihomo / MetaCubeX](https://github.com/MetaCubeX/mihomo), [Clash Verge Rev](https://github.com/clash-verge-rev/clash-verge-rev), Vue, Vite, Lucide, Python, FastAPI, WireGuard / Wintun, meta-rules-dat, Loyalsoldier, v2fly, MaxMind and all other upstream contributors.
