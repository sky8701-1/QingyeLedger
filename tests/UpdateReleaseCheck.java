package io.leaf.bills;

import com.sun.net.httpserver.HttpsServer;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;
import static io.leaf.bills.Check.*;

final class UpdateReleaseCheck {
    private static final String ROOT = "https://github.com/sky8701-1/QingyeLedger/releases";
    private static final String ASSET = ROOT + "/download/v1.10/Qingye-1.10.apk";
    private static final String RELEASE = "{\"tag_name\":\"v1.10\",\"draft\":false,\"prerelease\":false,"
        + "\"body\":\"更新说明\",\"assets\":[{\"name\":\"Qingye-Sampler-1.10.apk\"},"
        + "{\"state\":\"uploaded\",\"name\":\"Qingye-1.10.apk\",\"size\":123456,"
        + "\"browser_download_url\":\"" + ASSET + "\",\"digest\":\"sha256:" + zeros() + "\"}]}";

    private static String zeros() { return new String(new char[64]).replace('\0', '0'); }
    private static UpdateRelease parse(String json) throws Exception {
        return UpdateRelease.parse(Direct.utf(json));
    }

    static void run() throws Exception {
        String old = RELEASE.replace("1.10", "1.9");
        String future = RELEASE.replace("1.10", "2.0");
        UpdateRelease r = parse("[" + old + "," + future.replace("draft\":false","draft\":true") + ","
            + future.replace("prerelease\":false","prerelease\":true") + ","
            + future.replace("v2.0", "v2.0-rc1") + "," + RELEASE + "]");
        ok(r.version.equals("1.10") && r.newerThan("1.9") && r.newerThan("1.9.99")
            && !r.newerThan("1.10.0") && !r.newerThan("1.10.1") && !r.newerThan("2.0"),
            "newest stable ledger release uses numeric versions with zero padding");
        ok(r.url.equals(ASSET) && r.size == 123456 && r.digest.equals("sha256:" + zeros())
            && r.notes.equals("更新说明"), "only canonical versioned ledger APK, description and integrity data");
        ok(parse("[]") == null && parse("[" + RELEASE.replace("v1.10","sampler-v1.10") + "]") == null,
            "empty or unrelated releases are distinct from current version");
        ok(parse("[" + RELEASE.replace("Qingye-1.10.apk", "Qingye-Sampler-1.10.apk") + "]").url.isEmpty(),
            "a stable tag without a matching uploaded APK cannot start a download");
        ok(parse("[" + RELEASE.replace("v1.10", "1.10").replace("\"sha256:" + zeros() + "\"", "null") + "]")
            .url.equals(ASSET.replace("v1.10","1.10")), "plain numeric release tags and optional digest supported");
        for (String bad : new String[]{"{}", "[{}]", "[null]", "[]{}", "[" + RELEASE.replace("123456","0") + "]",
                "[" + RELEASE.replace("sha256:", "md5:") + "]", "[" + RELEASE.replace("github.com/", "github.com.evil/") + "]",
                "[" + RELEASE.replace("\"draft\":false", "\"draft\":false,\"draft\":true") + "]"})
            failure(() -> parse(bad), "invalid GitHub response, ambiguous flags or unsafe asset rejected");
        failure(() -> r.newerThan("unknown"), "do not offer updates for an unknown installed version");
    }

    static void https(HttpsServer server) throws Exception {
        String base = "https://127.0.0.1:" + server.getAddress().getPort() + "/updates/";
        AtomicBoolean redirected = new AtomicBoolean();
        server.createContext("/updates/", x -> {
            try {
                String path = x.getRequestURI().getPath();
                if (!"GET".equals(x.getRequestMethod()) || x.getRequestHeaders().containsKey("Authorization")
                        || x.getRequestHeaders().getFirst("User-Agent") == null) { x.sendResponseHeaders(400,-1); return; }
                if (path.endsWith("/limited")) { x.sendResponseHeaders(403,-1); return; }
                if (path.endsWith("/target")) redirected.set(true);
                if (path.endsWith("/latest") || path.endsWith("/empty") || path.endsWith("/evil")) {
                    x.getResponseHeaders().set("Location", path.endsWith("/evil") ? base + "target" :
                        path.endsWith("/empty") ? ROOT : ROOT + "/tag/v1.10");
                    x.sendResponseHeaders(302,-1);
                    return;
                }
                byte[] data = path.endsWith("/huge") ? new byte[1024 * 1024 + 1] : Direct.utf("[" + RELEASE + "]");
                x.sendResponseHeaders(200,0);
                x.getResponseBody().write(data);
            } finally { x.close(); }
        });
        URL limited = new URL(base + "limited"), latest = new URL(base + "latest");
        ok(UpdateRelease.check(new URL(base + "list"), latest).size == 123456, "anonymous GitHub check over HTTPS");
        ok(UpdateRelease.check(limited, latest).url.equals(ASSET), "rate limit uses repository latest release redirect");
        ok(UpdateRelease.check(limited, new URL(base + "empty")) == null, "no latest release redirect means no releases");
        failure(() -> UpdateRelease.check(limited, new URL(base + "evil")), "other redirect destinations rejected");
        ok(!redirected.get(), "update metadata never follows redirects");
        failure(() -> UpdateRelease.check(new URL(base + "huge"), latest), "oversized metadata is rejected");
    }
}
