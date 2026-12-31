# 开发、测试与发布

[返回首页](../README.md) · [采样工具开发指南](../sampler/development.md)

## Android 构建

在 Windows 上准备 PowerShell、JDK 17、Android SDK Platform 35 和 Build Tools 35.0.0。设置 `JAVA_HOME` 和 `ANDROID_HOME` 后，在仓库根目录执行以下命令。脚本使用仓库现有依赖。

~~~powershell
.\test.ps1
.\build.ps1
~~~

账本包名为 `io.leaf.bills`，产物为 `build/Leaf.apk`。可用 `-BuildTools` 和 `-AndroidJar` 分别指定构建工具目录和 `android.jar` 路径。采样工具使用独立的 `.\build.ps1 -Sampler` 命令，需要已有的签名。

首次构建 APK 时脚本会在 `private` 目录生成独立的签名密钥和随机密码文件，可通过 `-KeyDir` 改为自己的安全目录。请限制访问、分开备份密码与密钥，不要纳入版本控制或对外分发。发行 APK 的签名材料仅保留于原始构建工作目录，不在此源码包中。自行重新构建的 APK 默认使用新签名，不能覆盖安装不同签名的版本。更换版本前请验证云端恢复和 CSV 备份，切勿直接清除应用数据。

## 测试范围

完整测试 `.\test.ps1` 在 `127.0.0.1` 启动临时 HTTPS 网盘和 HTTP、HTTPS 模型模拟服务，使用合成数据和临时测试证书。离线测试 `.\test.ps1 -Offline` 使用内存模拟网盘。测试在桌面 JVM 上运行，不请求通知权限。Android Keystore、通知交付、系统调度和厂商后台限制需要在设备上另外验证。

- `tests/CaptureCheck.java` 覆盖补查时间范围、来源许可、暂停隔离、去重和前台计数。`tests/RuleCheck.java` 覆盖新规则、六家银行示例、保护、过滤词编辑、人工核对和重复识别。`tests/TraceCheck.java` 覆盖兼容规则、字段、脱敏、模拟隔离、序列化与轮换。仍需在实际手机上验证推送。

## 桌面只读工具

只构建桌面工具时，准备好 JDK 17 并设置 `JAVA_HOME` 即可。在仓库根目录执行以下命令。

~~~powershell
.\reader.ps1
& "$env:JAVA_HOME\bin\java.exe" -jar .\build\LeafReader.jar
~~~

[桌面端](../desktop/Reader.java) 可读取本机文件和 WebDAV 账本。它只用 GET 访问远程账本，不保存登录凭据，导出 CSV 时拒绝覆盖已有文件。

## 代码结构

- `src/io/leaf/bills/` 下的 Book 处理匹配和导出，Bills 解析文件，Dav 负责同步。Vault 管理本机加密存储，Capture 是通知监听服务，SyncJob 是系统定时任务。Main 承载手机界面，Page 定义底部导航和子页归属，Theme、Icons 与 Ui 提供浅色/深色双主题令牌、纯原生矢量图标与统一界面组件。
- 同目录的 Stats 汇总正式流水，StatsPage 和 StatsCharts 展示统计与图表，StatsDemo 提供只读示例。Categories 匹配分类记忆和关键词，CategoryMemory 校验和编解码分类记忆。相关测试见 `tests/StatsCheck.java` 和 `tests/CategoryCheck.java`。
- `settings/io/leaf/bills/` 集中维护安卓设置。SettingsPage 组织首页和子页，CaptureSettings 管理自动记账与通知权限，SyncSettings 提供 WebDAV 连接、同步与备份操作，RuleSettings 管理识别规则，Monitor 展示通知诊断。通知采集、模拟和设置界面共用 NotificationPreferences。构建脚本将 `src/` 和 `settings/` 作为同一 Java 包的两个源码根目录。
- 设置目录下的 CategorySettings 管理智能分类开关和本机记忆，CategoryEditor 为手工记账和核对入账提供分类建议。
- 同目录的 AiForm 和 AiAssist 管理模型连接、预览和建议。源目录 `src/io/leaf/bills/` 下的 AiPrompt 处理脱敏与结果校验，AiClient 负责连接配置与请求。相关测试见 `tests/AiPromptCheck.java` 和 `tests/AiClientCheck.java`。

## 依赖与许可

- 本地 JSON 流式读取使用 Gson 2.14.0，电脑端同时打包 Error Prone 2.48.0 的 CheckReturnValue 注解。依赖来自本机 Apache Maven 分发包，均以 Apache 2.0 许可提供，见 [lib 目录](../lib/)。
- `lib/zip4j.jar` 是 Maven Central 的 net.lingala.zip4j:zip4j:2.12.0。SHA-256 为 952CB751CD8EA7EC0397EDC598BA8C9C772BDB4AB8CAF4AA36F32653F0CE8CFA。项目见 [Zip4j](https://github.com/srikanth-lingala/zip4j)，作者 Srikanth Reddy Lingala。见 [Apache 2.0 许可证](../lib/LICENSE-2.0.txt)。本项目不修改该库的源码。

## GitHub 更新与发布

检查会读取最近 30 条公开发布记录，按数字逐段比较版本，忽略草稿、预发布和独立采样工具的标签。API 限流或不可用时尝试从 GitHub 的最新正式版跳转读取版本。此时可能没有更新说明、文件大小或摘要。仅从该仓库下载匹配版本的 APK，大小上限 64 MiB。下载后如有 GitHub SHA-256 摘要则核对，另检查包名、版本名、更高的版本代码和与当前安装一致的签名。所选安装器仅获临时授权读取本次 APK。

发布新版时，递增 `AndroidManifest.xml` 的 `versionCode` 和 `versionName`，用原签名构建。例如版本 `1.11` 使用正式 Release 标签 `v1.11`，上传 `Qingye-1.11.apk` 并设置为最新正式版。仅推送提交或标签无法触发更新。采样工具请使用 `sampler-v1.2` 等独立标签，避免将其设为仓库最新正式版。不要上传签名材料。
