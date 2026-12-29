# 青叶账本项目指引

本指引适用于青叶账本 Git 仓库。用中文与用户沟通并撰写提交说明。修改前先读相关源码和测试，产品行为见 `README.md`，手机操作说明见 `guide.html`。

## 项目结构

本机仓库根目录为 `D:\QingyeLedger\work\Ledger`。项目用 PowerShell 脚本和 JDK 17 构建，源码兼容 Java 8。安卓包名、版本和 API 级别以 `AndroidManifest.xml` 为准。

安卓与共享代码位于 `src/io/leaf/bills/`，安卓设置页集中在 `settings/io/leaf/bills/`。两个源码目录使用同一个 Java 包，`build.ps1` 会一起编译。

| 修改范围 | 主要入口 |
| --- | --- |
| 安卓界面、底部「月度账本」「统计」「设置」导航与资源 | `Main.java`、`Page.java`、`ReviewPanel.java` 和根目录 `res/` |
| 月度与年度统计、趋势和分类明细 | `src/io/leaf/bills/` 下的 `Stats.java` 汇总数据，`StatsPage.java`、`StatsCharts.java` 展示统计，`StatsDemo.java` 提供示例 |
| 智能分类与本机记忆 | `src/io/leaf/bills/` 下的 `Categories.java`、`CategoryMemory.java` 处理分类和记忆格式，`settings/io/leaf/bills/` 下的 `CategorySettings.java` 管理设置和记忆，`CategoryEditor.java` 为记账和核对表单提供建议 |
| AI 辅助分类 | `settings/io/leaf/bills/` 下的 `AiForm.java` 管理连接表单，`AiAssist.java` 管理预览、确认、建议和历史流水入口。`src/io/leaf/bills/` 下的 `AiPrompt.java` 处理脱敏和响应校验，`AiClient.java` 管理连接配置与网络请求。本地 HTTP 例外见 `res/xml/network_security_config.xml` |
| 设置首页、自动记账、云端同步、识别规则与通知诊断 | `settings/io/leaf/bills/` 下的 `SettingsPage.java`、`CaptureSettings.java`、`SyncSettings.java`、`RuleSettings.java`、`Monitor.java`，通知偏好由 `NotificationPreferences.java` 读写 |
| 通知采集、识别、人工核对 | `Capture.java` → `Rules.java` → `Inbox.java` 或 `Book.java` |
| 本机加密存储和诊断 | `Vault.java`、`Diagnostics.java`、`Trace.java` |
| 流水模型、账单导入与去重 | `Book.java`、`Bills.java` |
| WebDAV 传输、JSON 合并与后台任务 | `Dav.java`、`Direct.java`、`SyncJob.java` |

电脑端只读工具入口为 `desktop/Reader.java`，与安卓端共用账本和同步代码。`lib/` 保存构建依赖及其许可证。新增共享类时检查 `test.ps1` 和 `reader.ps1` 的显式编译清单，保持共享代码可在桌面 JVM 上运行。

## 本机测试与构建

从仓库根目录执行以下 PowerShell 命令。其他机器按实际安装位置调整 JDK 和 Android SDK 路径。

```powershell
$env:JAVA_HOME = 'G:\JAVA'
.\test.ps1
```

- 完整测试使用合成数据、临时证书和 `127.0.0.1` 上的 HTTPS 网盘与 HTTP、HTTPS 模型模拟服务。`.\test.ps1 -Offline` 可用于快速检查，不覆盖完整的网络测试。不要使用用户的真实网盘、账单、支付通知或模型密钥做测试。
- `tests/Check.java` 是测试入口。统计和本机分类用 `StatsCheck.java`、`CategoryCheck.java`，AI 请求和分类结果用 `AiClientCheck.java`、`AiPromptCheck.java`，通知规则和诊断用 `RuleCheck.java`、`TraceCheck.java`，同步用 `DirectCheck.java`、`WebCheck.java`。修复问题时补充能复现该问题的测试。
- 电脑端执行 `.\reader.ps1`，生成 `build/LeafReader.jar`。安卓端使用下方命令，生成 `build/Leaf.apk`。改到两端共用的代码时，验证两端构建。
- 桌面测试无法验证手机通知送达、Android Keystore 或系统后台调度。报告中区分模拟测试和真机结果。

本机发布构建沿用原签名。`build.ps1` 在密钥不存在时会生成新密钥。覆盖升级前先确认签名文件齐全，缺失时停止该构建，避免更换签名。

```powershell
if (!(Test-Path -LiteralPath '..\signing\ledger.p12') -or
    !(Test-Path -LiteralPath '..\signing\local-signing.txt')) {
    throw '缺少原签名文件，请检查签名目录。'
}
.\build.ps1 -BuildTools '..\sdk\android-15' -AndroidJar '..\sdk\android-35\android.jar' -KeyDir '..\signing'
```

## 修改时保护的数据与行为

- 涉及交易金额时，内部按整数分处理，原账本 JSON 使用元。按 `Asia/Shanghai` 处理记账日期，保留原始 ID、毫秒创建时间、预算和未知字段。检查 JSON 与 CSV 重复导入时是否多记。
- 月度和年度统计只汇总可见的正式流水，排除暂记通知、待人工核对项和已隐藏记录。支出按原额计算，收入不含退款，结余为收入加退款减支出。示例数据仅在内存中只读展示，不写入账本、导出或同步。
- 本机自动推荐默认开启，已有明确分类优先。原分类笼统或缺失时，先匹配同方向的本机分类记忆，再按关键词推荐。推荐仅用于已有流水的显示和统计，不改写原记录、导出和同步内容。保存记账或核对表单时使用用户确认的分类。分类记忆仅在本机加密保存，关闭推荐后保留。
- AI 辅助分类默认关闭，需手动配置启用。默认仅本机未匹配时提供入口。每笔请求由用户主动触发，预览的收支方向和脱敏文字须与实际发送的交易内容一致，确认后才调用模型。离线示例不联网，测试连接仅发送虚构样例。模型自评把握度低于 80% 时提示复核，「其他」不可直接采用。历史建议经用户确认后仅保存为本机分类记忆。
- AI 配置单独在本机加密保存，不随账本同步。仅相同服务商和相同地址可沿用密钥。DeepSeek 地址固定，自定义 API 仅用 HTTPS，禁止跟随跳转。本地模型不发送密钥，HTTP 仅限 `localhost`、`127.0.0.1` 和安卓模拟器访问电脑的 `10.0.2.2`。
- 保持通知采集、识别和诊断分离。验证码和密码保护独立于过滤词。银行来源和诊断默认关闭。人工核对项在确认前不计入正式收支，不导出或同步。诊断日志只留本机。
- WebDAV 支持自定义地址和坚果云预设。明文 JSON 和加密副本独立处理。保留条件写入、冲突检查与写后校验。解密失败时停止该次同步，避免回退到明文写入。
- 使用说明、配置或文件格式变化时，同步更新相关文档。打包源码时排除签名材料、真实凭据、个人数据和构建目录。

## 完成代码修改后自动提交

用户已授权在本仓库进行本地提交。每次完成一项代码修改后，由执行任务的助手依次完成以下步骤，无需再次询问是否提交。

1. 开工时检查当前分支、工作区和暂存区，区分原有改动与本次任务的改动。
2. 在项目根目录运行完整测试 `.\test.ps1`，确认进程成功退出且输出 `TOTAL PASS`。涉及安卓应用或电脑端工具的改动还应运行相应的构建和针对性检查。测试后如再次修改代码，重新验证最终版本。
3. 若测试或相关构建失败，先修复并复测。若仍有失败或无法完成验证，保留改动并说明原因，暂不提交。
4. 验证通过后，审阅差异，只暂存本次任务的文件或相关代码块。保留用户其他修改及暂存状态。不要提交签名密钥、口令、个人账单、诊断日志或构建产物。
5. 核对待提交内容后自动在当前本地分支提交。用中文撰写提交说明，标题简洁概括实际变化，正文说明修改原因、具体行为和影响范围，并列出实际执行的测试、结果及未覆盖的验证。没有相关变更时不创建空提交。
6. 提交后检查最新提交及工作区状态，向用户报告短提交哈希、变更摘要、测试结果和剩余改动。除非另有明确要求，不推送远程，不自动创建或移动版本标签。
