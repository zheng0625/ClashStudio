<p align="center"><img src="frontend/src/assets/brand.svg" width="84" alt="Clash Studio"></p>
<h1 align="center">Clash Studio</h1>
<p align="center"><strong>Precise routing, effortless connections.</strong></p>
<p align="center"><a href="https://github.com/zheng0625/ClashStudio/releases/latest">Download the latest release</a> · <a href="README.md">简体中文</a> · <a href="docs/project-statement.md">Project statement</a> · <a href="CHANGELOG.md">Changelog</a> · <a href="LICENSE">GPL-3.0</a></p>

Clash Studio is an open-source Mihomo client for Windows, Linux and Android. We aim to make complex network configurations easier to manage through a clear interface and reusable modules, giving each traffic flow an explicit destination.

## 1.7 interface preview

**Windows / Linux desktop · Overview and routing**

<p align="center"><img src="docs/images/v1.7/windows-home-preview.png" width="49%" alt="Desktop overview"><img src="docs/images/v1.7/windows-routing-preview.png" width="49%" alt="Desktop routing management"></p>

**Android · Overview and proxies**

<p align="center"><img src="docs/images/v1.7/android-home.png" width="260" alt="Android overview">&nbsp;&nbsp;<img src="docs/images/v1.7/android-proxies.png" width="260" alt="Android proxy groups"></p>

These 1.7 design previews use sample data. Android images are captured from the HTML mockup, not from the native APK.

## Precise routing, freely combined

- Match traffic by domain, application process, IP or subnet, and assign policy groups or exits to routing modules. Available matching capabilities depend on the platform and core.
- Organize desktop routing rules into reusable modules while preserving the original subscription and local edits. Adjust priorities, enablement and exits independently.
- Check visible rule relationships before applying a configuration, and inspect the actual matched rule, policy chain and exit in Mihomo's connection list.
- Import, edit, refresh and organize your own subscriptions without repeatedly rewriting an entire configuration.

Precise routing depends on capture scope, rule order, process identification and network conditions. It does not guarantee a fixed exit IP, leak-free operation in every environment, or firewall-level network blocking after the core exits.

## An all-new 1.7 interface

- **Desktop:** Glacier-blue colors, a default 16:10 window, side navigation and a consistent card layout, with redesigned home, proxy groups, subscriptions, connections and settings.
- **Android:** Native Kotlin / Jetpack Compose home, proxy, subscription, connection and settings experiences, replacing the legacy WebView-based home.
- Focus on relevant information first, with advanced controls revealed as needed. Each platform retains its own system capability boundaries.

## Performance and experience

The native Rust desktop backend works with Mihomo and retrieves proxy, connection and statistics data on demand. Background windows, traffic sampling and probe status have been optimized. Android uses a native UI and a dedicated VPN service flow. These changes reduce unnecessary background activity; real memory usage, latency and stability vary with devices and network conditions.

## Platform support

Download the appropriate architecture from [GitHub Releases](https://github.com/zheng0625/ClashStudio/releases/latest) and verify the published SHA-256 checksum.

| Platform | Package | Requirements |
| --- | --- | --- |
| Windows x64 | EXE installer, portable ZIP | Requires system WebView2 Runtime; extract the portable package and launch ClashStudio.exe |
| Linux x64 | Portable tar.gz | Ubuntu 22.04 x64 baseline; requires GTK / WebKit; extract and run Start.sh |
| Android arm64-v8a | Signed APK | Android 8.0 or newer; update a previously signed release with the same certificate; export settings and check signatures for old debug builds |

See the [Linux guide](docs/linux-preview.md) for system proxy and TUN permissions, and the [Android signing guide](docs/android-release-signing.md). Windows installed data defaults to the user's local app directory, portable data lives in adjacent data/, and Android uses private app storage. Export important configurations before an upgrade.

Clash Studio does not provide working subscriptions, proxy accounts or proxy servers. Subscription refreshes, latency tests, IP information and rule-data updates may access external networks as directed by user configuration and actions.

## Open and independent

Maintained by [zheng0625](https://github.com/zheng0625), Clash Studio is independent of Clash, Mihomo, Clash Verge Rev, Tauri and similar projects. Its subscription editor builds on [Clash Subscription Studio](https://github.com/zheng0625/clash-subscription-studio). Thanks to [Mihomo](https://github.com/MetaCubeX/mihomo), Tauri, Vue, Android and libmihomo-android and their contributors.

Project source is licensed under [GPL-3.0-only](LICENSE); dependencies and datasets retain their own licenses. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and licenses/. Software is provided as is, without promises about proxy services, connectivity or all platform/configuration combinations.

For development and corresponding source, see [BUILDING.md](BUILDING.md), the [changelog](CHANGELOG.md) and the release page.
