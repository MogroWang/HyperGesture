package com.mws.hypergesture.xposed;

import android.graphics.RectF;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import com.mws.hypergesture.core.Tuning;
import com.mws.hypergesture.rt.ConfigStore;
import com.mws.hypergesture.rt.HLog;
import com.mws.hypergesture.rt.Prefs;

/**
 * 系统桌面（{@code com.miui.home}）里的三组 hook，全部对准 HyperOS 3 手势动画的
 * 参数入口，不改任何 UI 结构，也不碰私有字段（只调公开构造器与 getter）：
 *
 * <ol>
 *   <li><b>弹簧参数</b>：{@code SpringParamsProvider$Companion#generateSpringBundlesByAnimType}
 *       返回一组 {@code SpringParam(key, damping, response, impulse)}，按动画类型给出
 *       {@code centerX / centerY / Width / Height / Ratio / Radius / RadiusRatio / Alpha}
 *       的阻尼比与响应时间。{@code RectFSpringAnim}（本地弹簧路径）与
 *       {@code SfWindowAnimImplementor}（合成器弹簧路径）都从这里取参数 —— 改它的返回值，
 *       两条路径同时生效。</li>
 *   <li><b>手势背景模糊</b>：{@code RecentBlurParams$Companion} 的各状态参数
 *       （模糊半径、压暗、弹簧）。改返回值里的模糊半径，就是手势期间背景的模糊程度。</li>
 *   <li><b>窗口/图标变形</b>：{@code LocalWindowAnimImplementor.onAnimUpdate} 与
 *       {@code FastLaunchLocalWindowAnimImplementor.onAnimUpdate} 每帧收到当前窗口矩形、进度与圆角；
 *       {@link MorphDriver} 在入口只改写一次矩形与圆角（液态拉伸 + 滞后弹簧拖尾），应用窗口与飞行图标
 *       （{@code FloatingIconView2}）拿到同一个变形后的圆角矩形，飞行全程轮廓一致。</li>
 * </ol>
 *
 * <p>所有改动都只在总开关打开、对应参数不是原厂值、且动画类型在「生效范围」里时才发生；
 * 配置读的是 {@link ConfigStore#get()} 的内存快照（后台线程每 0.7 s 刷新一次），
 * 任何异常都退回原厂结果。
 */
public final class LauncherHooks {

    private static final String CLS_SPRING_PROVIDER = "com.miui.home.recents.util.SpringParamsProvider";
    private static final String CLS_SPRING_COMPANION = CLS_SPRING_PROVIDER + "$Companion";
    private static final String CLS_SPRING_PARAM = CLS_SPRING_PROVIDER + "$SpringParam";
    private static final String CLS_ANIM_TYPE = "com.miui.home.recents.util.RectFSpringAnim$AnimType";
    private static final String CLS_BLUR_PARAMS = "com.miui.home.recents.anim.RecentBlurParams";
    private static final String CLS_BLUR_COMPANION = CLS_BLUR_PARAMS + "$Companion";
    private static final String CLS_FLOATING_ICON_VIEW = "com.miui.home.recents.views.FloatingIconView2";

    private LauncherHooks() {
    }

    /**
     * @return 真正挂上的 hook 组数（0 表示这个进程里没有可改写的入口）
     */
    public static int install(Hooks hooks, ClassLoader loader, final String proc) {
        int wrote = 0;
        try {
            if (installSpringHook(hooks, loader, proc)) {
                wrote++;
            }
        } catch (Throwable t) {
            HLog.e("安装弹簧 hook 失败", t);
        }
        try {
            if (installBlurHook(hooks, loader, proc)) {
                wrote++;
            }
        } catch (Throwable t) {
            HLog.e("安装模糊 hook 失败", t);
        }
        try {
            if (installMorphHooks(hooks, loader, proc)) {
                wrote++;
            }
        } catch (Throwable t) {
            HLog.e("安装变形 hook 失败", t);
        }
        return wrote;
    }

    // ---------------------------------------------------------------- 1. 弹簧参数

    private static boolean installSpringHook(Hooks hooks, ClassLoader loader, final String proc) {
        final Constructor<?> paramCtor;
        final Class<?> paramClass;
        final Method getKey;
        final Method getDamping;
        final Method getResponse;
        final Method target;
        try {
            Class<?> companion = Class.forName(CLS_SPRING_COMPANION, false, loader);
            Class<?> animType = Class.forName(CLS_ANIM_TYPE, false, loader);
            target = companion.getDeclaredMethod("generateSpringBundlesByAnimType",
                    animType, RectF.class, RectF.class);
            paramClass = Class.forName(CLS_SPRING_PARAM, false, loader);
            paramCtor = paramClass.getConstructor(String.class, float.class, float.class, float.class);
            getKey = paramClass.getMethod("getKey");
            getDamping = paramClass.getMethod("getDamping");
            getResponse = paramClass.getMethod("getResponse");
        } catch (Throwable t) {
            HLog.w("没找到 SpringParamsProvider（" + t + "）：跳过弹簧调校");
            return false;
        }
        return hooks.hook(target, "spring.params",
                "SpringParamsProvider.generateSpringBundlesByAnimType", new Hooks.Body() {
                    private long lastLog;
                    private long lastSkip;

                    @Override
                    public Object intercept(XposedInterface.Chain chain) throws Throwable {
                        Object result = chain.proceed();
                        try {
                            Prefs prefs = ConfigStore.get();
                            Object anim = chain.getArg(0);
                            String name = anim instanceof Enum
                                    ? ((Enum<?>) anim).name() : String.valueOf(anim);
                            long now = System.currentTimeMillis();
                            if (!prefs.enabled() || !prefs.springActive()
                                    || !(result instanceof Object[])) {
                                if (now - lastSkip > 5000L) {
                                    lastSkip = now;
                                    HLog.v("spring 未改写（" + name + "）：" + prefs.describe());
                                }
                                return result;
                            }
                            if (!prefs.appliesToAnim(name)) {
                                if (now - lastSkip > 5000L) {
                                    lastSkip = now;
                                    HLog.v("spring 未改写，" + name + " 不在生效范围");
                                }
                                return result;
                            }
                            Object[] src = (Object[]) result;
                            // 返回值必须是 SpringParam[]（不是 Object[]）：框架会检查回调返回值与
                            // 被 hook 方法的声明类型是否一致，Object[] 会抛 ClassCastException。
                            Object out = Array.newInstance(paramClass, src.length);
                            StringBuilder changed = null;
                            for (int i = 0; i < src.length; i++) {
                                Object p = src[i];
                                if (p == null) {
                                    Array.set(out, i, null);
                                    continue;
                                }
                                String key = (String) getKey.invoke(p);
                                float d = ((Number) getDamping.invoke(p)).floatValue();
                                float r = ((Number) getResponse.invoke(p)).floatValue();
                                float nd = Tuning.damping(prefs, name, key, d);
                                float nr = Tuning.response(prefs, name, key, r);
                                if (Math.abs(nd - d) > 1e-4f || Math.abs(nr - r) > 1e-4f) {
                                    Array.set(out, i, paramCtor.newInstance(key, nd, nr, 0f));
                                    if (changed == null) {
                                        changed = new StringBuilder();
                                    } else {
                                        changed.append("; ");
                                    }
                                    changed.append(key)
                                            .append(" ζ ").append(fmt(d)).append("→").append(fmt(nd))
                                            .append(" r ").append(fmt(r)).append("→").append(fmt(nr));
                                } else {
                                    Array.set(out, i, p);
                                }
                            }
                            if (changed == null) {
                                return result;
                            }
                            if (now - lastLog > 1500L) {
                                lastLog = now;
                                HLog.i("弹簧重调[" + proc + "] " + name + "：" + changed);
                            }
                            return out;
                        } catch (Throwable t) {
                            HLog.w("弹簧重调失败，保持原厂参数：" + t);
                            return result;
                        }
                    }
                });
    }

    // ---------------------------------------------------------------- 2. 背景模糊

    private static boolean installBlurHook(Hooks hooks, ClassLoader loader, final String proc) {
        final Constructor<?> ctor;
        final Method getRadius;
        final Method getDimming;
        final Method getDamping;
        final Method getResponse;
        final Class<?> blurClass;
        try {
            blurClass = Class.forName(CLS_BLUR_PARAMS, false, loader);
            Class<?> companion = Class.forName(CLS_BLUR_COMPANION, false, loader);
            ctor = blurClass.getConstructor(float.class, float.class, float.class, float.class);
            getRadius = blurClass.getMethod("getBlurRadius");
            getDimming = blurClass.getMethod("getDimming");
            getDamping = blurClass.getMethod("getDampingRatio");
            getResponse = blurClass.getMethod("getResponse");
        } catch (Throwable t) {
            HLog.w("没找到 RecentBlurParams（" + t + "）：跳过模糊调校");
            return false;
        }
        int hooked = 0;
        Method[] methods;
        try {
            methods = Class.forName(CLS_BLUR_COMPANION, false, loader).getDeclaredMethods();
        } catch (Throwable t) {
            HLog.w("读取 RecentBlurParams$Companion 失败：" + t);
            return false;
        }
        for (final Method m : methods) {
            if (m.getReturnType() != blurClass) {
                continue;
            }
            boolean ok = hooks.hook(m, "blur." + m.getName(),
                    "RecentBlurParams.Companion." + m.getName(), new Hooks.Body() {
                        private long lastLog;
                        private long lastSkip;

                        @Override
                        public Object intercept(XposedInterface.Chain chain) throws Throwable {
                            Object result = chain.proceed();
                            try {
                                Prefs prefs = ConfigStore.get();
                                if (!prefs.enabled() || !prefs.blurActive() || result == null) {
                                    long now0 = System.currentTimeMillis();
                                    if (now0 - lastSkip > 5000L) {
                                        lastSkip = now0;
                                        HLog.v("blur 未改写 " + chain.getExecutable().getName()
                                                + "：" + prefs.describe());
                                    }
                                    return result;
                                }
                                float r = ((Number) getRadius.invoke(result)).floatValue();
                                float nr = Tuning.blur(prefs, r);
                                if (Math.abs(nr - r) < 0.01f) {
                                    return result;
                                }
                                long now = System.currentTimeMillis();
                                if (now - lastLog > 1500L) {
                                    lastLog = now;
                                    HLog.i("模糊重调[" + proc + "] " + chain.getExecutable().getName()
                                            + "：" + fmt(r) + " → " + fmt(nr));
                                }
                                return ctor.newInstance(nr,
                                        getDimming.invoke(result),
                                        getDamping.invoke(result),
                                        getResponse.invoke(result));
                            } catch (Throwable t) {
                                HLog.w("模糊重调失败，保持原厂参数：" + t);
                                return result;
                            }
                        }
                    });
            if (ok) {
                hooked++;
            }
        }
        return hooked > 0;
    }

    // ---------------------------------------------------------------- 3. 变形（拉伸 + 拖尾）

    /**
     * 变形统一在 onAnimUpdate 这一帧入口改写矩形与圆角：下游的<b>应用窗口</b>（ClipAnimationHelper
     * 按矩形宽度等比缩放、按宽高比裁剪）与<b>悬浮图标</b>（FloatingIconView2）收到同一个变形后的
     * rect 与圆角，飞行全程轮廓一致；不再额外改窗口表面矩阵（那会把已贴合的内容二次拉伸）。
     */
    private static boolean installMorphHooks(Hooks hooks, ClassLoader loader, final String proc) {
        MorphDriver.ensureReflect(loader);
        int ok = 0;
        final Class<?> radiiClass;
        final Class<?> callbackClass;
        try {
            radiiClass = Class.forName(
                    "com.android.systemui.shared.recents.utilities.CornerRadii", false, loader);
            callbackClass = Class.forName("com.miui.home.recents.anim.IValueCallBack", false, loader);
        } catch (Throwable t) {
            HLog.w("没找到变形所需的类（" + t + "）：跳过变形");
            return false;
        }
        String[] implClasses = {
                "com.miui.home.recents.anim.windowanim.LocalWindowAnimImplementor",
                "com.miui.home.recents.anim.windowanim.FastLaunchLocalWindowAnimImplementor",
        };
        for (final String clsName : implClasses) {
            try {
                Class<?> c = Class.forName(clsName, false, loader);
                Method m = c.getDeclaredMethod("onAnimUpdate",
                        RectF.class, float.class, float.class, radiiClass, callbackClass);
                boolean h = hooks.hook(m, "morph.update." + c.getSimpleName(),
                        c.getSimpleName() + ".onAnimUpdate", new Hooks.Body() {
                            @Override
                            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                                try {
                                    Prefs prefs = ConfigStore.get();
                                    Object self = chain.getThisObject();
                                    String type = MorphDriver.animTypeOf(self);
                                    RectF rect = (RectF) chain.getArg(0);
                                    float progress = ((Number) chain.getArg(1)).floatValue();
                                    Object radii = chain.getArg(3);
                                    Object[] rep = MorphDriver.get().transform(self, rect, progress,
                                            radii, prefs, type);
                                    if (rep != null) {
                                        Object[] args = chain.getArgs().toArray();
                                        args[0] = rep[0];
                                        args[3] = rep[1];
                                        return chain.proceed(args);
                                    }
                                } catch (Throwable t) {
                                    HLog.w("变形计算失败，保持原厂形状：" + t);
                                    MorphDriver.get().idle();
                                }
                                return chain.proceed();
                            }
                        });
                if (h) {
                    ok++;
                }
            } catch (Throwable t) {
                HLog.w("跳过 " + clsName + ".onAnimUpdate（" + t + "）");
            }
        }
        return ok > 0;
    }

    private static String fmt(float v) {
        return String.format(java.util.Locale.US, "%.3f", v);
    }
}
