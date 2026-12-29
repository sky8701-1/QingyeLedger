package io.leaf.bills;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** One listener event. Never serializes an Android Bundle, notification key or intent. */
final class Sample {
    private static final Gson JSON = new Gson();
    private static final Pattern CODE = Pattern.compile(
        "(?i)一次性密钥|动态令牌|提取码|取货码|登录代码|\\b(?:login|auth|sign.in|one.time)\\s*(?:code|pass)\\b"
        + "|\\bcode\\b.{0,15}\\d{4,8}|\\d{4,8}.{0,20}\\bcode\\b|^\\s*\\d{4,8}\\s*$");
    transient long row;
    String pkg, app, event, title = "", text = "", big = "", extra = "";
    int id;
    long posted, received;
    boolean group, ongoing, hidden, truncated, unreadable;

    private static boolean sensitive(String value) {
        if (value.isEmpty()) return false;
        String plain = Normalizer.normalize(value, Normalizer.Form.NFKC).replaceAll("\\p{Cf}", "");
        return Book.SECRET.matcher(plain).find() || CODE.matcher(plain).find();
    }

    static Sample capture(String pkg, String app, int id, long posted, long received, boolean group,
                          boolean ongoing, boolean snapshot, String title, String text, String big,
                          String latest, List<String> lines) {
        Sample s = new Sample();
        s.pkg = pkg;
        s.app = Book.clean(app, 80);
        s.id = id;
        s.posted = posted;
        s.received = received;
        s.group = group;
        s.ongoing = ongoing;
        s.event = snapshot ? "snapshot" : "posted";

        // Check the full selected fields, including those beyond the parser's length limits.
        StringBuilder combined = new StringBuilder(title).append(text).append(big).append(latest);
        boolean secret = sensitive(title) || sensitive(text) || sensitive(big) || sensitive(latest);
        for (String line : lines) {
            combined.append(line);
            secret |= sensitive(line);
        }
        if (secret || sensitive(combined.toString())) {
            s.hidden = true;
            return s;
        }

        StringBuilder aux = new StringBuilder();
        for (String line : lines) {
            if (line.isEmpty()) continue;
            if (aux.length() >= 1200) { s.truncated = true; break; }
            if (aux.length() > 0) aux.append("  /  ");
            aux.append(s.clip(line, 400));
        }
        String h = s.clip(title, 1600), body = s.clip(text, 1600), expanded = s.clip(big, 1600);
        String last = s.clip(latest, 1600);
        String other = aux.toString();
        if (!last.isEmpty() && !expanded.contains(last) && !body.contains(last))
            other = (last + " " + other).trim();
        Rules.Input in = new Rules.Input(pkg, "", posted, received, h, body, expanded, s.clip(other, 1600), group);
        s.hidden = in.privateText;
        s.title = in.title;
        s.text = in.text;
        s.big = in.big;
        s.extra = in.extra;
        return s;
    }

    private String clip(String value, int limit) {
        if (value.length() <= limit) return value;
        truncated = true;
        return value.substring(0, Character.isHighSurrogate(value.charAt(limit - 1)) ? limit - 1 : limit);
    }

    boolean matches(String source, String keyword) {
        if (!source.isEmpty() && !source.equals(pkg)) return false;
        if (keyword.isEmpty()) return true;
        String q = keyword.toLowerCase(Locale.ROOT);
        for (String v : new String[]{pkg, app, title, text, big, extra})
            if (v.toLowerCase(Locale.ROOT).contains(q)) return true;
        return false;
    }

    String verdict() {
        if (hidden) return "敏感通知，未保存文字";
        if (unreadable) return "字段读取失败，仅保留来源和时间等信息";
        if (Rules.source(pkg) == null) return "账本尚未支持此应用";
        Rules.Config config = new Rules.Config();
        boolean bank = Rules.BANKS.containsKey(pkg);
        if (bank) config.banks.add(pkg);
        Rules.Input in = new Rules.Input(pkg, "sample", posted, received, title, text, big, extra, group);
        Book.Probe p = Rules.analyze(in, config);
        return (bank ? "模拟开启银行后 · " : "") + (p.pending ? "待核对" : p.row == null ? "跳过" : "暂记")
            + (p.fen > 0 ? "  ¥" + Book.money(p.fen) : "") + "\n" + p.reason;
    }

    byte[] encode() { return JSON.toJson(this).getBytes(StandardCharsets.UTF_8); }
    static Sample decode(byte[] data) { return JSON.fromJson(new String(data, StandardCharsets.UTF_8), Sample.class); }

    String exportLine() {
        JsonObject out = new JsonObject();
        out.addProperty("version", 1);
        out.addProperty("event", event);
        out.addProperty("pkg", pkg);
        out.addProperty("app", Trace.mask(app));
        out.addProperty("id", id);
        out.addProperty("posted", posted);
        out.addProperty("received", received);
        out.addProperty("group", group);
        out.addProperty("ongoing", ongoing);
        out.addProperty("hidden", hidden);
        out.addProperty("unreadable", unreadable);
        out.addProperty("masked", true);
        out.addProperty("truncated", truncated || title.length() > 1200 || text.length() > 1200
            || big.length() > 1200 || extra.length() > 1200);
        out.addProperty("title", Trace.mask(title));
        out.addProperty("text", Trace.mask(text));
        out.addProperty("big", Trace.mask(big));
        out.addProperty("extra", Trace.mask(extra));
        return JSON.toJson(out);
    }
}
