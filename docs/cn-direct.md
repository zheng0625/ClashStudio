# 国内直连增强（候选）
设置 → DNS 与网络 → 国内直连增强，默认关闭。Android 保存后重新启动 VPN；桌面按现有设置应用流程生效。不会修改订阅原文，切换、更新订阅后从新原文重新编译；关闭重新应用即恢复。

规则模式中保留第一个 MATCH/FINAL 之前全部规则（包括手动 Magpie、百炼、googleapis.cn、原订阅的 GEOIP/no-resolve）。在兜底前依次补充 CN 域名与 CN IP-CIDR 的 DIRECT 规则。新增 IP 规则仅匹配已知实际目标 IP（no-resolve），不会为了判断 IP 归属主动解析未知域名。未命中沿用原兜底，没有改写任何旧规则或把所有 .com/.net 导向直连。IP 分流按目标地址归属，并不等于网站国籍。已有规则比增强规则优先，因此明确代理的国内站不会被改成直连。内核 global/direct 模式仍绕过规则表。

DNS：保持订阅、手动覆盖和防泄漏选项原有解析策略；不再重写 direct-nameserver 或 nameserver-policy。对于未列出的域名，不会凭一次本地 DNS 查询推断归属。实际已知 IP仍可命中新 IP-CIDR 规则。桌面开关存于 client-settings-v161.json，旧版1.6忽略此文件，原 client-settings.json 保持旧版字段。回退关闭增强，恢复1.6.1时恢复此前选项。配置预览显示下一次应用时的追加规则及插入位置，不把附加规则写入可导出的订阅。

## 数据与更新
MetaCubeX/meta-rules-dat 的 geo/geosite/cn.mrs、geo/geoip/cn.mrs，来源、固定提交、SHA-256 和记录数见 android/app/src/main/assets/cn-direct/source.json，许可见 THIRD_PARTY_NOTICES.md。两份数据同时随安卓 APK 及桌面程序分发。首次离线可用，无需 geosite.dat 或运行时下载。优先使用包内可信版本，损坏的运行缓存下次应用时由包内快照原子替换，不会覆盖原订阅或用户的 provider 定义。GeoData 更新按钮针对原有独立数据库，不更新这两份 MRS。

维护更新：审查上游不可变提交及两份校验值后运行 `python scripts/update-cn-direct.py <mihomo> <commit> <domain_sha256> <ip_sha256>`。脚本先对两份文件验摘要、用实际内核解码、验证最小数量/双栈/无通配兜底，再一起提交到工作树，失败保留旧版。将快照、来源 manifest 和代码测试作为一个版本分发，不追踪 nightly 远程 URL。

回归命令：`python scripts/test-cn-direct.py <mihomo-exe> <backend-contract-exe>`，只开环回代理/域名解析器/回显器；不改系统路由、系统代理或线上配置。
