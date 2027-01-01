<p align="center"><img src="frontend/src/assets/brand.svg" width="84" alt="Clash Studio"></p>
<h1 align="center">Clash Studio</h1>
<p align="center"><strong>精准分流，自在连接。</strong></p>
<p align="center"><a href="https://github.com/zheng0625/ClashStudio/releases/latest">下载最新版本</a> · <a href="README.en.md">English</a> · <a href="docs/project-statement.md">项目声明</a> · <a href="CHANGELOG.md">更新日志</a> · <a href="LICENSE">GPL-3.0</a></p>

Clash Studio 是一款面向 Windows、Linux 和 Android 的开源 Mihomo 客户端。我们希望通过直观的界面与模块化管理，让复杂的网络配置变得简单，让每一条流量都有明确的去向。

## 1.7 界面预览

**Windows / Linux 桌面端 · 概览与分流**

<p align="center"><img src="docs/images/v1.7/windows-home-preview.png" width="49%" alt="桌面端概览"><img src="docs/images/v1.7/windows-routing-preview.png" width="49%" alt="桌面端分流管理"></p>

**Android · 概览与代理**

<p align="center"><img src="docs/images/v1.7/android-home.png" width="260" alt="Android 概览">&nbsp;&nbsp;<img src="docs/images/v1.7/android-proxies.png" width="260" alt="Android 代理策略组"></p>

以上为 1.7 界面设计预览，使用示例数据；Android 图片来自 HTML 模拟页，并非原生 APK 实拍。

## 精准分流，自由组合

- 按域名、应用进程、IP 与网段等条件匹配流量，为各模块配置策略组或出口；具体匹配能力取决于平台与内核。
- 在桌面端将规则组织为可复用的模块，保留原订阅和本地编辑，独立调整优先级、开关和出口。
- 在配置生效前检查可见的规则关系，在连接页面核对 Mihomo 实际命中的规则、策略链和出口。
- 在订阅管理中导入、编辑、刷新和组织自己的配置，不需要每次手动重写整份订阅。

精准分流依赖实际接管范围、规则顺序、进程识别和网络环境。它不保证固定出口 IP、所有网络条件下无泄漏，也不提供内核退出后的防火墙级断网保护。

## 全新的 1.7 界面

- **桌面端**采用冰川蓝配色、16:10 默认窗口、侧边导航和统一卡片布局，重新整理首页、策略组、订阅、连接及设置。
- **Android** 使用 Kotlin / Jetpack Compose 原生界面，重新组织首页、代理、订阅、连接与设置；移动操作不再依赖旧版 WebView 首页。
- 界面优先展示当前操作所需信息，高级选项按需展开。不同平台的系统能力保持各自边界。

## 性能与体验

桌面端使用原生 Rust 后端协同 Mihomo，按需加载策略、连接与统计信息；后台窗口、流量采样和测速状态也经过优化。Android 采用原生界面和独立的 VPN 服务流程。优化旨在减少无关后台工作，实际内存、时延与稳定性因设备和网络环境而异。

## 平台支持

从 [GitHub Releases](https://github.com/zheng0625/ClashStudio/releases/latest) 下载对应架构的安装包，并核对发布页的 SHA-256 校验值。

| 平台 | 发行形式 | 使用提示 |
| --- | --- | --- |
| Windows x64 | EXE 安装包、ZIP 便携包 | 需系统 WebView2 Runtime；解压便携包后运行 ClashStudio.exe |
| Linux x64 | tar.gz 便携包 | Ubuntu 22.04 x64 为基础环境；需要 GTK / WebKit，解压后执行 Start.sh |
| Android arm64-v8a | 签名 APK | Android 8.0 或以上；可覆盖原同签名正式包；旧调试包应先导出配置并检查签名 |

Linux 的系统代理和 TUN 权限说明见 [Linux 使用指南](docs/linux-preview.md)。Android 签名相关说明见 [Android 发行签名](docs/android-release-signing.md)。Windows 安装版数据默认保存在用户本地应用目录，便携包数据保存在相邻 data/，Android 使用应用私有目录；升级前建议导出重要配置。

Clash Studio 不提供节点、代理账号或可用订阅。订阅更新、测速、IP 信息及规则数据库等功能可能按用户操作和配置访问外部网络。

## 开放与独立

本项目由 [zheng0625](https://github.com/zheng0625) 维护，是独立开源项目，与 Clash、Mihomo、Clash Verge Rev、Tauri 等项目无官方隶属关系。订阅编辑基础参考 [Clash Subscription Studio](https://github.com/zheng0625/clash-subscription-studio)；感谢 [Mihomo](https://github.com/MetaCubeX/mihomo)、Tauri、Vue、Android 及 libmihomo-android 等上游项目及贡献者。

项目代码以 [GPL-3.0-only](LICENSE) 发布。第三方依赖和数据保留各自许可证，详见 [第三方声明](THIRD_PARTY_NOTICES.md) 与 licenses/。软件按现状提供；不对代理服务、网络连通性、所有平台及配置组合作保证。

开发、构建及对应源代码见 [BUILDING.md](BUILDING.md)、[更新日志](CHANGELOG.md) 与发行页。
