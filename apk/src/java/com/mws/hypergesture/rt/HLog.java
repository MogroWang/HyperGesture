package com.mws.hypergesture.rt;

import android.util.Log;

/**
 * 日志：同时写 logcat 与 LSPosed 框架日志（{@code XposedModule#log}）。
 *
 * <p>设置页进程里没有挂 sink，只走 logcat；注入进程里 {@code Module#onModuleLoaded} 把
 * sink 接到框架的 {@code log()} 上，于是 LSPosed 管理器里「模块日志」能直接看到。
 */
public final class HLog {

    public static final String TAG = "HyperGesture";

    public interface Sink {
        void log(int priority, String msg, Throwable tr);
    }

    private static volatile Sink sink;

    private HLog() {
    }

    public static void attach(Sink s) {
        sink = s;
    }

    public static void v(String msg) {
        emit(Log.VERBOSE, msg, null);
    }

    public static void d(String msg) {
        emit(Log.DEBUG, msg, null);
    }

    public static void i(String msg) {
        emit(Log.INFO, msg, null);
    }

    public static void w(String msg) {
        emit(Log.WARN, msg, null);
    }

    public static void w(String msg, Throwable tr) {
        emit(Log.WARN, msg, tr);
    }

    public static void e(String msg) {
        emit(Log.ERROR, msg, null);
    }

    public static void e(String msg, Throwable tr) {
        emit(Log.ERROR, msg, tr);
    }

    private static void emit(int priority, String msg, Throwable tr) {
        try {
            if (tr != null) {
                Log.println(priority, TAG, msg + "\n" + Log.getStackTraceString(tr));
            } else {
                Log.println(priority, TAG, msg);
            }
        } catch (Throwable ignored) {
            // logcat 写不进去也不能影响调用方
        }
        Sink s = sink;
        if (s != null) {
            try {
                s.log(priority, msg, tr);
            } catch (Throwable ignored) {
            }
        }
    }
}
