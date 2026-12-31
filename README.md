<p align="center">
  <img src="docs/images/leaf.png" width="88" alt="青叶账本图标">
</p>

<h1 align="center">青叶账本</h1>

<p align="center">Android 本地记账应用。平时随手记，月底用微信、支付宝账单核对。</p>

<p align="center">
  <a href="https://github.com/sky8701-1/QingyeLedger/releases/download/v1.11/Qingye-1.11.apk"><strong>下载 APK · 1.11</strong></a> ·
  <a href="docs/user-guide.md">使用指南</a> ·
  <a href="https://github.com/sky8701-1/QingyeLedger/releases/tag/v1.11">版本说明</a>
</p>

## 记账与核对

| 月度账本 | 记一笔 | 确认入账 |
| :---: | :---: | :---: |
| [<img src="docs/images/ledger.png" alt="月度收支、退款与待核对流水" width="250">](docs/images/ledger.png) | [<img src="docs/images/entry.png" alt="根据午餐备注推荐餐饮分类" width="250">](docs/images/entry.png) | [<img src="docs/images/confirm.png" alt="核对微信付款的时间、金额和分类" width="250">](docs/images/confirm.png) |

支持 **Android 9 及以上**。安装后就能手动记账，也可以直接导入历史账单。

1. **记一笔**　点账本右下角的「记一笔」，填金额和备注。应用会根据常用商户和关键词推荐分类，你也可以改好后让它记住。
2. **核对付款**　在「设置 → 自动记账」授权通知访问后，微信、支付宝的付款和退款可以暂记。比如图中这杯 23.50 元的咖啡，点「待核对」打开流水，核实后点「确认入账」。
3. **导入对账**　点右上角「导入」，选择平台导出的个人对账文件。预览时可以看到自动去重的笔数，匹配后保留已确认流水的分类和备注。

同一账本保留原通知时，应用会逐笔匹配同平台、同方向、同金额且时间相差不超过 3 分钟的通知和订单。连续多笔同额付款时，请再核对商户和合计。[查看核对规则](docs/auto-billing.md)

## 收支统计

| 月度趋势 | 分类占比 | 年度趋势 |
| :---: | :---: | :---: |
| [<img src="docs/images/monthly.png" alt="按日查看支出和上月对比" width="250">](docs/images/monthly.png) | [<img src="docs/images/categories.png" alt="购物、餐饮等支出分类占比" width="250">](docs/images/categories.png) | [<img src="docs/images/yearly.png" alt="深色主题下的年度结余与每月支出" width="250">](docs/images/yearly.png) |

在「统计」里滑动图表查看某天或某个月的金额，点分类就能查到具体流水。退款单列，待核对的记录暂不计入收支。

*以上截图来自 Android 15 模拟器，使用虚构的商户和收支数据。*

## 数据与隐私

账本在本机加密保存。手动记账和导入文件无需通知权限。可选用 WebDAV 同步到自己的网盘，也可导出 CSV 在电脑上查看。CSV 为明文，请妥善保管。

智能分类默认使用本机规则。AI 辅助默认关闭，启用后可先预览要发送的内容，再决定是否提交给所选模型。

[同步与备份](docs/webdav.md) · [智能分类](docs/ai.md) · [隐私说明](docs/privacy.md) · [常见问题](docs/faq.md) · [开发与构建](docs/development.md)

## 独立工具

[青叶通知采样](sampler/README.md) 用于排查手机清理后台后能否收到通知。它有独立的安装包和使用指南，日常记账无需安装。
