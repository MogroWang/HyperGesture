package com.mws.hypergesture.xposed;

import android.graphics.RectF;

import com.mws.hypergesture.core.Genie;
import com.mws.hypergesture.core.Spring;
import com.mws.hypergesture.core.Tuning;
import com.mws.hypergesture.rt.HLog;
import com.mws.hypergesture.rt.Prefs;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * 变形引擎（液态拉伸 + 流体拖尾）。
 *
 * <p>在 {@code LocalWindowAnimImplementor.onAnimUpdate} / {@code FastLaunchLocalWindowAnimImplementor.onAnimUpdate}
 * 入口改写当帧窗口矩形与圆角，再放行给桌面下游：应用窗口与飞行图标（FloatingIconView2）
 * 拿到同一个变形后的圆角矩形，飞行全程轮廓一致。
 *
 * <p><b>流体拖尾</b>：依据 iOS 26/27 genie 的行模型（见 {@link Genie}）与博客《如何为移动操作系统
 * 构建连贯、可打断、可并行的现代手势动画系统》的逐行弹簧思路，在桌面进程能控制的单层图层上
 * 落成一套随速度驱动的形变场：
 *
 * <ul>
 *   <li>沿运动方向拉长（法向收窄、面积近似守恒）—— 速度越快拉得越长；</li>
 *   <li>中心逆着运动方向滞后（尾随偏移）—— 快速打开/收起时形状拖在窗口运动后面；</li>
 *   <li>圆角随拉长同步放大 —— 像被拉开的液滴；</li>
 *   <li>三项各由一根闭式弹簧（{@link Spring}）追随目标，Liquid 预设阻尼较低，
 *       落位时会明显回弹再收拢；</li>
 *   <li>整体乘以两端归零的包络 {@code sin(πp)^0.8}，起手与落位严格回到原厂矩形，不跳动。
 *       逐帧速度做 45ms 指数平滑，避免掉帧或抖动被放大。</li>
 * </ul>
 *
 * <p>行模型（{@link Genie#rowFactor}）同时给出端行宽度与中心偏移，供设置页预览按行绘制真实
 * genie 锥形；桌面端只改单一 leash 的矩形与圆角（合成器没有逐行着色时这是能画出的全部形状）。
 */
final class MorphDriver {

    private static final MorphDriver INSTANCE = new MorphDriver();
    private static final long SESSION_GAP_NS = 180_000_000L;

    // 变形弹簧：中心滞后 dx/dy、附加宽高 dw/dh、圆角增量 dr
    private final Spring sDx = new Spring();
    private final Spring sDy = new Spring();
    private final Spring sDw = new Spring();
    private final Spring sDh = new Spring();
    private final Spring sDr = new Spring();

    private long lastNs;
    private String lastAnimType = "";
    private String lastImpl = "";
    private boolean primed;
    private long lastLog;
    private long lastSkipLog;

    // 平滑后的速度（px/s）
    private float vx, vy, vw, vh;
    private float lastW, lastH, lastCx, lastCy;

    // CornerRadii（桌面私有类，反射访问，编译期不依赖 com.miui.home）
    private static volatile boolean reflectReady;
    private static Method mGetOuter;
    private static Method mGetTL;
    private static Method mGetTR;
    private static Method mGetBR;
    private static Method mGetBL;
    private static Constructor<?> cRadii;

    private MorphDriver() {
    }

    static MorphDriver get() {
        return INSTANCE;
    }

    static void ensureReflect(ClassLoader loader) {
        if (reflectReady) {
            return;
        }
        synchronized (MorphDriver.class) {
            if (reflectReady) {
                return;
            }
            try {
                Class<?> radii = Class.forName(
                        "com.android.systemui.shared.recents.utilities.CornerRadii", false, loader);
                mGetOuter = radii.getMethod("getOuterCornerRadius");
                mGetTL = radii.getMethod("getRadiusTL");
                mGetTR = radii.getMethod("getRadiusTR");
                mGetBR = radii.getMethod("getRadiusBR");
                mGetBL = radii.getMethod("getRadiusBL");
                cRadii = radii.getConstructor(float.class, float.class, float.class, float.class);
                HLog.i("变形通道就绪：流体拖尾（速度驱动形变 + 闭式弹簧回弹）");
            } catch (Throwable t) {
                HLog.w("变形反射初始化失败：" + t);
            }
            reflectReady = true;
        }
    }

    /** 只对「应用 ↔ 桌面图标」的飞行做变形；最近任务卡片等其它动画保持原样。 */
    private static boolean isIconFlight(String animType) {
        if (animType == null || animType.isEmpty()) {
            return true;
        }
        return "OPEN_FROM_HOME".equals(animType)
                || "CLOSE_TO_HOME".equals(animType)
                || "CLOSE_TO_HOME_CENTER".equals(animType)
                || "CLOSE_TO_DRAG".equals(animType)
                || "CLOSE_FROM_FEED".equals(animType)
                || "OPEN_FROM_ELEMENT".equals(animType);
    }

    private void resetState() {
        primed = false;
    }

    /**
     * 计算本帧变形。返回 null 表示保持原样；否则返回
     * {@code {RectF deformedRect, CornerRadii deformedRadii}}。
     */
    Object[] transform(Object implementor, RectF src, float progress, Object radii,
                       Prefs prefs, String animType) {
        if (src == null || radii == null || src.isEmpty()) {
            return null;
        }
        if (!prefs.enabled() || !prefs.morphActive() || !prefs.appliesToAnim(animType)
                || !isIconFlight(animType)) {
            resetState();
            return null;
        }
        if (mGetOuter == null || cRadii == null) {
            return null;
        }
        float r0;
        float rTL0;
        float rTR0;
        float rBR0;
        float rBL0;
        try {
            r0 = ((Number) mGetOuter.invoke(radii)).floatValue();
            rTL0 = ((Number) mGetTL.invoke(radii)).floatValue();
            rTR0 = ((Number) mGetTR.invoke(radii)).floatValue();
            rBR0 = ((Number) mGetBR.invoke(radii)).floatValue();
            rBL0 = ((Number) mGetBL.invoke(radii)).floatValue();
        } catch (Throwable t) {
            long now = System.currentTimeMillis();
            if (now - lastSkipLog > 4000L) {
                lastSkipLog = now;
                HLog.w("读取圆角失败，跳过变形：" + t);
            }
            return null;
        }
        if (r0 < 0f) {
            r0 = 0f;
        }
        float w0 = src.width();
        float h0 = src.height();
        float cx0 = src.centerX();
        float cy0 = src.centerY();
        long now = System.nanoTime();
        String implName = implementor.getClass().getSimpleName();
        float stretchK = Tuning.stretch(prefs, progress);
        float strength = Tuning.trailStrength(prefs); // 0..1.2
        float env = trailEnvelope(progress);

        float dx;
        float dy;
        float dw;
        float dh;
        float dr;
        float elongDbg;
        float vyDbg;
        synchronized (this) {
            boolean newSession = !primed || now - lastNs > SESSION_GAP_NS
                    || !animType.equals(lastAnimType) || !implName.equals(lastImpl);
            if (newSession) {
                vx = vy = vw = vh = 0f;
                double resp = Tuning.fluidResponse(prefs);
                double damp = Tuning.fluidDamping(prefs);
                sDx.start(0, 0, 0, now, resp, damp);
                sDy.start(0, 0, 0, now, resp, damp);
                sDw.start(0, 0, 0, now, resp, damp);
                sDh.start(0, 0, 0, now, resp, damp);
                sDr.start(0, 0, 0, now, resp, damp);
                primed = true;
            }
            float dt = Math.max(0.004f, (now - lastNs) / 1e9f);
            if (!newSession) {
                float k = 1f - (float) Math.exp(-dt / 0.045f); // ~45ms 平滑
                vx += ((cx0 - lastCx) / dt - vx) * k;
                vy += ((cy0 - lastCy) / dt - vy) * k;
                vw += ((w0 - lastW) / dt - vw) * k;
                vh += ((h0 - lastH) / dt - vh) * k;
            }
            lastNs = now;
            lastW = w0;
            lastH = h0;
            lastCx = cx0;
            lastCy = cy0;
            lastAnimType = animType;
            lastImpl = implName;

            // 目标形变（一阶拖尾 + 沿运动方向拉长）
            float sp = (float) Math.hypot(vx, vy);
            float targetElong = Genie.clamp(sp * 0.000095f * strength, 0f, 0.38f) * env;
            // 主方向：打开/收起绝大多数是纵向；横向滑动时按比例分配
            float dirY = sp > 1f ? Math.abs(vy) / sp : 1f;
            float targetDy = Genie.clamp(-vy * 0.022f * strength, -h0 * 0.13f, h0 * 0.13f) * env;
            float targetDx = Genie.clamp(-vx * 0.016f * strength, -w0 * 0.10f, w0 * 0.10f) * env;
            float targetDw = -w0 * targetElong * 0.42f * dirY;
            float targetDh = h0 * targetElong * (0.35f + 0.65f * dirY);
            float targetDr = r0 * targetElong * 0.85f;
            elongDbg = targetElong;
            vyDbg = vy;

            double resp = Tuning.fluidResponse(prefs);
            double damp = Tuning.fluidDamping(prefs);
            sDx.retarget(targetDx, now, resp, damp);
            sDy.retarget(targetDy, now, resp, damp);
            sDw.retarget(targetDw, now, resp, damp);
            sDh.retarget(targetDh, now, resp, damp);
            sDr.retarget(targetDr, now, resp, damp);
            dx = (float) sDx.value();
            dy = (float) sDy.value();
            dw = (float) sDw.value();
            dh = (float) sDh.value();
            dr = (float) sDr.value();
        }

        float w1 = Math.max(1f, w0 + dw);
        float h1 = Math.max(1f, h0 + dh);
        float cx1 = cx0 + dx;
        float cy1 = cy0 + dy;
        float r1 = Math.max(0f, r0 + dr);
        if (stretchK > 0.002f) {
            float[] out = new float[3];
            Tuning.deform(w1, h1, r1, stretchK, out);
            w1 = out[0];
            h1 = out[1];
            r1 = out[2];
        }

        boolean changed = Math.abs(w1 - w0) > 0.05f || Math.abs(h1 - h0) > 0.05f
                || Math.abs(cx1 - cx0) > 0.05f || Math.abs(cy1 - cy0) > 0.05f
                || Math.abs(r1 - r0) > 0.02f;
        if (!changed) {
            return null;
        }

        RectF outRect = new RectF(cx1 - w1 * 0.5f, cy1 - h1 * 0.5f, cx1 + w1 * 0.5f, cy1 + h1 * 0.5f);
        Object outRadii;
        try {
            float radScale = Math.min(w1 / Math.max(1f, w0), h1 / Math.max(1f, h0));
            float cap = Math.min(w1, h1) * 0.5f;
            outRadii = cRadii.newInstance(
                    Genie.clamp(rTL0 * radScale, 0f, cap),
                    Genie.clamp(rTR0 * radScale, 0f, cap),
                    Genie.clamp(rBR0 * radScale, 0f, cap),
                    Genie.clamp(rBL0 * radScale, 0f, cap));
        } catch (Throwable t) {
            return null;
        }

        long ms = System.currentTimeMillis();
        if (ms - lastLog > 100L) {
            lastLog = ms;
            HLog.i(String.format(java.util.Locale.US,
                    "拖尾[%s/%s] p=%.2f 源 %.0f×%.0f 拉长 %.0f%% 滞后 %.0f,%.0f 形变 %.0f×%.0f 速度 %.0f,%.0f",
                    animType, implName, progress, w0, h0, elongDbg * 100f, dx, dy,
                    w1, h1, vx, vy));
        }
        return new Object[]{outRect, outRadii};
    }

    /** 两端严格归零的包络：起手与落位时不改变原厂形状。 */
    private static float trailEnvelope(float progress) {
        float p = Genie.clamp(progress, 0f, 1f);
        double s = Math.sin(Math.PI * p);
        if (s <= 0.0) {
            return 0f;
        }
        return (float) Math.pow(s, 0.8);
    }

    /** 缓存 {@code getLastAnimType()} 方法，读当前动画类型名（OPEN_FROM_HOME / CLOSE_TO_HOME …）。 */
    private static final java.util.HashMap<Class<?>, Method> ANIM_TYPE_METHODS =
            new java.util.HashMap<>();

    static String animTypeOf(Object implementor) {
        if (implementor == null) {
            return "";
        }
        try {
            Class<?> c = implementor.getClass();
            Method m;
            synchronized (ANIM_TYPE_METHODS) {
                m = ANIM_TYPE_METHODS.get(c);
                if (m == null) {
                    m = c.getMethod("getLastAnimType");
                    ANIM_TYPE_METHODS.put(c, m);
                }
            }
            Object t = m.invoke(implementor);
            if (t instanceof Enum) {
                return ((Enum<?>) t).name();
            }
            return t == null ? "" : t.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /** 关闭总开关或退出时清空状态。 */
    void idle() {
        resetState();
    }

}
