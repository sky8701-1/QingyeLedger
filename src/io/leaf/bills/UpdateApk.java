package io.leaf.bills;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

final class UpdateApk {
    private UpdateApk() {}

    static void verify(Context context, File apk, String version) throws IOException {
        try {
            PackageManager pm = context.getPackageManager();
            int flags = PackageManager.GET_SIGNING_CERTIFICATES;
            PackageInfo current = pm.getPackageInfo(context.getPackageName(), flags);
            PackageInfo next = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
            if (next == null) throw new IOException("无法识别安装包，请重新下载。");
            if (!current.packageName.equals(next.packageName))
                throw new IOException("安装包与青叶账本的包名不一致，已停止更新。");
            if (!version.equals(next.versionName) || next.getLongVersionCode() <= current.getLongVersionCode())
                throw new IOException("安装包版本与发布信息不符或不高于当前版本，已停止更新。");
            if (!signers(current).equals(signers(next)))
                throw new IOException("安装包与当前应用的签名不一致，已停止更新。");
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            throw new IOException("无法核对安装包信息，已停止更新。", e);
        }
    }

    private static Set<Signature> signers(PackageInfo info) throws IOException {
        Signature[] certificates = info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
        if (certificates == null || certificates.length == 0)
            throw new IOException("无法读取应用签名，已停止更新。");
        return new HashSet<>(Arrays.asList(certificates));
    }

    static void install(Activity activity, File apk) throws IOException {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(UpdateProvider.uri(activity, apk), UpdateProvider.MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(intent);
        } catch (RuntimeException e) {
            throw new IOException("无法打开系统安装界面，请检查安装权限。", e);
        }
    }
}
