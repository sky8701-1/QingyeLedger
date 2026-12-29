package io.leaf.bills;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** 仅以临时只读授权向系统安装器提供一个已验证的更新包。 */
public final class UpdateProvider extends ContentProvider {
    static final String MIME = "application/vnd.android.package-archive";
    private static final String BASE = "content://io.leaf.bills.updates/";

    static Uri uri(Context context, File apk) throws IOException {
        Uri uri = Uri.parse(BASE + apk.getName());
        File file = resolve(context, uri);
        if (file == null || !file.equals(apk.getCanonicalFile()))
            throw new IOException("更新包不可用，请重新下载。");
        return uri;
    }

    private static String fileName(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name == null || !name.matches("Qingye-[0-9]+(?:\\.[0-9]+){1,3}\\.apk")
            || !(BASE + name).equals(uri.toString())) return null;
        return name;
    }

    private static File resolve(Context context, Uri uri) {
        String name = fileName(uri);
        if (name == null) return null;
        try {
            File dir = new File(context.getCacheDir().getCanonicalFile(), "updates");
            File file = new File(dir, name);
            return file.equals(file.getCanonicalFile()) && file.isFile() ? file : null;
        } catch (IOException e) {
            return null;
        }
    }

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolve(getContext(), uri);
        if (file == null || !"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) {
        return fileName(uri) == null ? null : MIME;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        File file = resolve(getContext(), uri);
        if (file == null) return null;
        if (projection == null) projection = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(projection, 1);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : projection) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(file.getName());
            else if (OpenableColumns.SIZE.equals(column)) row.add(file.length());
            else row.add(null);
        }
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String s, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String s, String[] args) { throw new UnsupportedOperationException(); }
}
