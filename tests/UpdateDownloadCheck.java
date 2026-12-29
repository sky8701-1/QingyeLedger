package io.leaf.bills;

import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.util.*;
import java.util.function.BooleanSupplier;
import static io.leaf.bills.Check.ok;

final class UpdateDownloadCheck {
    private static final String START = "https://github.com/sky8701-1/QingyeLedger/releases/download/v1.10/Qingye-1.10.apk";
    private static final String ASSET = "https://release-assets.githubusercontent.com/file?token=synthetic";
    private static final String HASH = "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
    private static final byte[] DATA = {'a', 'b', 'c'};

    private static HttpURLConnection reply(URL url, int code, String location, long length) {
        return new HttpURLConnection(url) {
            public void connect() {}
            public void disconnect() {}
            public boolean usingProxy() { return false; }
            public int getResponseCode() {
                if (getInstanceFollowRedirects() || getUseCaches() || getReadTimeout() <= 0 || getConnectTimeout() <= 0)
                    throw new AssertionError("unsafe download settings");
                return code;
            }
            public long getContentLengthLong() { return length; }
            public String getHeaderField(String name) { return "Location".equalsIgnoreCase(name) ? location : null; }
            public InputStream getInputStream() { return new ByteArrayInputStream(DATA); }
        };
    }

    private static void reject(File dest, String url, long size, String digest, UpdateDownload.Open open,
                               BooleanSupplier cancelled, String name) throws Exception {
        Files.createFile(dest.toPath());
        try {
            UpdateDownload.fetch(url, size, digest, dest, cancelled, p -> {}, open);
            throw new AssertionError(name);
        } catch (IOException e) {
            ok(!dest.exists() && e.getCause() == null && !e.getMessage().contains("synthetic"), name);
        }
    }

    static void run() throws Exception {
        File dir = Files.createTempDirectory(new File("build").toPath(), "download-").toFile();
        File dest = new File(dir, "test.tmp");
        try {
            List<String> hits = new ArrayList<>();
            List<Integer> progress = new ArrayList<>();
            UpdateDownload.fetch(START, 3, HASH, dest, () -> false, progress::add, u -> {
                hits.add(u.toString());
                return hits.size() == 1 ? reply(u, 302, ASSET, 0) : reply(u, 200, null, -1);
            });
            ok(hits.equals(Arrays.asList(START, ASSET)) && Arrays.equals(Files.readAllBytes(dest.toPath()), DATA)
                && progress.get(progress.size() - 1) == 100, "GitHub redirect, exact APK bytes, SHA-256 and progress");
            UpdateDownload.Open body = u -> reply(u, 200, null, -1);
            UpdateDownload.fetch(START, -1, "", dest, () -> false, p -> {}, body);
            ok(Arrays.equals(Files.readAllBytes(dest.toPath()), DATA), "chunked APK without a published digest");
            Files.delete(dest.toPath());

            BooleanSupplier active = () -> false;
            UpdateDownload.Open forbidden = u -> { throw new AssertionError("unexpected request"); };
            reject(dest, ASSET, 3, HASH, forbidden, active, "initial APK host restricted to GitHub");
            reject(dest, START, 67108865, "", forbidden, active, "oversize asset rejected before download");
            reject(dest, START, 3, HASH, forbidden, () -> true, "cancelled download makes no request");
            for (String location : new String[]{"http://github.com/x", "https://github.com.example/x",
                "https://synthetic@github.com/x", "https://github.com:444/x", "https://example.com/x", null}) {
                reject(dest, START, 3, HASH, u -> {
                    if (!START.equals(u.toString())) throw new AssertionError("unsafe redirect followed");
                    return reply(u, 307, location, -1);
                }, active, "invalid APK redirect stopped before connection");
            }
            hits.clear();
            reject(dest, START, 3, HASH, u -> {
                hits.add(u.toString());
                return reply(u, 302, ASSET, -1);
            }, active, "redirect loop aborts and removes temporary APK");
            ok(hits.size() == 5, "at most four APK redirects");
            reject(dest, START, 4, "", body, active, "truncated APK removed");
            reject(dest, START, 2, "", body, active, "excess streamed bytes rejected");
            reject(dest, START, 3, "", u -> reply(u, 200, null, 4), active, "conflicting APK sizes rejected");
            reject(dest, START, -1, "", u -> reply(u, 200, null, 67108865), active, "oversize HTTP response rejected");
            reject(dest, START, 3, HASH.replace("ba78", "aa78"), body, active, "digest mismatch removes APK");
            reject(dest, START, 3, "sha1:bad", body, active, "invalid digest cannot disable checksum");
            reject(dest, START, 3, HASH, body, () -> dest.length() > 0, "mid-transfer cancellation removes partial APK");
            reject(dest, START, 3, HASH, u -> reply(u, 206, null, 3), active, "partial HTTP response refused");
            reject(dest, START, 3, HASH, u -> { throw new IOException(ASSET); }, active, "download errors hide signed URLs");
        } finally {
            Files.deleteIfExists(dest.toPath());
            Files.deleteIfExists(dir.toPath());
        }
    }
}
