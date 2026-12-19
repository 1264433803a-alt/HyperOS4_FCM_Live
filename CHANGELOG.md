# 更新日志 / Changelog

## v1.6.4 内存优化版 · Memory optimization

### 简体中文

- 设置页先筛选应用，再读取需要显示的名称。默认跳过未选中的系统应用，开启「系统应用」后再加载。
- 分批加载应用名称，在批次之间请求回收资源，避免 APK 资源映射短时间集中驻留。
- 将图标缓存上限从 64 个降到 24 个，退出设置页时取消后台加载任务。
- 包名、原有签名及应用内版本号 `1.6.4-hyperos4`（164）沿用原版。可覆盖安装，已在小米 15 验证 34 项白名单保留、系统应用筛选及包名搜索。
- 小米 15 冷启动实测，进程 RSS 峰值约从 799 MiB 降至 264–266 MiB，启动数秒后的 PSS 约从 632 MiB 降至 93 MiB。结果取决于设备、应用列表和采样时机。
- 本次代码变更仅涉及设置界面的内存优化。FCM 策略、Hook、诊断和双开行为沿用原版。

### English

- The settings screen filters packages before loading labels. Unselected system apps are loaded when the system-app filter is enabled.
- Labels load in batches, with resource cleanup requested between batches to limit transient APK resource mappings.
- The icon cache limit drops from 64 to 24. Closing the settings activity cancels background loading tasks.
- The application ID, signing certificate, and app version `1.6.4-hyperos4` (164) are retained. An in-place update on Xiaomi 15 preserved 34 allowlist entries. System-app filtering and package search were checked.
- On Xiaomi 15, cold-start peak RSS fell from about 799 MiB to 264–266 MiB. PSS sampled a few seconds after launch fell from about 632 MiB to 93 MiB. Results depend on the device, installed apps and sampling time.
- Code changes are limited to the settings screen. FCM policy, hooks, diagnostics and Dual Apps behavior follow the original release.
