# HyperOS4_FCM_Live · v1.6.4

[简体中文](README.md) · **English** · [APK and corresponding source](https://github.com/1264433803a-alt/HyperOS4_FCM_Live/releases/tag/v1.6.4) · [Attribution and changes](NOTICE.md)

[v1.6.4 memory update changelog](CHANGELOG.md)

An independently maintained LSPosed module for Chinese HyperOS 4 ROMs. It helps Google Play services (GMS) maintain or restore the Firebase Cloud Messaging (FCM) connection during standby. It also lets selected apps wake up to process incoming messages. These address two different symptoms: messages arriving together after unlock, and an app staying asleep even when GMS is connected.

**Start with Allowlist.** Choose GMS only to leave third-party wake-ups to the OS. Try Global briefly to check whether a missing allowlist entry explains a delay. You still need working access to Google. Xiaomi Push, other vendor services and apps' own connections are outside the module's scope.

| Property | Value |
| --- | --- |
| Version | `1.6.4-hyperos4`, code 164 |
| Separate application ID | `io.github.howard20181.hyperos.fcmlive.hyperos4` |
| Scope | System Framework and PowerKeeper |
| License | [GNU GPL v3](LICENSE), independently maintained modification |

### Changes in this release

v1.6.4 removes kooritea/fcmfix installation checks, log parsing, comparison controls and the associated diagnostic card. It updates the Chinese and English module descriptions. The module uses its own list and needs no companion module. All three modes and runtime diagnostics remain available. The core hook and policy files are unchanged from v1.6.3.

## Installation and first test

1. Check that GMS can reach Google, the receiving app has registered for FCM and signed in where necessary, and notifications are enabled. Use an LSPosed-compatible framework, preferably with libxposed API 102. The module declares minimum framework API 101 and targets 102. Android API 27 is an installation floor, not a compatibility guarantee.
2. Download the APK from the release above and check SHA-256. **This release retains the original Android Debug certificate.** Verify the source. A build signed with another key cannot update the same package in place. Record your list before uninstalling.
3. Enable the module for **System Framework** (`system`, running in `system_server`) and **PowerKeeper** (电量和性能, `com.miui.powerkeeper`) only. Leave GMS and receiving apps out of scope. Avoid enabling overlapping fixes in the same processes.
4. Reboot and unlock after installation, upgrades or scope changes. Open 谷歌推送. The connection label refers to the settings service. Check 诊断 for the hooks actually loaded.
5. Add your target app to 白名单. Launch it once, return home and lock the phone for about 10–15 minutes. Send a test message from another device and note send and display times. Force-stop is a different condition from normal idle.
6. Open 诊断 → 检测. Check connectivity, loaded versions, key hooks and broadcast results. Repeat under the same conditions in 仅保活 for comparison. To disable, turn off the module in the framework and reboot to unload hooks.

## Choosing a mode

| Control | GMS protection | Additional wake-up exemptions | When to use it |
| --- | --- | --- | --- |
| 白名单 · Allowlist (default) | On | Only listed packages | A few important apps |
| 全局放行 · Global | On | All matching FCM events with a resolvable destination | Many apps or troubleshooting, potentially more wake-ups |
| 仅保活 · GMS only | On | None for third-party apps | Keep normal OS decisions for apps |

Other apps can still receive messages through normal OS paths. The list grants no permanent auto-start permission. Global matches event types without checking each app's FCM registration.

### Settings

- **Application list** — Search by label or package name. Selected apps sort first. 系统应用 reveals additional system apps. Selected system apps remain visible. The count covers saved package names, including presets that may be absent from this device.
- **恢复预设 (45)** immediately replaces your selections with the [45 bundled package names](HyperFCMLive/src/main/java/io/github/howard20181/hyperos/fcmlive/hyperos4/Utils.java). Switching modes preserves the list.
- **Live configuration** — While the framework is connected, mode, list and statistics changes propagate through remote preferences without a reboot. On read failure, the last usable policy stays active while retries back off from 2 to 300 seconds. Built-in defaults apply before the first successful read.
- **外观 · Appearance** — Follow system, light or dark. The settings UI is primarily in Chinese. Module descriptions and documentation are bilingual.
- **命中统计 · Hit statistics** — Off by default. When enabled, LSPosed logs event counts at 1, 2, 4, 8… hits per event. These samples give lower bounds within a process, not message counts. They exclude message bodies.

## What changes inside HyperOS

| Stage | Behavior and limits |
| --- | --- |
| Reconnection | Checks for GMS reconnect, connected, disconnected and heartbeat alarm events in freeze and broadcast deferral paths so reconnection can proceed during idle. |
| Process and freeze policy | Addresses Greeze restriction flags, Aurogon local and cloud list refreshes, process protection and resource control for GMS and its persistent process. GMS can still exit. |
| Standby networking and Doze | Adjusts PowerKeeper reachability decisions and reports to the framework, GMS standby UID rules and Doze lists. Uses app IDs for regular application UIDs. Keeps a legacy network fallback. The HyperOS 4 DNS blocker hook is off by default. The OS reachability signal may differ from actual connectivity. |
| Receiving a broadcast | The ActivityManagerService path checks the GMS sender, `com.google.android.c2dm.intent.RECEIVE` action and target policy. It adds the include-stopped-packages flag and requests a two-second temporary power exemption on supported systems. Failure to obtain the exemption leaves the flag intact. A stopped app could wake, but delivery is not guaranteed. |
| Thawing | After the freeze check, the next restriction check correlates a matching target and action on the same thread within 50 ms and rechecks policy. A match lets the OS take its native thaw path. Expired or mismatched events fall back to the system decision. |
| Starting an app | Handles broadcast auto-start and the `com.google.firebase.MESSAGING_EVENT` service check separately. Both filter by target policy. Ordinary background services receive no blanket exemption. |

Global freezing and notification permissions remain under OS control. The module does not inject into GMS for automatic adaptation, drain or bypass the local GMS queue, or change cloud message priority. Maintaining connections and allowing more wake-ups can increase battery consumption. After an OTA, recheck key hooks because private system interfaces can change.

## Reading runtime diagnostics

**On the phone**, tap 诊断 → 检测 and grant root to the settings app if desired. **For a computer snapshot**, ADB shell must have access to `su` even if the settings app has no root grant. Open the app once. From the repository root in PowerShell, replace SERIAL with your device ID.

```powershell
adb devices
pwsh -File ./tests/FCM-Snapshot.ps1 -Serial SERIAL
```

Tap 读取电脑生成的 ADB 快照 on the diagnostics page. Both paths produce one-time readings. Snapshots older than five minutes are flagged. Reading a file again does not refresh it. Use `-Adb` to specify the path to adb.exe.

| Panel | Interpretation |
| --- | --- |
| Connection | Primary-user GMS PID, client connection, failed logins and freeze statistics. When disconnected, check network access, Google services and account state first. |
| Framework and PowerKeeper | Compare current PID, loaded version, policy, list size, statistics switch, registrations and errors. Six key checks cover broadcasts, thawing and auto-start in the framework. Four cover standby and reachability in PowerKeeper. Registered hooks alone cannot establish delivery. |
| Broadcast delivery | The limited GMS buffer distinguishes success, stopped targets and timeouts. It shows slow broadcasts and maximum duration. Retries can repeat. If a successful broadcast produces no visible notification, check app preferences, channels and Do Not Disturb. |
| Delay | Separate maxima for server-to-device, pre-broadcast queue and app broadcast stages. Queue waits of at least five seconds are counted. Maxima may belong to different messages, so do not add them. Missing samples leave queue status unknown. |
| Problem samples | Up to eight entries with current policy context. Settings may have changed since the event. Stopped and frozen states need separate investigation. |
| Exemptions and thawing | Samples of broadcasts, temporary exemptions, auto-start, freeze checks, correlation failures and thaw results. Thaw results can include unrelated broadcasts. If empty, enable statistics, trigger a push and check again. |
| GMS main process exits | Up to three records, possibly spanning reboots. SIGKILL alone cannot identify the sender. |
| Scope and installation | A warning appears if logs for the current process show either of two known overlapping modules. No settings are exchanged. Also shows the installed version and framework settings service. |

**Privacy.** Package visibility supports the app picker. Diagnostics extract metadata such as package names, timing, priorities and process IDs from system services and framework logs. The ADB snapshot remains in the app's external files directory as `fcm-snapshot.txt`. Keep raw logs, personal selections, tokens and signing keys private. For issues, share redacted OS and framework versions, mode, key hook results and reproduction steps.

## Validation and development

After an in-place upgrade and reboot on a Xiaomi 15, saved settings persisted, GMS was connected, six of six framework and four of four PowerKeeper key checks passed, with zero reported hook errors at inspection. The snapshot contained no fresh broadcasts. End-to-end delivery, extended standby and battery impact were not measured in this v1.6.4 check. Other ROMs, cloned apps and secondary users need separate testing.

[Build and tests](BUILD.md) · [Upstream work, local implementation and changes](NOTICE.md) · [Full GPLv3 terms](LICENSE)

Thanks to [Howard20181](https://github.com/Howard20181/HyperOS_FCM_Live) for the reconnection foundation, [XakumX](https://github.com/XakumX/FCM-Fix-for-HyperOS4) for HyperOS 4 adaptation and [VirgoooooX](https://github.com/VirgoooooX/HyperOS4-PushAwake) for the in-app diagnostic design.
