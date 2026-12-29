package io.leaf.bills;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Build;
import android.widget.*;
import java.io.IOException;
import java.net.URI;
import java.util.*;
import java.util.function.Consumer;

/** No background classification. The send dialog previews exactly the user message. */
final class AiAssist {
    private static final String FILE = "ai_category";
    private static final String[] PROVIDERS = {"DeepSeek", "自定义 API", "本地模型"};
    private final Main a;
    private final CategorySettings categories;
    AiClient.Config saved;

    AiAssist(Main a, CategorySettings categories) { this.a = a; this.categories = categories; }

    static AiClient.Config read(Context app) {
        try { return AiClient.Config.decode(Vault.read(app, FILE)); }
        catch (Exception e) { return null; }
    }

    private boolean emulator() {
        return "ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE);
    }

    String localBase() {
        return emulator() ? AiClient.LOCAL_BASE : "http://127.0.0.1:11434/v1";
    }

    void validate(AiClient.Config c) throws IOException {
        c.validate();
        if (c.provider == AiClient.LOCAL && !emulator() && "10.0.2.2".equals(URI.create(c.endpoint()).getHost()))
            throw new IOException("10.0.2.2 仅供安卓模拟器访问电脑。手机请使用 127.0.0.1 或自定义 HTTPS 服务。");
    }

    boolean active() {
        return saved != null && saved.enabled && categories.enabled() && !categories.failed;
    }

    private String status() {
        if (saved == null) return "配置读取失败";
        if (!saved.enabled) return "未开启";
        return (active() ? "已开启" : "已暂停") + "  ·  " + PROVIDERS[saved.provider];
    }

    void entry() {
        LinearLayout p = Ui.listCard(a, a.content);
        SettingsPage.navRow(a, p, Icons.Kind.SPARKLE, a.t.tint, a.t.tintInk, "AI 辅助分类",
            status() + " · 每次发送前均由你预览确认", () -> a.go(Page.AI));
    }

    void show() {
        LinearLayout p = Ui.heroCard(a, a.content);
        a.txt(p, status(), 20, a.t.heroInk, true);
        a.gap(p, 6);
        int heroBtnBg = a.t.dark ? a.t.primary : a.t.surface;
        int heroBtnFg = a.t.dark ? a.t.onPrimary : a.t.primary;
        if (saved == null) {
            a.txt(p, "无法打开本机配置，AI 请求已停用。", 13, a.t.heroSub, false);
            a.gap(p, 14);
            a.fill(p, a.button("重新读取", heroBtnBg, heroBtnFg, () -> a.refresh(true)));
            clearButton();
            return;
        }
        AiClient.Config current = saved;
        a.txt(p, current.enabled ? current.model : "DeepSeek   /   自定义 API   /   本地模型", 13, a.t.heroSub, false);
        a.gap(p, 14);
        a.fill(p, a.button(current.enabled ? "编辑连接" : "配置模型", heroBtnBg, heroBtnFg, () -> new AiForm(a, this).show(current)));
        if (current.enabled || current.provider != AiClient.DEEPSEEK || !current.key.isEmpty()) {
            a.gap(p, 8);
            LinearLayout line = a.box(true);
            a.fill(p, line);
            a.weight(line, a.button("测试连接", a.t.heroPill, a.t.heroInk, () -> test(withEnabled(current, true))));
            a.gap(line, 8);
            a.weight(line, a.button(current.enabled ? "暂停使用" : "恢复使用", a.t.heroPill, a.t.heroInk,
                () -> save(withEnabled(current, !current.enabled))));
        }

        p = Ui.card(a, a.content);
        a.txt(p, "先查本机，再问模型", 17, a.t.ink, true);
        a.hint(p, current.onlyUnknown
            ? "先使用分类记忆和关键词。未匹配时，记账或核对表单会显示「AI 推荐」。"
            : "已有明确分类和本机记忆优先。即使关键词已匹配，也可以点「AI 推荐」再核对一次。");
        if (!categories.enabled() || categories.failed)
            a.hint(p, "请先在智能分类中开启自动推荐，并确认本机记忆可用。");
        a.hint(p, "仅发送你确认的脱敏文字和收支方向。模型可能判断错误，采纳前请核对。");
        a.gap(p, 12);
        a.fill(p, Ui.btnTonal(a, "查看离线示例", this::example));

        p = Ui.card(a, a.content);
        a.txt(p, "历史流水", 17, a.t.ink, true);
        a.hint(p, "列出最近 30 个可推荐的商户或备注。逐笔预览，确认后可保存为本机分类记忆，原始账单保持不变。");
        if (active()) a.action(p, "查看待分类流水", this::history);
        else a.hint(p, "启用后可查看待分类流水。");

        a.hint(a.content, "API Key 仅在本机加密保存，不参与同步。远程服务可能按请求计费。");
        if (current.enabled || current.provider != AiClient.DEEPSEEK || !current.key.isEmpty()) clearButton();
    }

    private AiClient.Config withEnabled(AiClient.Config c, boolean enabled) {
        return new AiClient.Config(c.provider, c.base, c.model, c.key, enabled, c.onlyUnknown);
    }

    private void clearButton() {
        a.gap(a.content, 12);
        a.fill(a.content, Ui.btnDanger(a, "清除 AI 配置", () -> Ui.showDialog(a, Ui.dialogBuilder(a)
            .setTitle("清除 AI 配置？")
            .setMessage("将移除本机保存的地址、模型和 API Key。分类记忆和账本会保留。")
            .setNegativeButton("取消", null)
            .setPositiveButton("清除", (d, i) -> a.run(Vault.IO, "清除配置", () -> {
                Vault.save(a.app, FILE, AiClient.Config.decode(null).encode());
                return "已清除 AI 配置";
            })), false)));
    }

    void save(AiClient.Config config) {
        try { validate(config); } catch (IOException err) { a.dialog("检查模型配置", err.getMessage()); return; }
        a.run(Vault.IO, "保存模型配置", () -> {
            Vault.save(a.app, FILE, config.encode());
            return config.enabled ? "模型配置已保存" : "已暂停 AI 辅助分类";
        });
    }

    private void secure(AlertDialog.Builder b) {
        Ui.showDialog(a, b, true);
    }

    private AiPrompt sample() throws IOException {
        return AiPrompt.prepare("青叶宠物店", "猫粮 38.20 元", false);
    }

    private void example() {
        try {
            secure(Ui.dialogBuilder(a).setTitle("离线示例  ·  不联网")
                .setMessage("虚构交易\n青叶宠物店 · 猫粮 38.20 元\n\n发送前预览\n" + sample().preview()
                    + "\n\n示例建议  ·  宠物\n这是预设演示。实际使用时，请先核对模型建议，再决定是否采用。")
                .setPositiveButton("知道了", null));
        } catch (IOException ex) { a.dialog("示例不可用", ex.getMessage()); }
    }

    void test(AiClient.Config draft) {
        try { confirm(draft, sample(), null); }
        catch (IOException e) { a.dialog("无法测试", e.getMessage()); }
    }

    void request(String party, String note, boolean income, Consumer<String> apply) {
        if (!active()) { a.toast("请先启用 AI 辅助分类"); return; }
        try { confirm(saved, AiPrompt.prepare(party, note, income), apply); }
        catch (IOException e) { a.dialog("未发送", e.getMessage()); }
    }

    private void confirm(AiClient.Config config, AiPrompt prompt, Consumer<String> apply) throws IOException {
        validate(config);
        boolean testing = apply == null;
        String message = PROVIDERS[config.provider] + "  ·  " + config.model + "\n" + config.endpoint()
            + (testing ? "\n\n仅发送虚构样例\n" : "\n\n将发送以下内容，请检查是否仍含隐私信息\n") + prompt.preview()
            + (config.provider == AiClient.LOCAL ? "\n\n请确认本地服务可信。" : "\n\n内容会交给所选服务处理，可能产生费用。");
        secure(Ui.dialogBuilder(a).setTitle(testing ? "测试连接" : "发送前预览")
            .setMessage(message).setNegativeButton("取消", null)
            .setPositiveButton(testing ? "发送样例" : "发送并分类", (d, i) -> send(config, prompt, apply)));
    }

    private void send(AiClient.Config config, AiPrompt prompt, Consumer<String> apply) {
        if (a.busy) { a.toast("请等待上一项操作完成"); return; }
        if (apply != null && !active()) return;
        a.busy = true;
        ProgressBar progress = Ui.progress(a);
        AlertDialog wait = Ui.showDialog(a, Ui.dialogBuilder(a).setTitle("正在请求分类建议").setView(progress).setCancelable(false), true);
        Vault.NET.execute(() -> {
            try {
                String body = prompt.json(config.model, config.provider == AiClient.DEEPSEEK);
                AiPrompt.Result result = prompt.parse(AiClient.post(config, body));
                a.runOnUiThread(() -> {
                    a.busy = false;
                    if (!a.alive()) return;
                    wait.dismiss();
                    if (apply == null || active()) result(result, apply);
                });
            } catch (Exception e) {
                a.runOnUiThread(() -> {
                    a.busy = false;
                    if (!a.alive()) return;
                    wait.dismiss();
                    a.dialog("未取得建议", e instanceof IOException ? Vault.message(e) : "模型响应异常，请检查连接和模型名称。");
                });
            }
        });
    }

    private void result(AiPrompt.Result result, Consumer<String> apply) {
        boolean uncertain = result.confidence < 0.8 || "其他".equals(result.category);
        String message = "建议分类  ·  " + result.category + "\n模型自评把握度  " + Math.round(result.confidence * 100) + "%";
        if (apply == null) { a.dialog("测试连接成功", message + "\n\n测试使用虚构样例，未写入账本。"); return; }
        AlertDialog.Builder b = Ui.dialogBuilder(a).setTitle(uncertain ? "请仔细核对分类" : "AI 分类建议")
            .setMessage(message + (uncertain ? "\n\n模型没有足够把握，建议手动判断。" : "\n\n请核对建议。采用后仍可修改，保存时生效。"))
            .setNegativeButton("暂不采用", null);
        if (!"其他".equals(result.category))
            b.setPositiveButton(uncertain ? "核对后采用" : "采用建议", (d, i) -> apply.accept(result.category));
        secure(b);
    }

    boolean eligible(Book.Row row) {
        return active() && categories.classifier.allowAi(row, saved.onlyUnknown)
            && !Categories.key(row.party, row.detail, row.income).isEmpty();
    }

    void recommend(Book.Row row) {
        if (!eligible(row)) return;
        String key = Categories.key(row.party, row.detail, row.income);
        request(row.party, row.detail, row.income, value -> categories.edit(key, value));
    }

    private void history() {
        Categories classifier = categories.classifier;
        boolean onlyUnknown = saved.onlyUnknown;
        List<Book.Row> rows = a.visible;
        a.run(Vault.IO, "在本机筛选流水", () -> {
            Set<String> keys = new HashSet<>();
            List<Book.Row> choices = new ArrayList<>();
            for (Book.Row row : rows) {
                if (!classifier.allowAi(row, onlyUnknown)) continue;
                String key = Categories.key(row.party, row.detail, row.income);
                if (key.isEmpty() || keys.contains(key)) continue;
                try { AiPrompt.prepare(row.party, row.detail, row.income); } catch (IOException privateText) { continue; }
                keys.add(key);
                choices.add(row);
                if (choices.size() == 30) break;
            }
            a.runOnUiThread(() -> {
                if (!a.alive() || !active()) return;
                if (choices.isEmpty()) { a.dialog("待分类流水", "暂无符合条件的正式流水。已排除退款、敏感内容和已有分类记忆的商户。"); return; }
                String[] labels = new String[choices.size()];
                for (int i = 0; i < labels.length; i++) {
                    Book.Row row = choices.get(i);
                    labels[i] = Book.stamp(row.time).substring(0, 10) + "  ·  " + row.direction() + "\n" + row.title();
                }
                secure(Ui.dialogBuilder(a).setTitle("选择流水  ·  " + choices.size() + " 项")
                    .setItems(labels, (d, i) -> recommend(choices.get(i))).setNegativeButton("取消", null));
            });
            return null;
        });
    }
}
