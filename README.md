<p align="center"><img src="frontend/src/assets/brand.svg" width="84" alt="Clash Studio"></p>
<h1 align="center">Clash Studio</h1>
<p align="center"><strong>精准分流，自在连接。</strong></p>
<p align="center">项目维护与代码贡献：<a href="https://github.com/zheng0625">zheng0625</a></p>
<p align="center"><a href="https://github.com/zheng0625/ClashStudio/releases/latest">下载最新版本</a> · <a href="README.en.md">English</a> · <a href="docs/project-statement.md">项目声明</a> · <a href="CHANGELOG.md">更新日志</a> · <a href="LICENSE">GPL-3.0</a></p>

Clash Studio 是一款面向 Windows、Linux 和 Android 的开源 Mihomo 客户端。我们希望通过直观的界面与模块化管理，让复杂的网络配置变得简单，让每一条流量都有明确的去向。

## 1.7 界面预览

**Windows / Linux 桌面端 · 概览与分流**

<p align="center"><img src="docs/images/v1.7/windows-home-preview.png" width="49%" alt="桌面端概览"><img src="docs/images/v1.7/windows-routing-preview.png" width="49%" alt="桌面端分流管理"></p>

**Android · 首页、精准分流与设置（实机截图）**

<p align="center"><img src="docs/images/v1.7/android-home-real.png" width="30%" alt="Android 实机首页">&nbsp;&nbsp;<img src="docs/images/v1.7/android-routing-real.png" width="30%" alt="Android 实机精准分流">&nbsp;&nbsp;<img src="docs/images/v1.7/android-settings-real.png" width="30%" alt="Android 实机设置"></p>

桌面端为 1.7 界面设计预览，使用示例数据；Android 为真实设备截图，仅裁去系统状态栏并遮挡订阅、用量、节点名称及端口等个人配置数据，未重新绘制界面。

## 精准分流：让每条规则都有明确去向

- **按域名、域名后缀、进程名、进程路径、IPv4 / IPv6 网段匹配**，为模块指定策略组或出口；实际匹配能力取决于平台和内核。
- **模块化组合**：在桌面端复用模块，分别启停、调整顺序；启用的模块按优先级匹配，模块规则先于源订阅规则。
- **严格出口审查**：检查可见的嵌套策略链，拒绝可达 DIRECT、缺失或循环引用，以及无法完整检查的动态成员。
- **分流预演与结果可核对**：预演已启用模块的域名匹配，在连接页核对 Mihomo 实际命中的规则、策略链和出口；Android 还提供分应用代理与模块的应用范围选择。

“精准”指通过明确匹配条件与规则优先级控制已被内核接管的流量。实际覆盖取决于系统代理、TUN、VPN、进程识别和网络环境；严格审查不保证固定公网 IP，也不提供内核退出后的防火墙断网保护。

## 实机验证：精准分流与 DNS 防泄漏

以下为用户提供的三组 IPLeak 实机截图，状态由测试者确认。图片已裁切，并以不透明色块遮住 IPv4 / IPv6 地址、DNS 服务器地址及 mDNS 本地主机标识；保留网站显示的地区、运营商与检测数量，便于对照。

| 测试状态 | 公网 IP / WebRTC | DNS 检测结果 |
| --- | --- | --- |
| 未开启代理 | 显示中国联通出口；网页检测到 IPv4 和 IPv6，WebRTC 显示本地运营商公网 IP | 页面报告 19 台服务器、37 次测试，可见列表为国内运营商 |
| TUN 开启，DNS 防泄漏关闭 | 网页与 WebRTC 均显示新加坡出口；IPv6 测试无法访问 | 页面报告 23 台服务器、5 次测试，可见列表混有中国联通与新加坡服务器 |
| DNS 防泄漏开启 / 精准分流结果示例 | 网页与 WebRTC 均显示新加坡出口；IPv6 测试无法访问 | 页面报告 12 台服务器、7 次测试，截图列出的 DNS 服务器均标注为新加坡、亚马逊 |

**未开启代理：建立本地网络对照。** 网页与 WebRTC 显示本地运营商公网出口，DNS 列表也显示国内运营商，作为后续比较的基线。

![未开启代理：本地运营商公网出口与 DNS 检测结果，地址已遮挡](docs/screenshots/ipleak-no-proxy.png)

**TUN 开启、防泄漏关闭：出口切换后，DNS 仍可能走本地运营商。** 此次网页访问和 WebRTC 已显示新加坡出口，但 DNS 列表仍出现中国联通服务器，说明仅从网页公网 IP 判断代理效果并不充分。

![TUN 开启但 DNS 防泄漏关闭：新加坡出口与国内外混合 DNS 结果，地址已遮挡](docs/screenshots/ipleak-tun-dns-off.png)

**开启防泄漏：本次截图未再出现本地运营商 DNS。** 测试者同时将这张图作为精准分流的出口结果示例：网页与 WebRTC 均显示新加坡，DNS 列表全部标注为新加坡、亚马逊。网页与 WebRTC 的具体 IP 不同；精准分流的实际命中规则和策略链仍可在 Clash Studio 连接页核对。

![DNS 防泄漏开启及精准分流的出口结果示例：新加坡出口与 DNS 列表，地址已遮挡](docs/screenshots/ipleak-tun-dns-on-routing.png)

以上记录反映截图时的测试状态，各组检测轮数不同，服务器数量不作为性能指标。操作系统、软件版本及浏览器安全 DNS 设置未随截图提供；IPv6 无法访问也不代表已验证所有 IPv6 场景。DNS 防泄漏仅保护内核处理的 DNS，节点域名及直连出口的国内 DNS 解析是明确例外；本次结果不代表所有应用和网络环境下均无泄漏。

## 全新的 1.7 界面

- **桌面端**采用冰川蓝配色、16:10 默认窗口、侧边导航和统一卡片布局，重新整理首页、策略组、订阅、连接及设置。
- **Android** 使用 Kotlin / Jetpack Compose 原生界面，重新组织首页、代理、订阅、连接与设置；移动操作不再依赖旧版 WebView 首页。
- 界面优先展示当前操作所需信息，高级选项按需展开。不同平台的系统能力保持各自边界。

## 订阅编辑：刷新来源，保留自己的修改

基于 [Clash Subscription Studio](https://github.com/zheng0625/clash-subscription-studio) 的订阅编辑能力：

- 导入 URL / YAML，管理节点、策略组与规则；桌面端在订阅页直接刷新本地 YAML 或远程订阅。
- 源订阅与个人修改分开保存；重新刷新时保留修改，核对冲突与校验结果。
- 配置修改、预览、保存发布与内核应用分开进行；支持 YAML 管理、导出与历史恢复。1.7 桌面端不再使用独立的配置工作台。
- 手动策略组选择按订阅保存；自动策略组由内核持续负责选路。

桌面端已发布订阅副本位于数据目录的 `subscriptions/<订阅ID>.yaml`。手动修改 YAML 后应重新导入；完整备份应先退出软件，再复制完整数据目录，以保留源订阅、编辑记录、历史及分流配置。

## Windows 与 Linux

| 能力 | 当前实现 |
| --- | --- |
| Windows 网络接管 | 系统代理、TUN；按需调用管理员助手 |
| Linux 网络接管 | GNOME 系统代理、TUN；图形认证授权随附内核 |
| 桌面集成 | 托盘、后台驻留、登录自启；Linux 软件 Logo 和桌面入口 |
| 节点管理 | 单节点、整组和全部 HTTP 延迟测速；手动节点选择 |
| 网络概况 | 实时速率、累计接管流量、活跃连接、公网 IP 与近似归属地 |
| 网络设置 | 代理端口、局域网连接及可选认证、IPv6、DNS 覆写、GeoData 更新 |

Windows 原生管理员助手整合在 `ClashStudio.exe` 内，按需通过 UAC 启动独立无窗口进程托管内核；主界面保持普通权限，不启动 Python 或额外 WebView。Rust 本地服务也通过同一 EXE 内部入口启动。桌面登录自启仅启动应用，不自动启用网络接管。详见 [Rust 后端迁移说明](docs/rust-backend-migration.md) 和 [Linux 指南](docs/linux-preview.md)。

## Android 原生体验

- 原生 Compose 首页展示运行状态、订阅用量、实时速率与连接；悬浮底部导航连接首页、代理、订阅、精准分流和设置。
- 按订阅管理分流模块，调整顺序、独立启停和切换出口；支持域名与应用匹配预演及分应用 VPN 范围。
- 设置提供代理与局域网、DNS、备份与迁移、网络诊断、日志和地理数据。节点测速按最多 8 个并发推进，单节点完成即展示。
- 1.7 原生版使用独立配置目录，升级时不读取或删除旧版订阅及分流文件，需先导出重要配置并重新导入订阅。应用或网络切换、实际 TUN 与系统权限行为依设备和平台而异。

## 性能与体验

桌面端使用原生 Rust 后端协同 Mihomo，按需加载策略、连接与统计信息；后台窗口、流量采样和测速状态也经过优化。Android 采用原生界面和独立的 VPN 服务流程。优化旨在减少无关后台工作，实际内存、时延与稳定性因设备和网络环境而异。

## 平台支持

从 [GitHub Releases](https://github.com/zheng0625/ClashStudio/releases/latest) 下载对应架构的安装包，并核对发布页的 SHA-256 校验值。

| 平台 | 发行形式 | 使用提示 |
| --- | --- | --- |
| Windows x64 | EXE 安装包、ZIP 便携包 | 需系统 WebView2 Runtime；解压便携包后运行 ClashStudio.exe |
| Linux x64 | tar.gz 便携包 | Ubuntu 22.04 x64 为基础环境；需要 GTK / WebKit，解压后执行 Start.sh |
| Android arm64-v8a | 签名 APK | Android 8.0 或以上；可覆盖原同签名正式包；旧调试包应先导出配置并检查签名 |

Windows 安装包未进行 Authenticode 签名。Linux 的系统代理和 TUN 权限说明见 [Linux 使用指南](docs/linux-preview.md)。Android 签名相关说明见 [Android 发行签名](docs/android-release-signing.md)。Windows 安装版数据默认保存在用户本地应用目录，便携包数据保存在相邻 data/，Android 使用应用私有目录；升级前建议导出重要配置。

Clash Studio 不提供节点、代理账号或可用订阅。订阅更新、测速、IP 信息及规则数据库等功能可能按用户操作和配置访问外部网络。

首次使用：导入订阅 → 核对配置 → 组合分流模块 → 选择节点及接管模式 → 启动内核并在连接页核对结果。升级前退出旧版并备份全部数据，安装版与便携版的数据位置不同。桌面包内置 Mihomo v1.19.36、原生 Rust 后端和基础规则数据库，无需特意安装开发工具链；远程 Provider / 规则集仍需联网获取。

## 开发与项目结构

技术栈：**Tauri 2 / Rust 原生本地服务 + Vue 3 / TypeScript / Vite + Mihomo**；Android 使用 **Kotlin / Jetpack Compose + libmihomo-android**。Python 仅用于开发回归、构建脚本与旧实现对照。

开发、源码结构与构建见 [BUILDING.md](BUILDING.md)、[Rust 后端迁移](docs/rust-backend-migration.md) 和 [组件工坊说明](docs/component-workshop.md)。仓库不提交用户数据、订阅凭据、内核二进制或本机工具链；Release 提供应用对应源码、Mihomo 上游源码附件及 SHA-256 校验文件。

## 开放与独立

本项目由 [zheng0625](https://github.com/zheng0625) 维护，是独立开源项目，与 Clash、Mihomo、Clash Verge Rev、Tauri 等项目无官方隶属关系。订阅编辑基础参考 [Clash Subscription Studio](https://github.com/zheng0625/clash-subscription-studio)；感谢 [Mihomo](https://github.com/MetaCubeX/mihomo)、Tauri、Vue、Android 及 libmihomo-android 等上游项目及贡献者。

项目代码以 [GPL-3.0-only](LICENSE) 发布。第三方依赖和数据保留各自许可证，详见 [第三方声明](THIRD_PARTY_NOTICES.md) 与 licenses/。软件按现状提供；不对代理服务、网络连通性、所有平台及配置组合作保证。

开发、构建及对应源代码见 [BUILDING.md](BUILDING.md)、[更新日志](CHANGELOG.md) 与发行页。

## 致谢

感谢 [Clash Subscription Studio](https://github.com/zheng0625/clash-subscription-studio)、[Tauri](https://github.com/tauri-apps/tauri)、Clash / Dreamacro 及其贡献者、[Mihomo / MetaCubeX](https://github.com/MetaCubeX/mihomo)、[Clash Verge Rev](https://github.com/clash-verge-rev/clash-verge-rev)，以及 Vue、Vite、Lucide、Python、FastAPI、WireGuard / Wintun、MetaCubeX/meta-rules-dat、Loyalsoldier、v2fly、MaxMind 等开源项目与数据贡献者。
