package io.leaf.bills;

import java.io.*;
import static io.leaf.bills.Check.ok;

final class ReplayCheck {
    private static final String PAY = "{\"version\":1,\"pkg\":\"com.tencent.mm\","
        + "\"posted\":1798100000123,\"received\":1798100000124,\"group\":false,\"hidden\":false,"
        + "\"title\":\"微信支付\",\"text\":\"支付成功 12.50 元，商户：合成商户\","
        + "\"big\":\"\",\"extra\":\"\",\"event\":\"posted\",\"key\":\"do-not-print\"}";

    private static String run(String data, boolean banks, boolean strict, boolean success) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PrintStream output = new PrintStream(bytes, true, "UTF-8")) {
            boolean result = Replay.run(new BufferedReader(new StringReader(data)), output, banks, strict);
            ok(result == success, "replay exit status");
        }
        return bytes.toString("UTF-8");
    }

    static void run() throws Exception {
        Sample refund = Sample.capture(Book.ALIPAY, "支付宝", 5, 1798100000123L, 1798100000876L, false, false,
            true, "支付宝", "摘要", "", "退款到账 8.80 元", java.util.Collections.emptyList());
        String exported = run(refund.exportLine(), false, false, true);
        ok(exported.contains("暂记 1") && exported.contains("退款") && exported.contains("8.80 元"),
            "replay exported snapshot with refund in extra field");
        refund.event = "recovered";
        ok(exported.equals(run(refund.exportLine(), false, false, true)), "replay recovered samples without changing verdict");
        String bank = PAY.replace(Book.WECHAT, "cmb.pb");
        String grouped = PAY.replace("\"group\":false", "\"group\":true");
        String unknown = PAY.replace(Book.WECHAT, "private.package");
        String hidden = PAY.replace("\"hidden\":false", "\"hidden\":true").replace("12.50", "56.78");
        String sensitive = PAY.replace("\"extra\":\"\"", "\"extra\":\"验证码 785629\"");
        String samples = String.join("\n", PAY, grouped, bank, unknown, hidden, sensitive);
        String report = run(samples, false, false, true);
        ok(report.contains("暂记 1") && report.contains("待核对 1") && report.contains("跳过 4")
            && report.contains("支出") && report.contains("12.50 元"), "replay default totals and amount");
        ok(report.contains("分组摘要") && report.contains("未启用该通知来源")
            && report.contains("未支持") && report.contains("已隐藏"), "replay reasons by source and visibility");
        ok(!report.contains("合成商户") && !report.contains("private.package") && !report.contains("do-not-print")
            && !report.contains("785629") && !report.contains("56.78")
            && report.split("12\\.50 元", -1).length == 3, "replay keeps private fields and hidden amounts out of output");
        String strict = run(PAY + "\n" + grouped + "\n" + bank, true, true, true);
        ok(strict.contains("暂记 1") && strict.contains("待核对 1") && strict.contains("跳过 1")
            && strict.contains("银行动账") && strict.contains("支出"), "replay strict and bank switches");
        String errors = run(String.join("\n", "sensitive-invalid-input", PAY + "{}", PAY.replace("\"version\":1", "\"version\":2"),
            PAY.replace("\"hidden\":false", "\"hidden\":true,\"hidden\":false"),
            PAY.replace("\"group\":false", "\"group\":\"false\""), PAY), false, false, false);
        ok(errors.contains("格式错误 5") && errors.contains("暂记 1") && !errors.contains("sensitive-invalid-input"),
            "replay skips bad format, duplicate controls and wrong field types without echoing input");
        ok(run("", false, false, false).contains("没有样本"), "empty replay file");
    }
}
