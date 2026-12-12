# 构建与测试 / Build and test

[中文说明](README.md) · [English](README.en.md) · [来源 / Credits](NOTICE.md)

使用 JDK 21（Gradle 守护进程指定 Adoptium）、Android SDK Platform 37.0 和 Build Tools 37.0.0。配置 ANDROID_HOME 或在未提交的 local.properties 中设置 sdk.dir。首次构建需要下载 Gradle 和依赖。以下为 Windows PowerShell 7 命令，macOS/Linux 可用 ./gradlew。

Use JDK 21 (Adoptium for the Gradle daemon), Android SDK Platform 37.0 and Build Tools 37.0.0. Set ANDROID_HOME or sdk.dir in an untracked local.properties file. The first build downloads Gradle and dependencies. Commands below use PowerShell 7 on Windows. Use ./gradlew on macOS/Linux.

```powershell
.\gradlew.bat :HyperFCMLive:assembleRelease
Get-ChildItem HyperFCMLive/build/outputs/apk/release/*.apk
```

未配置签名时 release 构建回退到本地 debug 签名。自签可在 local.properties 配置 storeFile、storePassword、keyAlias、keyPassword。禁止提交本地密钥和密码。自行构建的签名通常不同于下载版。

Without signing properties, release builds use your local debug signing configuration. To sign with your own key, set storeFile, storePassword, keyAlias and keyPassword in local.properties. Keep credentials and keystores private. Local signatures normally differ from the published APK.

## 本地测试 / Local checks

```powershell
pwsh -File ./tests/Regression.ps1
$src = (Get-ChildItem HyperFCMLive/src/main/java -Recurse -Filter Snapshot.java).FullName
javac -encoding UTF-8 -d build/checks $src tests/SnapshotTest.java
java -cp build/checks io.github.howard20181.hyperos.fcmlive.hyperos4.SnapshotTest
```

第一组检查元数据、服务动作范围、通知逻辑移除、临时豁免失败、配置恢复、不可变列表和采样计数。第二组使用合成快照测试解析。真机步骤见使用说明。

The first suite checks metadata, service actions, removal of notification overrides, temporary exemption failure, configuration recovery, immutable lists and sampled counts. The second tests the parser with synthetic snapshots. See the usage guide for on-device checks.
