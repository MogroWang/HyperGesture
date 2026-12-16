package com.mws.hypergesture.xposed;

import android.graphics.RectF;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import com.mws.hypergesture.core.Spring;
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
 *   <li><b>图标变形拉伸</b>：{@code FloatingIconView2#update(RectF, RectF, float, float, float, …)}
 *       在飞行途中收到当前图标矩形、飞行进度与圆角半径。飞行中段（进度 0.5 附近）把图标矩形
 *       沿长边拉长、短边收窄并同步放大圆角，落位时自然回到原位 —— 这就是「倒进图标里」
 *       的液态变形。</li>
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
            if (installMorphHook(hooks, loader, proc)) {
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

    // ---------------------------------------------------------------- 3. 变形拉伸

    private static boolean installMorphHook(Hooks hooks, ClassLoader loader, final String proc) {
        final Method update;
        try {
            Class<?> view = Class.forName(CLS_FLOATING_ICON_VIEW, false, loader);
            update = view.getDeclaredMethod("update",
                    RectF.class, RectF.class,
                    float.class, float.class, float.class,
                    boolean.class, boolean.class, boolean.class, boolean.class,
                    float.class);
        } catch (Throwable t) {
            HLog.w("没找到 FloatingIconView2.update（" + t + "）：跳过变形拉伸");
            return false;
        }
        return hooks.hook(update, "morph.icon", "FloatingIconView2.update", new Hooks.Body() {
            private long lastLog;
            private long lastSkip;
            // 拖尾用的滞后弹簧与上一帧的输入（只在主线程的 update 回调里访问）
            private final Spring lagW = new Spring();
            private final Spring lagH = new Spring();
            private final Spring lagR = new Spring();
            private long lastNs;
            private float lastW = -1f;
            private float lastH = -1f;
            private float lastR = -1f;

            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                Object[] newArgs = null;
                try {
                    Prefs prefs = ConfigStore.get();
                    if (!prefs.enabled() || !prefs.morphActive()) {
                        lastNs = 0L;
                        long now0 = System.currentTimeMillis();
                        if (now0 - lastSkip > 5000L) {
                            lastSkip = now0;
                            HLog.v("morph 未改写：" + prefs.describe());
                        }
                    } else {
                        RectF iconRect = (RectF) chain.getArg(0);
                        float progress = ((Number) chain.getArg(3)).floatValue();
                        float radius = ((Number) chain.getArg(4)).floatValue();
                        if (iconRect != null && !iconRect.isEmpty()) {
                            float w0 = iconRect.width();
                            float h0 = iconRect.height();
                            float lg = 0f;
                            float dw = 0f;
                            float dh = 0f;
                            float dr = 0f;
                            if (prefs.morphLag() > 0.002f) {
                                // 拖尾：图标矩形用一根自己的滞后弹簧追随窗口（类似 iOS genie 每行
                                // 各有一根布局弹簧、落位比窗口晚一拍）。两端点包络为 0，交接无跳变。
                                long nowNs = System.nanoTime();
                                float lResp = Tuning.lagResponse(prefs, 0.58f);
                                float lDamp = Tuning.lagDamping(prefs);
                                boolean reset = lastNs == 0L || (nowNs - lastNs) > 300_000_000L
                                        || Math.abs(w0 - lastW) > Math.max(w0, lastW) * 0.5f
                                        || Math.abs(h0 - lastH) > Math.max(h0, lastH) * 0.5f
                                        || Math.abs(radius - lastR) > Math.max(radius, lastR) * 0.5f + 6f;
                                if (reset) {
                                    lagW.start(w0, 0, w0, nowNs, lResp, lDamp);
                                    lagH.start(h0, 0, h0, nowNs, lResp, lDamp);
                                    lagR.start(radius, 0, radius, nowNs, lResp, lDamp);
                                } else {
                                    lagW.retarget(w0, nowNs, lResp, lDamp);
                                    lagH.retarget(h0, nowNs, lResp, lDamp);
                                    lagR.retarget(radius, nowNs, lResp, lDamp);
                                }
                                lastNs = nowNs;
                                lastW = w0;
                                lastH = h0;
                                lastR = radius;
                                lg = Tuning.lag(prefs, progress);
                                dw = clamp((float) lagW.value() - w0, -w0 * 0.25f, w0 * 0.38f);
                                dh = clamp((float) lagH.value() - h0, -h0 * 0.25f, h0 * 0.38f);
                                dr = clamp((float) lagR.value() - radius, -radius * 0.3f, radius * 0.6f);
                            } else {
                                lastNs = 0L;
                            }
                            float st = Tuning.stretch(prefs, progress);
                            float w1 = w0 + dw * lg;
                            float h1 = h0 + dh * lg;
                            float r1 = radius + dr * lg;
                            float[] out = new float[3];
                            Tuning.deform(w1, h1, r1, st, out);
                            boolean stretchOn = st > 0.002f;
                            boolean lagOn = lg > 0.002f && (Math.abs(dw) > 0.05f || Math.abs(dh) > 0.05f || Math.abs(dr) > 0.05f);
                            if (stretchOn || lagOn) {
                                RectF morphed = new RectF();
                                morphed.left = iconRect.centerX() - out[0] / 2f;
                                morphed.right = iconRect.centerX() + out[0] / 2f;
                                morphed.top = iconRect.centerY() - out[1] / 2f;
                                morphed.bottom = iconRect.centerY() + out[1] / 2f;
                                Object[] arr = chain.getArgs().toArray();
                                arr[0] = morphed;
                                arr[4] = Float.valueOf(out[2]);
                                newArgs = arr;
                                long now = System.currentTimeMillis();
                                if (now - lastLog > 1500L) {
                                    lastLog = now;
                                    HLog.i("变形拉伸[" + proc + "] 进度 " + fmt2(progress)
                                            + " 拉伸 " + fmt2(st)
                                            + " 拖尾 " + fmt2(lg)
                                            + " 高度 " + fmt(h0) + "→" + fmt(out[1])
                                            + " 圆角 " + fmt(radius) + "→" + fmt(out[2]));
                                }
                            }
                        }
                    }
                } catch (Throwable t) {
                    HLog.w("变形参数计算失败，保持原厂形状：" + t);
                    newArgs = null;
                }
                if (newArgs == null) {
                    return chain.proceed();
                }
                return chain.proceed(newArgs);
            }
        });
    }

    private static String fmt(float v) {
        return String.format(java.util.Locale.US, "%.3f", v);
    }

    private static String fmt2(float v) {
        return String.format(java.util.Locale.US, "%.2f", v);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
