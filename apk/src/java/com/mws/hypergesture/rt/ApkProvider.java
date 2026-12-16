package com.mws.hypergesture.rt;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * 只读 APK 通道：{@code content://com.mws.hypergesture.apk/updates/<文件名>.apk}。
 *
 * <p>Android 7+ 不允许把 {@code file://} URI 交给安装器（FileUriExposedException），而本模块
 * 不引 AndroidX，所以自己写一个最小 Provider：只允许读缓存目录 {@code cache/updates} 下
 * 以 {@code .apk} 结尾的文件，不导出，配合 Intent 的 FLAG_GRANT_READ_URI_PERMISSION 临时授权。
 */
public final class ApkProvider extends ContentProvider {

    public static final String AUTHORITY = "com.mws.hypergesture.apk";
    private static final String MIME_APK = "application/vnd.android.package-archive";

    public static File updatesDir(Context ctx) {
        File d = new File(ctx.getCacheDir(), "updates");
        if (!d.exists()) {
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        }
        return d;
    }

    public static Uri uriFor(File apk) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath("updates")
                .appendPath(apk.getName())
                .build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return MIME_APK;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && (mode.contains("w") || mode.contains("t"))) {
            throw new SecurityException("只读通道");
        }
        Context ctx = getContext();
        if (ctx == null) {
            throw new FileNotFoundException("no context");
        }
        String name = uri.getLastPathSegment();
        if (name == null || !name.endsWith(".apk") || name.contains("/") || name.contains("..")) {
            throw new FileNotFoundException("非法文件名");
        }
        File f = new File(updatesDir(ctx), name);
        if (!f.isFile()) {
            throw new FileNotFoundException(name);
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
