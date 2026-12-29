package io.leaf.bills;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

/** Only public, stable releases of the ledger. The sampler has its own version sequence. */
final class UpdateRelease {
    private static final String REPO = "sky8701-1/QingyeLedger";
    static final String PAGE = "https://github.com/" + REPO + "/releases";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases?per_page=30";
    private static final int LIMIT = 1024 * 1024;
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,9}(\\.[0-9]{1,9}){1,3}");
    final String version, notes, url, digest;
    final long size;

    private UpdateRelease(String version, String notes, String url, long size, String digest) {
        this.version = version;
        this.notes = notes;
        this.url = url;
        this.size = size;
        this.digest = digest;
    }

    private static String versionOf(String tag) {
        String v = tag.startsWith("v") ? tag.substring(1) : tag;
        return VERSION.matcher(v).matches() ? v : "";
    }

    boolean newerThan(String installed) throws IOException {
        if (installed == null || !VERSION.matcher(installed).matches())
            throw new IOException("无法识别当前版本，请到 GitHub 查看发布记录。");
        String[] a = version.split("\\."), b = installed.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int remote = i < a.length ? Integer.parseInt(a[i]) : 0;
            int local = i < b.length ? Integer.parseInt(b[i]) : 0;
            if (remote != local) return remote > local;
        }
        return false;
    }

    private static String download(String tag, String v) {
        return PAGE + "/download/" + tag + "/Qingye-" + v + ".apk";
    }

    private static String text(JsonObject object, String field) {
        JsonElement value = object.get(field);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }

    private static boolean flag(JsonObject object, String field) throws IOException {
        JsonPrimitive value = object.getAsJsonPrimitive(field);
        if (value == null || !value.isBoolean()) throw new IOException();
        return value.getAsBoolean();
    }

    static UpdateRelease parse(byte[] bytes) throws IOException {
        try (JsonReader reader = new JsonReader(new InputStreamReader(
                new ByteArrayInputStream(bytes), StandardCharsets.UTF_8.newDecoder()))) {
            reader.setStrictness(Strictness.STRICT);
            JsonArray releases = Direct.read(reader, 0).getAsJsonArray();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException();
            UpdateRelease best = null;
            for (JsonElement element : releases) {
                JsonObject release = element.getAsJsonObject();
                if (flag(release, "draft") || flag(release, "prerelease")) continue;
                String tag = text(release, "tag_name"), v = versionOf(tag);
                if (v.isEmpty() || (best != null && best.newerThan(v))) continue;
                String notes = text(release, "body").trim();
                if (notes.length() > 600) notes = notes.substring(0, 600) + "…";
                UpdateRelease candidate = new UpdateRelease(v, notes, "", -1, "");
                for (JsonElement item : release.getAsJsonArray("assets")) {
                    JsonObject asset = item.getAsJsonObject();
                    if (!("Qingye-" + v + ".apk").equals(text(asset, "name"))
                            || !"uploaded".equals(text(asset, "state"))) continue;
                    String url = download(tag, v), digest = text(asset, "digest");
                    long size = asset.get("size").getAsBigDecimal().longValueExact();
                    if (!url.equals(text(asset, "browser_download_url")) || size <= 0 || size > 64L * 1024 * 1024
                            || !candidate.url.isEmpty() || (!digest.isEmpty() && !digest.matches("sha256:[0-9a-fA-F]{64}")))
                        throw new IOException();
                    candidate = new UpdateRelease(v, notes, url, size, digest);
                }
                if (best == null || candidate.newerThan(best.version) || best.url.isEmpty()) best = candidate;
            }
            return best;
        } catch (IOException | RuntimeException ex) {
            throw new IOException("GitHub 发布信息格式异常，请到发布页核对。");
        }
    }

    static UpdateRelease latest() throws IOException {
        return check(new URL(API), new URL(PAGE + "/latest"));
    }

    private static HttpsURLConnection open(URL endpoint) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) endpoint.openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(12000);
        connection.setUseCaches(false);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("User-Agent", "QingyeLedger-Update");
        return connection;
    }

    static UpdateRelease check(URL api, URL latest) throws IOException {
        HttpsURLConnection c = open(api);
        try {
            c.setRequestProperty("Accept", "application/vnd.github+json");
            int status;
            try { status = c.getResponseCode(); }
            catch (IOException unavailable) { status = -1; }
            if (status == 200) {
                byte[] data;
                try (InputStream in = c.getInputStream()) { data = Bills.bytes(in, LIMIT); }
                catch (IOException ex) { throw new IOException("无法完整读取 GitHub 发布信息，请稍后重试。"); }
                return parse(data);
            }
            if (status != -1 && status != 403 && status != 429 && status < 500)
                throw new IOException("无法读取 GitHub 发布列表（HTTP " + status + "）。");
        } finally { c.disconnect(); }

        // Unauthenticated API requests share an IP quota. Read only GitHub's own latest-tag redirect.
        c = open(latest);
        try {
            int status = c.getResponseCode();
            String location = c.getHeaderField("Location");
            if (status >= 300 && status < 400 && location != null) {
                String target = new URL(latest, location).toExternalForm();
                if (target.equals(PAGE) || target.equals(PAGE + "/")) return null;
                String prefix = PAGE + "/tag/";
                if (target.startsWith(prefix)) {
                    String tag = target.substring(prefix.length()), v = versionOf(tag);
                    if (!v.isEmpty()) return new UpdateRelease(v, "", download(tag, v), -1, "");
                }
            }
            throw new IOException("GitHub 暂时无法提供版本信息，请稍后再试或查看发布页。");
        } finally { c.disconnect(); }
    }
}
