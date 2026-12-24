package com.altvos;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

// A separate read grant per verified APK, in private storage. No writable or exported provider.
public final class UpdateProvider extends ContentProvider {
    static File folder(Context context) {
        File dir = new File(context.getCacheDir(), "approved-universal-updates");
        if (!dir.isDirectory()) dir.mkdirs();
        return dir;
    }
    static Uri uri(Context context, File apk) {
        return Uri.parse("content://" + context.getPackageName() + ".update/" + apk.getName());
    }
    static void clean(Context context) {
        File[] files = folder(context).listFiles();
        if (files != null) for (File file : files)
            if (file.isFile() && file.getName().endsWith(".apk")
                    && file.lastModified() < System.currentTimeMillis() - 86400000L) file.delete();
    }
    private File path(Uri uri) {
        Context c = getContext();
        if (c == null || uri == null || !"content".equals(uri.getScheme())
                || !(c.getPackageName() + ".update").equals(uri.getAuthority())
                || uri.getPathSegments().size() != 1 || uri.getQuery() != null || uri.getFragment() != null)
            return null;
        String name = uri.getLastPathSegment();
        if (name == null || !name.matches("Universal-TV-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.apk")) return null;
        try {
            File dir = folder(c).getCanonicalFile();
            File file = new File(dir, name).getCanonicalFile();
            return dir.equals(file.getParentFile()) && file.isFile() ? file : null;
        } catch (IOException e) { return null; }
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) {
        return path(uri) != null ? "application/vnd.android.package-archive" : null;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = path(uri);
        if (file == null || !"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
        File file = path(uri);
        if (file == null) return null;
        if (columns == null) columns = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(file.getName());
            else if (OpenableColumns.SIZE.equals(column)) row.add(file.length());
            else row.add(null);
        }
        return cursor;
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
}
