package com.mws.hypergesture.xposed;

import android.graphics.RectF;

import com.mws.hypergesture.core.Spring;
import com.mws.hypergesture.core.Tuning;
import com.mws.hypergesture.rt.HLog;
import com.mws.hypergesture.rt.Prefs;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * 变形引擎（拉伸 + 流体拖尾）：
 *
 * <p>在 {@code LocalWindowAnimImplementor.onAnimUpdate(RectF currentRect, float progress, float alpha,
 * CornerRadii radii, ...)}（以及 FastLaunch 子类的同名重写）入口，<b>只改一次</b>每帧的窗口矩形
 * 与圆角，再放行给桌面自己的下游：
 *
 * <ul>
 *   <li><b>应用窗口</b>：{@code ClipAnimationHelper} 按 {@code currentRect} 的宽度等比缩放任务表面、
 *       按矩形宽高比裁剪 —— 纵向比例与圆角天然跟着矩形走，窗口内容正好填满变形后的圆角卡片；</li>
 *   <li><b>飞行图标</b>：{@code FloatingIconView2.update(...)} 收到同一个变形后的矩形与圆角，
 *       图标卡片的轮廓与窗口完全一致。</li>
 * </ul>
 *
 * <p>上一版只在 {@code FloatingIconView2} 里改图标矩形（后来又在窗口表面额外乘一个纵向矩阵），
 * 前者让图标变了、窗口没变，后者把已经贴合的窗口内容二次拉伸，都会在点击图标打开 / 上滑收起时
 * 出现「图标和窗口两个形状」的跳变。现在两者吃同一份矩形与圆角，且不再额外改窗口表面的矩阵。
 *
 * <p>流体拖尾：宽、高、圆角各有一根独立的滞后弹簧（{@link Spring#retarget}，response 跟随响应
 * 倍率），每帧追随主弹簧给出的矩形，再把滞后差按 {@code 流体拖尾 × 包络(p)} 混回矩形。包络在
 * p=0/1 时值与斜率都为 0，因此起飞与落位不会跳；动画间隔超过 180ms 或切换动画类型时重置滞后
 * 弹簧，不把上一段的余势带进下一段。
 */
final class MorphDriver {

    private static final MorphDriver INSTANCE = new MorphDriver();
    private static final long SESSION_GAP_NS = 180_000_000L;

    private final Spring lagW = new Spring();
    private final Spring lagH = new Spring();
    private final Spring lagR = new Spring();

    private long lastNs;
    private String lastAnimType = "";
    private boolean primed;
    private long lastLog;
    private long lastSkipLog;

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
                HLog.i("变形通道就绪：onAnimUpdate 同步改写窗口与图标的矩形/圆角");
            } catch (Throwable t) {
                HLog.w("变形反射初始化失败：" + t);
            } finally {
                reflectReady = true;
            }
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

    private void resetLag() {
        primed = false;
    }

    /**
     * 计算本帧变形。返回 null 表示保持原样；否则返回
     * {@code {RectF deformedRect, CornerRadii deformedRadii}}。
     */
    Object[] transform(RectF src, float progress, Object radii, Prefs prefs, String animType) {
        if (src == null || radii == null || src.isEmpty()) {
            return null;
        }
        if (!prefs.enabled() || !prefs.morphActive() || !prefs.appliesToAnim(animType)
                || !isIconFlight(animType)) {
            resetLag();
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
        long now = System.nanoTime();
        double lResp = Tuning.lagResponse(prefs, 0.58f);
        double lDamp = Tuning.lagDamping(prefs);

        float w1;
        float h1;
        float r1;
        float stretch;
        float lagK;
        synchronized (this) {
            boolean newSession = !primed || now - lastNs > SESSION_GAP_NS
                    || !animType.equals(lastAnimType);
            if (newSession) {
                lagW.start(w0, 0, w0, now, lResp, lDamp);
                lagH.start(h0, 0, h0, now, lResp, lDamp);
                lagR.start(r0, 0, r0, now, lResp, lDamp);
                primed = true;
            } else {
                lagW.retarget(w0, now, lResp, lDamp);
                lagH.retarget(h0, now, lResp, lDamp);
                lagR.retarget(r0, now, lResp, lDamp);
            }
            lastNs = now;
            lastAnimType = animType;

            lagK = Tuning.lag(prefs, progress);
            float dw = clamp((float) lagW.value() - w0, -w0 * 0.18f, w0 * 0.18f) * lagK;
            float dh = clamp((float) lagH.value() - h0, -h0 * 0.18f, h0 * 0.18f) * lagK;
            float dr = clamp((float) lagR.value() - r0, -r0 * 0.22f, r0 * 0.35f) * lagK;
            stretch = Tuning.stretch(prefs, progress);
            float[] out = new float[3];
            Tuning.deform(w0 + dw, h0 + dh, r0 + dr, stretch, out);
            w1 = out[0];
            h1 = out[1];
            r1 = out[2];
        }

        boolean changed = Math.abs(w1 - w0) > 0.05f || Math.abs(h1 - h0) > 0.05f
                || Math.abs(r1 - r0) > 0.02f;
        if (!changed) {
            return null;
        }

        RectF outRect = new RectF(src);
        float cx = src.centerX();
        float cy = src.centerY();
        outRect.left = cx - w1 / 2f;
        outRect.right = cx + w1 / 2f;
        outRect.top = cy - h1 / 2f;
        outRect.bottom = cy + h1 / 2f;

        Object outRadii;
        try {
            float radScale = r0 > 0.01f ? r1 / r0 : 1f;
            float cap = Math.min(w1, h1) * 0.5f;
            outRadii = cRadii.newInstance(
                    clamp(rTL0 * radScale, 0f, cap),
                    clamp(rTR0 * radScale, 0f, cap),
                    clamp(rBR0 * radScale, 0f, cap),
                    clamp(rBL0 * radScale, 0f, cap));
        } catch (Throwable t) {
            return null;
        }

        long ms = System.currentTimeMillis();
        if (ms - lastLog > 1500L) {
            lastLog = ms;
            HLog.i(String.format(java.util.Locale.US,
                    "变形[%s] 进度 %.2f 拉伸 %.2f 拖尾 %.2f 宽 %.0f→%.0f 高 %.0f→%.0f 圆角 %.1f→%.1f",
                    animType, progress, stretch, lagK, w0, w1, h0, h1, r0, r1));
        }
        return new Object[]{outRect, outRadii};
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

    /** 关闭总开关或退出时清空滞后状态。 */
    void idle() {
        resetLag();
    }

    static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
