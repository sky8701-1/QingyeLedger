package io.leaf.bills;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Arrays;
import static io.leaf.bills.Check.ok;

final class SampleCheck {
    static Sample sample(String pkg, String title, String text, String big, String... other) {
        return Sample.capture(pkg, "测试应用", 10, 1798100000123L, 1798100000521L, false, true,
            false, title, text, big, "", Arrays.asList(other));
    }

    static void run() throws Exception {
        recovery();
        Sample novel = sample("demo.weather", "明日天气", "多云\n转晴", "15°C", "上海", "体感舒适");
        ok(novel.matches("demo.weather", "weather") && novel.matches("", "多云")
            && novel.matches("", "体感") && novel.matches("", "测试应用")
            && !novel.matches("demo", ""), "sampler accepts and filters arbitrary apps and fields");
        JsonObject row = JsonParser.parseString(novel.exportLine()).getAsJsonObject();
        ok(row.get("version").getAsInt() == 1 && row.get("pkg").getAsString().equals("demo.weather")
            && row.get("event").getAsString().equals("posted") && row.get("id").getAsInt() == 10
            && row.get("ongoing").getAsBoolean() && row.get("received").getAsLong() - row.get("posted").getAsLong() == 398
            && row.get("masked").getAsBoolean() && !novel.exportLine().contains("\n"), "one versioned JSON line per callback");
        Sample round = Sample.decode(novel.encode());
        ok(round.exportLine().equals(novel.exportLine()) && round.extra.equals("上海  /  体感舒适"), "sample storage roundtrip");
        for (String s : new String[]{"验\u200b证码", "ＯＴＰ", "PIN", "口 令", "密码", "verification code", "动态口令"}) {
            Sample secret = sample("demo", "私人通知", "345678", "付款 50 元", s);
            ok(secret.hidden && secret.title.isEmpty() && secret.text.isEmpty() && secret.big.isEmpty()
                && secret.extra.isEmpty() && !secret.exportLine().contains("345678")
                && !secret.matches("", "私人通知"), "sampler protects all fields " + s);
        }
        String longText = String.join("", java.util.Collections.nCopies(1700, "文"));
        for (String code : new String[]{"Your code is 4912", "4912 is your code", "Use co\u200bde ４９１２", "４９１２"}) {
            ok(sample("demo", "账户", code, "").hidden, "additional code formats suppressed");
        }
        ok(sample("demo", "验", "证", "码 788484").hidden &&
            sample("demo", "通知", longText + "密码", "", "示例").hidden &&
            sample("demo", "通知", "788484", "", longText, "OTP").hidden,
            "sampler checks split and late markers before clipping");
        Sample clipped = sample("demo", "通知", longText, "", longText);
        ok(clipped.truncated && clipped.text.length() == 1600 && clipped.extra.length() == 400, "clipping is visible");
        Sample pay = Sample.capture(Book.WECHAT, "微信", 33, 1798100000123L, 1798100000789L, false, false,
            true, "微信支付", "通知摘要", "", "支付成功 12.50 元，商户：星河超市", Arrays.asList("辅助字段"));
        ok(pay.event.equals("snapshot") && pay.extra.startsWith("支付成功") && pay.verdict().contains("12.50"), "active notification uses real parser and latest message");
        Sample grouped = Sample.capture(Book.ALIPAY, "支付宝", 7, 1798100000123L, 1798100000789L, true, false,
            false, "支付宝", "付款成功 5 元", "", "", Arrays.asList());
        ok(grouped.verdict().contains("核对") && grouped.group, "group status is replayed");
        Sample mask = sample("demo", "尾号1234", "余额 987.65，张三 13500001111", "a@example.org", "https://example.org/token");
        String out = mask.exportLine();
        ok(!out.contains("1234") && !out.contains("987.65") && !out.contains("13500001111")
            && !out.contains("example.org") && mask.text.contains("13500001111"), "export masks identifiers without changing local samples");
        ok(!sample("other", "标题", "", "").verdict().isEmpty()
            && sample("other", "", "", "").text.isEmpty(), "unlisted sources and empty fields remain diagnosable");
    }

    static void recovery() throws Exception {
        long now = 1798100000123L;
        Recovery.LiveCount session = new Recovery.LiveCount();
        ok(!session.saved("snapshot", now) && !session.saved("recovered", now)
            && session.count == 0 && session.last == 0, "exclude snapshots and recovery from live receipts");
        ok(session.saved("posted", now) && !session.saved("recovered", now + 1)
            && session.count == 1 && session.last == now, "only live saves advance the receipt timestamp");
        ok(session.saved("posted", now) && session.count == 2 && new Recovery.LiveCount().count == 0,
            "count tied live commits separately and reset for each foreground session");
        ok(Recovery.retryDelay(0) == Recovery.COOLDOWN && Recovery.retryDelay(1) == 60_000
            && Recovery.retryDelay(2) == 120_000 && Recovery.retryDelay(3) < 0,
            "back off and stop extra foreground checks after three unanswered rebinds");
        ok(Recovery.waitMillis(false, true, false, -1, now) < 0
            && Recovery.waitMillis(true, false, false, -1, now) < 0
            && Recovery.waitMillis(true, true, true, -1, now) < 0,
            "do not request a bind while paused, unauthorized or already connected");
        ok(Recovery.waitMillis(true, true, false, -1, now) == 0
            && Recovery.waitMillis(true, true, false, now - 2, now) == Recovery.COOLDOWN - 2
            && Recovery.waitMillis(true, true, false, now - Recovery.COOLDOWN, now) == 0,
            "request on disconnect and rate limit duplicate triggers");
        ok(Recovery.waitMillis(true, true, false, now, 10) == 0
            && Recovery.PERIOD >= 900000, "elapsed clock reset and supported periodic interval");
        ok(!Recovery.eligible(0, now, now) && !Recovery.eligible(now, now - 1, now)
            && !Recovery.eligible(now, now + 1, now) && !Recovery.eligible(now, 0, now)
            && !Recovery.eligible(now + 1, now, now), "exclude pre-session, pre-resume and invalid posts");
        ok(Recovery.eligible(now - 2, now, now) && Recovery.eligible(now, now, now),
            "active new and tied notifications remain eligible");
        String token = Recovery.token("private-tag-A", now);
        ok(token.equals(Recovery.token("private-tag-A", now)) && !token.contains("private-tag")
            && !token.equals(Recovery.token("private-tag-B", now))
            && !token.equals(Recovery.token("private-tag-A", now + 1)),
            "same event is stable across restarts, distinct tags and updates survive");
        Sample recovered = sample(Book.ALIPAY, "支付宝", "验证码 556688", "");
        recovered.event = "recovered";
        String masked = Sample.decode(recovered.encode()).exportLine();
        ok(masked.contains("\"event\":\"recovered\"") && masked.contains("\"hidden\":true")
            && !masked.contains("556688"), "recovered record uses normal secret suppression and export format");
    }
}
