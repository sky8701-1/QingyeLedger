package io.leaf.bills;

import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

final class UpdateDownload {
    private static final long LIMIT = 64L * 1024 * 1024;
    private static final class Rejected extends IOException {
        Rejected(String message) { super(message); }
    }

    interface Open { HttpURLConnection connect(URL url) throws IOException; }

    static void fetch(String url, long size, String digest, File dest, BooleanSupplier cancelled,
                      IntConsumer percent) throws IOException {
        fetch(url, size, digest, dest, cancelled, percent, u -> (HttpURLConnection) u.openConnection());
    }

    static void fetch(String url, long size, String digest, File dest, BooleanSupplier cancelled,
                      IntConsumer percent, Open open) throws IOException {
        boolean complete = false;
        try {
            if (size != -1 && (size <= 0 || size > LIMIT)) throw new Rejected("安装包大小无效或超过 64 MiB");
            if (!digest.isEmpty() && !digest.matches("sha256:[a-fA-F0-9]{64}"))
                throw new Rejected("GitHub 提供的安装包校验值无效");
            URI target = new URI(url);
            for (int hop = 0; ; hop++) {
                checkCancelled(cancelled);
                checkTarget(target, hop);
                HttpURLConnection c = open.connect(target.toURL());
                try {
                    c.setInstanceFollowRedirects(false);
                    c.setUseCaches(false);
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(15000);
                    c.setRequestProperty("User-Agent", "QingyeLedger-Update");
                    c.setRequestProperty("Accept-Encoding", "identity");
                    c.setRequestProperty("Cache-Control", "no-store");
                    int code = c.getResponseCode();
                    if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                        String location = c.getHeaderField("Location");
                        if (hop >= 4 || location == null || location.isEmpty()) throw new Rejected("下载地址跳转异常");
                        target = target.resolve(new URI(location));
                        continue;
                    }
                    if (code != 200) throw new Rejected("无法下载安装包（HTTP " + code + "）");
                    long length = c.getContentLengthLong();
                    if (length > LIMIT || length == 0 || (size > 0 && length > 0 && length != size))
                        throw new Rejected("安装包大小异常，请重新检查更新");
                    try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(dest)) {
                        copy(in, out, size > 0 ? size : length, digest, cancelled, percent);
                    }
                } finally { c.disconnect(); }
                checkCancelled(cancelled);
                percent.accept(100);
                complete = true;
                return;
            }
        } catch (Rejected ex) {
            throw new IOException(ex.getMessage());
        } catch (SocketTimeoutException ex) {
            throw new IOException("下载安装包超时，请稍后重试");
        } catch (IOException | URISyntaxException | RuntimeException ex) {
            // A transport exception can contain a signed asset URL.
            throw new IOException("下载失败，请检查网络和可用存储空间");
        } finally {
            if (!complete) dest.delete();
        }
    }

    private static void checkTarget(URI target, int hop) throws IOException {
        String host = target.getHost();
        boolean allowed = "github.com".equalsIgnoreCase(host) || (hop > 0 &&
            ("release-assets.githubusercontent.com".equalsIgnoreCase(host) ||
             "objects.githubusercontent.com".equalsIgnoreCase(host) ||
             "github-releases.githubusercontent.com".equalsIgnoreCase(host)));
        String authority = host + (target.getPort() == 443 ? ":443" : "");
        if (!allowed || !"https".equalsIgnoreCase(target.getScheme()) ||
            !authority.equalsIgnoreCase(target.getRawAuthority()) || target.getRawFragment() != null)
            throw new Rejected("安装包下载地址不受信任");
    }

    private static void checkCancelled(BooleanSupplier cancelled) throws IOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new Rejected("已取消下载");
    }

    private static void copy(InputStream in, OutputStream out, long expected, String digest,
                             BooleanSupplier cancelled, IntConsumer percent) throws IOException {
        MessageDigest sha;
        try { sha = MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException ex) { throw new Rejected("无法校验安装包"); }
        byte[] buffer = new byte[32768];
        long count = 0;
        int previous = -1;
        while (true) {
            checkCancelled(cancelled);
            int n = in.read(buffer);
            if (n == -1) break;
            count += n;
            if (count > LIMIT || (expected > 0 && count > expected)) throw new Rejected("安装包超过预期大小");
            out.write(buffer, 0, n);
            sha.update(buffer, 0, n);
            if (expected > 0) {
                int value = (int) (count * 100 / expected);
                if (value != previous && value < 100) percent.accept(value);
                previous = value;
            }
        }
        if (count == 0 || (expected > 0 && count != expected)) throw new Rejected("安装包下载不完整");
        if (!digest.isEmpty()) {
            String hex = String.format(java.util.Locale.ROOT, "%064x", new java.math.BigInteger(1, sha.digest()));
            if (!hex.equalsIgnoreCase(digest.substring(7))) throw new Rejected("安装包 SHA-256 校验失败，请重新下载");
        }
    }
}
