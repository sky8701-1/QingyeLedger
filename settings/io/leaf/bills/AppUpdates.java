package io.leaf.bills;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.widget.ProgressBar;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** No startup check or scheduled job. Only a settings tap starts a GitHub request. */
final class AppUpdates {
    static final int INSTALL_ACCESS = 14;
    private final Main a;
    private AlertDialog dialog;
    private String installed;
    String pending;

    AppUpdates(Main owner) { a = owner; }

    String installed() {
        if (installed == null) {
            try { installed = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName; }
            catch (PackageManager.NameNotFoundException ignored) { return "未知"; }
        }
        return installed == null ? "未知" : installed;
    }

    void check() {
        run("正在检查 GitHub 更新", (cancelled, percent) -> UpdateRelease.latest(), release -> {
            if (release == null) {
                message("暂无正式发布", "GitHub 发布页暂时没有青叶账本正式版。当前版本 " + installed() + "。");
            } else if (!release.newerThan(installed())) {
                message("没有可用更新", "当前版本 " + installed() + "，GitHub 正式版 " + release.version + "。");
            } else if (release.url.isEmpty()) {
                message("暂无可用安装包", "GitHub 已发布 " + release.version + "，但尚未提供对应的青叶账本 APK。");
            } else {
                String size = release.size > 0
                    ? String.format(Locale.ROOT, "  ·  %.1f MB", release.size / 1000000.0) : "";
                String note = release.notes.isEmpty() ? "" : "\n\n" + release.notes;
                show(Ui.dialogBuilder(a).setTitle("发现新版本 " + release.version)
                    .setMessage("当前版本 " + installed() + size + "\n从 GitHub 下载，校验通过后由你确认安装。" + note)
                    .setNegativeButton("稍后", null).setNeutralButton("发布页", (d, i) -> openPage())
                    .setPositiveButton("下载更新", (d, i) -> download(release)));
            }
        });
    }

    private void download(UpdateRelease release) {
        run("正在下载 " + release.version, (cancelled, percent) -> {
            File target = apk(release.version), dir = target.getParentFile();
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法创建更新缓存，请检查存储空间。");
            File tmp = File.createTempFile("partial-", ".apk", dir);
            try {
                UpdateDownload.fetch(release.url, release.size, release.digest, tmp, cancelled, percent);
                UpdateApk.verify(a.app, tmp, release.version);
                if (cancelled.getAsBoolean()) return null;
                if (!tmp.renameTo(target)) throw new IOException("无法保存安装包，请检查存储空间。");
                File[] cached = dir.listFiles();
                if (cached != null) for (File file : cached)
                    if (!file.equals(target) && file.getName().endsWith(".apk")) file.delete();
                return release.version;
            } finally { tmp.delete(); }
        }, this::ready);
    }

    private File apk(String version) {
        return new File(new File(a.app.getCacheDir(), "updates"), "Qingye-" + version + ".apk");
    }

    private void ready(String version) {
        boolean allowed = a.getPackageManager().canRequestPackageInstalls();
        String info = "已核对包名、版本和签名。"
            + (allowed ? "请在系统安装界面确认更新。" : "请在系统设置中允许青叶账本安装应用，返回后确认更新。");
        show(Ui.dialogBuilder(a).setTitle("青叶账本 " + version + " 已下载").setMessage(info)
            .setNegativeButton("取消", null)
            .setPositiveButton(allowed ? "安装更新" : "去设置", (d, i) -> {
                if (allowed) { install(apk(version)); return; }
                try {
                    pending = version;
                    a.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + a.getPackageName())), INSTALL_ACCESS);
                } catch (RuntimeException ex) {
                    pending = null;
                    message("无法打开安装设置", "请在系统设置中允许青叶账本安装应用，或从发布页手动下载。");
                }
            }));
    }

    void onAccessResult() {
        String version = pending;
        pending = null;
        if (version == null) return;
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            message("未允许安装", "本次更新已停止。也可以从 GitHub 发布页手动下载安装。");
            return;
        }
        run("正在核对安装包", (cancelled, percent) -> {
            File file = apk(version);
            UpdateApk.verify(a.app, file, version);
            return file;
        }, this::install);
    }

    private void install(File file) {
        try { UpdateApk.install(a, file); }
        catch (IOException e) { message("无法安装更新", e.getMessage()); }
    }

    private void openPage() {
        try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(UpdateRelease.PAGE))); }
        catch (RuntimeException e) { a.dialog("请在浏览器打开", UpdateRelease.PAGE); }
    }

    private void message(String title, String body) {
        show(Ui.dialogBuilder(a).setTitle(title).setMessage(body)
            .setNeutralButton("发布页", (d, i) -> openPage()).setPositiveButton("知道了", null));
    }

    private AlertDialog show(AlertDialog.Builder builder) {
        dialog = Ui.showDialog(a, builder);
        return dialog;
    }

    void close() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    private interface Work<T> { T execute(BooleanSupplier cancelled, IntConsumer progress) throws IOException; }
    private interface Result<T> { void accept(T value) throws IOException; }

    private <T> void run(String title, Work<T> work, Result<T> result) {
        AtomicBoolean cancelled = new AtomicBoolean();
        ProgressBar progress = Ui.progress(a);
        AlertDialog wait = show(Ui.dialogBuilder(a).setTitle(title).setView(progress)
            .setNegativeButton("取消", null));
        wait.setOnDismissListener(d -> cancelled.set(true));
        Vault.NET.execute(() -> {
            if (cancelled.get()) return;
            try {
                T value = work.execute(cancelled::get, p -> a.runOnUiThread(() -> {
                    if (a.alive() && wait.isShowing()) wait.setTitle(p == 100 ? "正在校验安装包" : title + "  " + p + "%");
                }));
                finish(wait, () -> result.accept(value));
            } catch (IOException | RuntimeException e) {
                finish(wait, () -> { throw e; });
            }
        });
    }

    private interface Finish { void run() throws IOException; }
    private void finish(AlertDialog wait, Finish next) {
        a.runOnUiThread(() -> {
            if (!a.alive() || !wait.isShowing() || dialog != wait) return;
            wait.dismiss();
            try { next.run(); }
            catch (IOException | RuntimeException e) {
                String detail = e.getMessage();
                if (e.getClass() != IOException.class || detail == null || !detail.matches(".*[\\u4e00-\\u9fff].*"))
                    detail = "无法连接 GitHub，请检查网络后重试。";
                message("更新未完成", detail);
            }
        });
    }
}
