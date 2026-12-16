package com.mws.hypergesture.xposed;

import android.content.Context;
import android.os.Build;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import com.mws.hypergesture.rt.BuildInfo;
import com.mws.hypergesture.rt.ConfigStore;
import com.mws.hypergesture.rt.HLog;

/**
 * 模块入口，libxposed API 102。
 *
 * <h3>注入范围：系统桌面（含 {@code :recents} 子进程）</h3>
 *
 * <p>HyperOS 3 的手势动画（窗口矩形、圆角、图标变形、背景模糊）全部由桌面应用
 * {@code com.miui.home} 驱动：{@code RectFSpringAnim} 用弹簧逐帧算出窗口位置、尺寸、
 * 比例与圆角，{@code LocalWindowAnimImplementor} 把它写进窗口事务，{@code FloatingIconView2}
 * 画图标与窗口之间的变形。所以作用域只需要 {@code com.miui.home}。
 *
 * <p>每个进程各有一份静态状态，互不干扰；子进程照常注入，否则「从最近任务开始的手势」
 * 那条路径上一处 hook 都没有。
 *
 * <h3>配置从哪来</h3>
 *
 * <p>{@link ConfigStore} 在后台线程每 0.7 s 通过自己 APK 的 {@code ConfigProvider} 读一次
 * 设置页写下的参数，生成不可变快照；hook 只读快照，不在动画热路径上做跨进程调用。
 * 总开关关闭时 hook 照常挂着但只读不改，效果与原厂完全一致，切换后无需重启。
 */
public final class Module extends XposedModule {

    private static final String TARGET_PKG = "com.miui.home";
    private static final int MIN_SDK = 34;

    private boolean installed;
    private String processName = "";
    private Hooks hooks;
    private int attempts;
    private final long bootAt = System.currentTimeMillis();

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        final Module self = this;
        try {
            processName = param.getProcessName() == null ? "" : param.getProcessName();
        } catch (Throwable ignored) {
        }
        HLog.attach(new HLog.Sink() {
            @Override
            public void log(int priority, String msg, Throwable tr) {
                if (tr != null) {
                    self.log(priority, HLog.TAG, msg, tr);
                } else {
                    self.log(priority, HLog.TAG, msg);
                }
            }
        });
        HLog.i("模块已装入进程 " + processName + " · v" + BuildInfo.VERSION
                + "（" + getFrameworkName() + " " + getFrameworkVersion()
                + "，API " + getApiVersion() + "）");
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        String pkg = param.getPackageName();
        if (!TARGET_PKG.equals(pkg)) {
            return;
        }
        if (Build.VERSION.SDK_INT < MIN_SDK) {
            HLog.w("Android " + Build.VERSION.SDK_INT + " 低于 " + MIN_SDK + "，不注入");
            try {
                detach();
            } catch (Throwable ignored) {
            }
            return;
        }
        String proc = processName.length() > 0 ? processName : lazyProcessName();
        if (proc.length() > 0 && !proc.equals(pkg) && !proc.startsWith(pkg + ":")) {
            HLog.v("跳过 " + proc + "（不属于 " + pkg + "）");
            return;
        }
        if (proc.length() == 0) {
            proc = pkg;
        }
        startConfig(proc);
        install(param.getDefaultClassLoader(), proc);
    }

    /** PackageReady 是第二次机会：个别固件在 PackageLoaded 时还没有目标类或 Application。 */
    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!TARGET_PKG.equals(param.getPackageName())) {
            return;
        }
        String proc = processName.length() > 0 ? processName : TARGET_PKG;
        startConfig(proc);
        if (!installed) {
            install(param.getClassLoader(), proc);
        }
    }

    private void startConfig(String proc) {
        try {
            // Application 可能还没建好：传 null 也行，轮询线程会等它出现再读。
            ConfigStore.start(ConfigStore.hostContext(), proc, bootAt);
        } catch (Throwable t) {
            HLog.w("启动配置轮询失败：" + t);
        }
    }

    private void install(ClassLoader loader, String proc) {
        if (installed) {
            return;
        }
        attempts++;
        if (hooks == null) {
            hooks = new Hooks(this);
        }
        int wrote = 0;
        try {
            wrote = LauncherHooks.install(hooks, loader, proc);
        } catch (Throwable t) {
            HLog.e("注入 " + proc + " 失败，保持原样", t);
        }
        installed = wrote > 0;
        HLog.i(proc + "：" + hooks.report() + "，生效 hook 组 " + wrote
                + (installed ? "" : "（还没挂上，等待下一次机会）"));
        if (!installed && attempts >= 3) {
            HLog.w("尝试 " + attempts + " 次仍未挂上任何 hook：这台固件的手势实现可能不在预期位置");
        }
    }

    /** 进程名：ModuleLoadedParam 之外从 ActivityThread 侧兜底。 */
    private String lazyProcessName() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object current = at.getMethod("currentActivityThread").invoke(null);
            if (current != null) {
                Object name = at.getMethod("getProcessName").invoke(current);
                if (name != null) {
                    processName = String.valueOf(name);
                    return processName;
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }
}
