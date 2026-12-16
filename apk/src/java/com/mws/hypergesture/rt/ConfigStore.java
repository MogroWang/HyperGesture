package com.mws.hypergesture.rt;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;

import java.util.HashMap;

/**
 * 注入进程里的配置快照。
 *
 * <p>一个后台线程每 {@link #PERIOD_MS} 毫秒通过 {@link ConfigProvider} 读一次设置页写下的
 * 参数，更新成不可变的 {@link Prefs} 快照。手势动画的 hook 只读 {@link #get()}（一次
 * volatile 读），<b>永远不在动画热路径上做跨进程调用</b> —— 对应文章里「触摸按下时主线程
 * 不应承担同步调用」那条约束。设置改动最多一个轮询周期（0.7 s）后生效。
 *
 * <p>同一线程顺带处理设置页的「重启桌面进程」请求：请求时间戳比本进程装入时刻新、
 * 包名对得上，就 {@code killProcess(myPid())} —— 桌面会被系统拉回来并重新装入模块。
 */
public final class ConfigStore {

    public static final long PERIOD_MS = 700L;

    private static volatile Prefs snap = Prefs.remote(new MemoryPrefs(new HashMap<String, Object>()));
    private static volatile boolean started;
    private static volatile boolean reported;
    private static int failures;

    private ConfigStore() {
    }

    /** 当前配置快照；未取到前是所有默认值（原厂参数，透传）。 */
    public static Prefs get() {
        return snap;
    }

    /**
     * 启动轮询线程（幂等）。{@code ctx} 的 ContentResolver 必须属于宿主进程。
     *
     * @return 是否已经启动
     */
    public static boolean start(Context ctx, String proc, long bootAt) {
        if (started) {
            return true;
        }
        synchronized (ConfigStore.class) {
            if (started) {
                return true;
            }
            started = true;
            final Context hint = ctx == null ? null
                    : (ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx);
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    loop(hint, proc, bootAt);
                }
            }, "HyperGesture-config");
            t.setDaemon(true);
            t.start();
            return true;
        }
    }

    /**
     * 宿主进程里拿一个可用的 Context：优先 Application（opPackageName 与宿主 uid 对得上，
     * ContentResolver 才会被系统认作合法调用方）；Application 还没建好时退回 system context。
     */
    public static Context hostContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            if (thread == null) {
                return null;
            }
            Object app = at.getMethod("getApplication").invoke(thread);
            if (app instanceof Context) {
                return (Context) app;
            }
            Object sys = at.getMethod("getSystemContext").invoke(thread);
            if (sys instanceof Context) {
                return (Context) sys;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 真正属于宿主 App 的 Context：包名与 opPackageName 都不能是 "android"（那是 system
     * context 的占位包名 / 默认调用包名）—— 否则系统会以
     * 「Given calling package android does not match caller's uid」拒绝这次 ContentProvider 调用。
     */
    private static boolean isAppContext(Context c) {
        try {
            return c != null
                    && c.getPackageName() != null && !"android".equals(c.getPackageName())
                    && c.getOpPackageName() != null && !"android".equals(c.getOpPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    private static void loop(Context ctx, String proc, long bootAt) {
        Context app = isAppContext(ctx) ? ctx : null;
        while (true) {
            try {
                if (app == null) {
                    Context c = hostContext();
                    if (isAppContext(c)) {
                        app = c;
                    }
                }
                if (app != null) {
                    refresh(app);
                    if (checkRestart(proc, bootAt)) {
                        return;
                    }
                }
            } catch (Throwable t) {
                failures++;
                if (failures <= 3) {
                    HLog.w("读取配置失败（第 " + failures + " 次）：" + t);
                }
            }
            try {
                // 还没拿到 App Context 时勤一点重试（Application 通常在几十毫秒内建好）
                Thread.sleep(app == null ? 150L : PERIOD_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static void refresh(Context ctx) {
        Bundle b = ctx.getContentResolver().call(ConfigProvider.URI, ConfigProvider.METHOD_GET, null, null);
        if (b == null) {
            failures++;
            if (failures <= 3) {
                HLog.w("配置提供方返回空（第 " + failures + " 次）");
            }
            return;
        }
        HashMap<String, Object> map = new HashMap<String, Object>();
        for (String key : b.keySet()) {
            Object v = b.get(key);
            if (v != null) {
                map.put(key, v);
            }
        }
        Prefs next = Prefs.remote(new MemoryPrefs(map));
        Prefs old = snap;
        boolean changed = !next.describe().equals(old.describe());
        snap = next;
        if (!reported || changed) {
            reported = true;
            failures = 0;
            HLog.i("配置已读取：" + next.describe());
        }
    }

    private static boolean checkRestart(String proc, long bootAt) {
        Prefs p = snap;
        if (p.raw() == null) {
            return false;
        }
        long req = p.raw().getLong(Prefs.K_RESTART, 0L);
        if (req <= bootAt) {
            return false;
        }
        String target = p.raw().getString(Prefs.K_RESTART_PKG, "");
        if (target != null && target.length() > 0 && !target.equals(Prefs.PKG) && !"com.miui.home".equals(target)) {
            return false;
        }
        HLog.w("按设置页请求重启进程 " + proc + "（" + (System.currentTimeMillis() - req) + " ms 前发出）");
        try {
            Thread.sleep(150L);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        Process.killProcess(Process.myPid());
        Runtime.getRuntime().halt(0);
        return true;
    }
}
