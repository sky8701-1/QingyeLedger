package io.leaf.bills;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.HashSet;
import java.util.Set;

/** Replays each sample independently. No ledger, history, credentials or network clients are loaded. */
public final class Replay {
    private static String string(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.STRING) throw new IOException();
        return reader.nextString();
    }

    private static long integer(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.NUMBER) throw new IOException();
        return Long.parseLong(reader.nextString());
    }

    private static Rules.Input parse(String line) throws IOException {
        if (line.length() > 65536) throw new IOException();
        Set<String> seen = new HashSet<>();
        String pkg = null, title = null, text = null, big = null, extra = null;
        Long posted = null, received = null;
        Boolean group = null, hidden = null;
        long version = 0;
        try (JsonReader reader = new JsonReader(new StringReader(line))) {
            reader.setStrictness(Strictness.STRICT);
            reader.setNestingLimit(16);
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                if (!seen.add(name)) throw new IOException();
                switch (name) {
                    case "version": version = integer(reader); break;
                    case "pkg": pkg = string(reader); break;
                    case "posted": posted = integer(reader); break;
                    case "received": received = integer(reader); break;
                    case "group": group = reader.nextBoolean(); break;
                    case "hidden": hidden = reader.nextBoolean(); break;
                    case "title": title = string(reader); break;
                    case "text": text = string(reader); break;
                    case "big": big = string(reader); break;
                    case "extra": extra = string(reader); break;
                    default: reader.skipValue();
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException();
        }
        if (version != 1 || pkg == null || pkg.trim().isEmpty() || hidden == null) throw new IOException();
        if (hidden) return null;
        if (posted == null || received == null || group == null || title == null
            || text == null || big == null || extra == null) throw new IOException();
        return new Rules.Input(pkg, "replay", posted, received, title, text, big, extra, group);
    }

    static boolean run(BufferedReader input, PrintStream out, boolean banks, boolean strict) throws IOException {
        Rules.Config config = new Rules.Config();
        config.loose = !strict;
        if (banks) config.banks.addAll(Rules.BANKS.keySet());
        out.println("离线回放 · " + (strict ? "严格识别" : "宽松识别") + (banks ? " · 含银行" : " · 默认来源"));
        int lines = 0, recognized = 0, pending = 0, skipped = 0, bad = 0;
        String line;
        while ((line = input.readLine()) != null) {
            lines++;
            String prefix = "第 " + lines + " 行  ";
            Rules.Input sample;
            try {
                sample = parse(line);
            } catch (IOException | RuntimeException invalid) {
                // A JSON exception message can include the original line or a private field name.
                out.println(prefix + "格式错误，请检查 JSONL 版本和字段");
                bad++;
                continue;
            }
            if (sample == null) {
                out.println(prefix + "跳过  内容已隐藏");
                skipped++;
                continue;
            }
            String source = Rules.source(sample.pkg);
            if (source == null) {
                out.println(prefix + "跳过  未支持的通知来源");
                skipped++;
                continue;
            }
            Book.Probe result = Rules.analyze(sample, config);
            String status;
            if (result.row != null) { status = "暂记"; recognized++; }
            else if (result.pending) { status = "待核对"; pending++; }
            else { status = "跳过"; skipped++; }
            String direction = result.row == null ? result.direction : result.row.direction();
            String amount = result.fen > 0 ? Book.money(result.fen) + " 元" : "—";
            out.println(prefix + source + "  " + status + "  " + (direction.isEmpty() ? "—" : direction)
                + "  " + amount + "  " + result.reason);
        }
        if (lines == 0) {
            out.println("没有样本，请选择通知采样导出的 JSONL 文件。");
            return false;
        }
        out.println("共 " + lines + " 行  暂记 " + recognized + "  待核对 " + pending
            + "  跳过 " + skipped + "  格式错误 " + bad);
        return bad == 0;
    }

    public static void main(String[] args) {
        boolean banks = false, strict = false;
        for (int i = 1; i < args.length; i++) {
            if ("--banks".equals(args[i])) banks = true;
            else if ("--strict".equals(args[i])) strict = true;
            else { System.err.println("未知选项"); System.exit(2); }
        }
        if (args.length == 0) {
            System.err.println("用法  Replay samples.jsonl [--banks] [--strict]");
            System.exit(2);
        }
        boolean ok;
        try (BufferedReader input = Files.newBufferedReader(Paths.get(args[0]), StandardCharsets.UTF_8)) {
            ok = run(input, System.out, banks, strict);
        } catch (IOException | InvalidPathException invalid) {
            System.err.println("无法读取样本，请检查文件路径、读取权限和 UTF-8 编码。");
            ok = false;
        }
        if (!ok) System.exit(1);
    }
}
