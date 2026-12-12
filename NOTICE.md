# 来源、署名与修改声明 / Attribution and modification notice

**2026-12-12 · HyperOS4_FCM_Live v1.6.4 · 1264433803a-alt**

本仓库是独立维护的修改版，由本项目维护者整理并按 [GNU GPL v3](LICENSE) 发布。修改涉及下述模块代码、包名、资源、构建配置及文档。原作者和贡献者保留其各自作品的权利。本仓库不代表上游发布，沿用的包名前缀不表示上游背书。

This is an independently maintained modified distribution under [GNU GPL v3](LICENSE). The changes described below cover module code, package identity, resources, build configuration and documentation. Original authors and contributors retain rights to their work. The inherited namespace does not imply endorsement or an official upstream release.

## 上游项目 / Upstream projects

链接指向发布时用于比对的具体源码版本。早期开发没有完整提交历史，无法逐行确认最初导入的提交。后两个项目也包含前序项目的成果。

Links pin the revisions reviewed for publication. The initial import history is incomplete, so these references do not assert exact original import commits. Later projects also build on earlier work.

| GPLv3 项目 / Project | 采用或参考的内容 | Contribution |
| --- | --- | --- |
| [Howard20181/HyperOS_FCM_Live](https://github.com/Howard20181/HyperOS_FCM_Live/tree/6973e2f91e654337535fc9aa454973df4987dad9) | 基础工程、隐藏接口桥接、系统框架与电量管理双作用域、广播延后、GMS 重连、进程策略、可达性与 Doze 处理。 | Project and hidden API bridge foundation, framework and PowerKeeper scopes, broadcast deferral, GMS reconnection, process policy, reachability and Doze handling. |
| [XakumX/FCM-Fix-for-HyperOS4](https://github.com/XakumX/FCM-Fix-for-HyperOS4/tree/89504010f56a4c51a53324544209f7a6ced9b78b) | HyperOS 4 限制链分析与适配，涉及 Greeze、Aurogon、Immobulus、广播触发原生解冻、自启动及待机网络豁免。 | HyperOS 4 restriction analysis and adaptation covering Greeze, Aurogon, Immobulus, native broadcast thawing, auto-start checks and standby network exemptions. |
| [VirgoooooX/HyperOS4-PushAwake](https://github.com/VirgoooooX/HyperOS4-PushAwake/tree/1456cf12e74614e729b7375a895b67e7aa171ed9) | 参考应用内按需运行诊断、区分连接与投递、检查进程加载状态的设计。本版没有移植 GMS 自动映射、队列绕过或 MCS 云端策略。 | Design reference for on-demand in-app checks, process status and separate connection and delivery evidence. Automatic GMS mapping, queue bypass and cloud MCS controls are outside this release. |

另感谢 [kooritea/fcmfix](https://github.com/kooritea/fcmfix) 的按应用选择放行思路。本版未集成其运行服务或名单。沿用上游致谢，感谢 [dingwen07/hyperos-fcm-fix](https://github.com/dingwen07/hyperos-fcm-fix) 和 XakumX 提及的 [deepseek-ai/deepseek-harness](https://github.com/deepseek-ai/deepseek-harness) 工具。

Additional design credit goes to kooritea/fcmfix for selective per-app delivery. This release integrates neither its runtime service nor its list. We also acknowledge dingwen07/hyperos-fcm-fix and the deepseek-harness tool credited upstream.

## 本项目的实现与改动 / Work in this distribution

以下列出本项目自行实现或针对本分支重写和整合的部分。相似功能也可能出现在其他项目中，不主张首创相关概念。

The following describes code implemented, reworked or integrated for this branch. Similar features may exist elsewhere. No claim of inventing these concepts is made.

| 文件 / Files | 解决的问题及实现 | Problem and implementation |
| --- | --- | --- |
| SettingsActivity.java, Utils.java, FcmPolicy.java | 独立包名与设置，三模式共用策略，45 项预设、搜索、系统应用筛选、即时保存、深浅色界面。解决固定名单难修改及全局唤醒范围过大的问题。 | A separate package and settings UI with a shared three-mode policy, 45 presets, search, system filtering, live saves and themes. Users can avoid hard-coded lists and broad wake-ups. |
| Hooker.java, FcmPolicy.java | 把目标包策略接入多个唤醒检查，同线程短时关联解冻，限制服务动作，采用不可变策略、配置失败重试、临时豁免失败降级和采样计数，移除通知强制放行。 | Integrates target policy across wake-up checks, correlates thaw decisions in a short same-thread window, narrows service actions, uses immutable policies, retries preference reads, tolerates temporary exemption failures and samples counts. Removes the notification override. |
| Snapshot.java, diagnose.sh, SettingsActivity.java, tests/FCM-Snapshot.ps1 | 实现手机 Root 和电脑 ADB 两条采集路径、快照解析、进程与版本匹配、分段耗时、异常样本、退出历史及过期提示。减少把旧日志、服务连接或广播成功误作当前完整投递的情况。 | Local root and ADB collection, snapshot parsing, PID and version checks, stage timings, problem samples, exit history and stale warnings distinguish old logs, connectivity and broadcast results from actual delivery. |
| tests, resources, README | 回归和快照测试，v1.6.4 清理协同探测、日志解析与对比界面，修正双语说明。 | Policy and snapshot tests. v1.6.4 removes companion checks, log parsing for that integration and comparison UI, and corrects the bilingual descriptions. |

## 其他许可 / Additional licenses

保留源码已有版权和许可说明。[Apache License 2.0](LICENSES/Apache-2.0.txt) 适用于带相应声明的 Android Open Source Project 文件、[Gradle Wrapper](https://github.com/gradle/gradle) 及 [libxposed service](https://github.com/libxposed/service) 等各自组件。上游项目的 GPLv3 文本与本仓库 LICENSE 一致。

Existing notices are retained. The [Apache License 2.0](LICENSES/Apache-2.0.txt) applies to the respective marked Android Open Source Project files, Gradle Wrapper and libxposed service components. The three upstream GPLv3 license files match this repository's LICENSE.

再次分发修改版时请保留适用声明，标明修改及日期，遵守 GPLv3，并在分发二进制时按许可提供对应源码。软件按现状提供，不作担保。

When redistributing modifications, retain applicable notices, identify changes and dates, comply with GPLv3 and provide corresponding source with binaries as required. Distributed without warranty.
