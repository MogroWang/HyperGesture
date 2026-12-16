package com.mws.hypergesture.rt;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * 只读配置通道：把设置页进程里的 {@code hypergesture} SharedPreferences 暴露给注入进程。
 *
 * <p>为什么不直接用 libxposed 的 {@code getRemotePreferences}：本机 LSPosed 2.2.2 上它
 * 读到的始终是默认值（实测 hook 命中时 preset 仍是 0），设置页写入的参数到不了桌面进程。
 * 改为自己起一个 ContentProvider：同一个 APK 里的提供方进程就是设置页进程，读的是同一份
 * SharedPreferences；导出但只认 {@code call("get")}，没有写入口。
 */
public final class ConfigProvider extends ContentProvider {

    public static final String AUTHORITY = "com.mws.hypergesture.config";
    public static final Uri URI = Uri.parse("content://" + AUTHORITY + "/prefs");
    public static final String METHOD_GET = "get";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!METHOD_GET.equals(method)) {
            return null;
        }
        Bundle b = new Bundle();
        try {
            Context ctx = getContext();
            if (ctx == null) {
                return b;
            }
            SharedPreferences sp = ctx.getSharedPreferences(Prefs.GROUP, Context.MODE_PRIVATE);
            Prefs.migrate(sp);
            b.putBoolean(Prefs.K_ENABLED, sp.getBoolean(Prefs.K_ENABLED, true));
            b.putInt(Prefs.K_PRESET, sp.getInt(Prefs.K_PRESET, Prefs.PRESET_STOCK));
            b.putFloat(Prefs.K_RESPONSE_SCALE, sp.getFloat(Prefs.K_RESPONSE_SCALE, Prefs.DEF_RESPONSE_SCALE));
            b.putFloat(Prefs.K_DAMPING_SCALE, sp.getFloat(Prefs.K_DAMPING_SCALE, Prefs.DEF_DAMPING_SCALE));
            b.putFloat(Prefs.K_DAMPING_OVERRIDE, sp.getFloat(Prefs.K_DAMPING_OVERRIDE, Prefs.DEF_DAMPING_OVERRIDE));
            b.putInt(Prefs.K_SPRING_PROFILE, sp.getInt(Prefs.K_SPRING_PROFILE, Prefs.DEF_SPRING_PROFILE));
            b.putFloat(Prefs.K_MORPH_STRETCH, sp.getFloat(Prefs.K_MORPH_STRETCH, Prefs.DEF_MORPH_STRETCH));
            b.putFloat(Prefs.K_MORPH_LAG, sp.getFloat(Prefs.K_MORPH_LAG, Prefs.DEF_MORPH_LAG));
            b.putFloat(Prefs.K_BLUR_SCALE, sp.getFloat(Prefs.K_BLUR_SCALE, Prefs.DEF_BLUR_SCALE));
            b.putBoolean(Prefs.K_SCOPE_CLOSE, sp.getBoolean(Prefs.K_SCOPE_CLOSE, true));
            b.putBoolean(Prefs.K_SCOPE_OPEN, sp.getBoolean(Prefs.K_SCOPE_OPEN, true));
            b.putBoolean(Prefs.K_SCOPE_DRAG, sp.getBoolean(Prefs.K_SCOPE_DRAG, true));
            b.putBoolean(Prefs.K_VERBOSE, sp.getBoolean(Prefs.K_VERBOSE, false));
            b.putLong(Prefs.K_RESTART, sp.getLong(Prefs.K_RESTART, 0L));
            b.putString(Prefs.K_RESTART_PKG, sp.getString(Prefs.K_RESTART_PKG, ""));
        } catch (Throwable ignored) {
        }
        return b;
    }

    // ---- 以下都不用：只暴露 call("get")

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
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
