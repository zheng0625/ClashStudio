# 项目声明

Clash Studio 是面向 Windows、Linux 与 Android 的独立开源 Mihomo 客户端。项目以可视化订阅编辑、可复用规则模块和精准分流为核心，通过清晰的界面管理复杂配置，并核对运行中的真实连接信息。

## 项目定位

通过域名、进程、IP 等条件为内核接管的流量选择策略组与出口，在连接列表中查看实际命中的规则和策略链。桌面端提供模块组合、规则排序、严格出口审查、订阅管理与连接统计；Android 原生界面提供订阅管理、配置编辑、模块分流、策略选择、分应用代理与 VPN 接管。各平台功能与权限要求以实际发行包为准。

1.7 桌面界面采用冰川蓝色彩、16:10 默认窗口、侧栏及统一卡片布局；Android 采用 Kotlin / Jetpack Compose 原生界面。设计旨在降低信息密度及操作成本，不代表与其他客户端有官方关系。

## 发行与平台

当前发行线为 1.7，提供 Windows x64 安装及便携、Linux x64 便携与 Android arm64-v8a APK。桌面构建内部采用语义版本 1.7.0；Android 正式版本名为 1.7。Linux 以 Ubuntu 22.04 x64 为基础环境，Android 最低支持 Android 8.0。下载、构建及变更以 [发行页](https://github.com/zheng0625/ClashStudio/releases/latest)、[更新日志](../CHANGELOG.md) 和 [构建说明](../BUILDING.md) 为准。各平台并非功能完全对等。

Windows 安装包使用系统 WebView2，Linux 需要 GTK / WebKit；Android 正式包有独立签名，旧调试包升级前需要先检查签名并导出配置。1.7 原生版使用独立配置目录，旧版订阅及分流文件不会被读取或删除，需重新导入订阅。Windows 安装包未进行 Authenticode 签名。详见 [Android 发行签名](android-release-signing.md) 与 [Linux 使用指南](linux-preview.md)。

## 数据、网络与使用边界

源订阅、本地编辑、模块组合和运行配置分层处理。订阅链接、节点凭据、日志及截图可能包含隐私，分享前请检查并清除个人信息。未保存的草稿不应直接变为正在运行的配置。

本地配置并不意味着完全离线。订阅下载与刷新、节点测速、IP 信息或地区查询、GeoData 更新及用户配置的远程资源均可能按需访问外部网络。系统代理与 VPN 接管根据用户和操作系统选择启用。

精准分流依赖流量接管范围、规则顺序、进程识别、内核支持和网络环境。严格检查只核对当前可见配置关系，不保证固定出口 IP、所有环境下无泄漏，不提供内核退出后的防火墙级断网保护，也不能替代用户的网络风险判断。桌面系统代理、TUN 与 Android VPN 的覆盖范围和权限要求不同；桌面登录自启仅启动应用，不自动启动网络接管。DNS 防泄漏保护内核所处理的 DNS 解析，具体例外和三组检测结果见 [README 实机验证](../README.md#实机验证精准分流与-dns-防泄漏)。项目不提供代理服务、节点账号或可用订阅；用户自行选择合法的网络服务。

## 开源、归属与许可

项目由 [zheng0625](https://github.com/zheng0625) 维护。订阅编辑基础参考 [Clash Subscription Studio](https://github.com/zheng0625/clash-subscription-studio)。代理内核来自 [Mihomo](https://github.com/MetaCubeX/mihomo)，桌面端使用 Rust、Tauri、Vue 等技术，Android 使用 Kotlin、Jetpack Compose 和 libmihomo-android。感谢上述项目及贡献者。

Clash Studio 与 Clash、Mihomo、Clash Verge Rev、Tauri 等项目无官方隶属或背书关系。名称、商标及相关权利归各权利人所有。

项目代码采用 [GPL-3.0-only](../LICENSE)。第三方组件与数据库保留各自许可，参见 [第三方声明](../THIRD_PARTY_NOTICES.md) 和 licenses/。发布时遵守许可证、署名及相应源码义务；软件按现状提供，不作任何明示或默示担保。
