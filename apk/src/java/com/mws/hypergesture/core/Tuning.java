package com.mws.hypergesture.core;

import com.mws.hypergesture.rt.Prefs;

/**
 * 参数换算：把 {@link Prefs} 里的用户设置映射成实际写进动画的数值。
 *
 * <p>模块的 hook 与设置页的预览共用这一份公式，所以「预览里看到的弹簧与变形」就是
 * 「系统手势实际跑的形状」。
 */
public final class Tuning {

    public static final float MIN_RESPONSE = 0.06f;
    public static final float MAX_RESPONSE = 2.2f;
    public static final float MIN_DAMPING = 0.15f;
    public static final float MAX_DAMPING = 1.4f;
    /** BlurView 的半径是 int 像素；上限留到 360，避免异常固件把半径撑爆。 */
    public static final float MAX_BLUR = 360f;

    private Tuning() {
    }

    /**
     * 弹簧 response（秒）。
     *
     * <p>绝对弹簧组预设（iOS 26 / Liquid）直接查 {@link SpringProfiles} 的表；否则用系统原值
     * 除以响应倍率 —— <b>响应倍率越大，response 越小，动画越快</b>（1.4× = 比原厂快 40%）。
     *
     * @param animType {@code RectFSpringAnim.AnimType} 名字（决定打开/关闭/拖拽类别）
     * @param key      属性名（{@code centerX} / {@code Width} / {@code Radius} …）
     */
    public static float response(Prefs p, String animType, String key, float base) {
        float[] t = SpringProfiles.target(p.springProfile(), animType, key);
        if (t != null) {
            return clamp(t[1], MIN_RESPONSE, MAX_RESPONSE);
        }
        return clamp(base / p.responseScale(), MIN_RESPONSE, MAX_RESPONSE);
    }

    /** 弹簧阻尼比：绝对弹簧组查表；否则有覆盖用覆盖值，没有则系统原值乘以阻尼倍率。 */
    public static float damping(Prefs p, String animType, String key, float base) {
        float[] t = SpringProfiles.target(p.springProfile(), animType, key);
        if (t != null) {
            return clamp(t[0], MIN_DAMPING, MAX_DAMPING);
        }
        float o = p.dampingOverride();
        if (o > 0f) {
            return clamp(o, MIN_DAMPING, MAX_DAMPING);
        }
        return clamp(base * p.dampingScale(), MIN_DAMPING, MAX_DAMPING);
    }

    /** 手势背景模糊半径（像素）。 */
    public static float blur(Prefs p, float base) {
        return clamp(base * p.blurScale(), 0f, MAX_BLUR);
    }

    // ---------------------------------------------------------------- 变形

    /**
     * 变形包络：p∈[0,1]（0 = 贴在图标上，1 = 全屏窗口）。
     *
     * <p>用平滑的非对称钟形 {@code p^2 (1-p)^2.6}（归一化到峰值 1，峰值 p≈0.435）：
     * 在两端点函数值与斜率都为 0 —— 起手不会突然「蹦」一下，落位时也和真实图标/窗口
     * 严丝合缝，这是上一版 {@code p^0.6(1-p)^1.1} 在起点斜率无穷大造成跳变的原因。
     * 峰值略偏向窗口一侧：打开时刚离开图标那一段、收起时接近落位那一段变形最明显，
     * 对应 iOS genie 的「液体被拉长再吸回去」的观感。
     */
    public static float morphEnvelope(float progress) {
        float x = clamp(progress, 0f, 1f);
        if (x <= 0f || x >= 1f) {
            return 0f;
        }
        double a = 2.0;
        double b = 2.6;
        double peakP = a / (a + b);
        double peak = Math.pow(peakP, a) * Math.pow(1.0 - peakP, b);
        double e = Math.pow(x, a) * Math.pow(1.0 - x, b) / peak;
        return clamp((float) e, 0f, 1f);
    }

    /** 变形拉伸量：0 表示保持原厂形状。 */
    public static float stretch(Prefs p, float progress) {
        return p.morphStretch() * morphEnvelope(progress);
    }

    /** 流体拖尾的混合系数：把滞后的图标形状按这个比例混入当前形状。 */
    public static float lag(Prefs p, float progress) {
        return p.morphLag() * morphEnvelope(progress);
    }

    /** 拖尾弹簧的 response（秒）：同样受响应倍率影响（倍率越大越快、拖得越短）。 */
    public static float lagResponse(Prefs p, float base) {
        return clamp(base / p.responseScale(), 0.14f, 1.2f);
    }

    /** 拖尾弹簧的阻尼比：Liquid 预设更弹，其余接近临界。 */
    public static float lagDamping(Prefs p) {
        return p.springProfile() == SpringProfiles.PROFILE_LIQUID ? 0.72f : 0.90f;
    }

    /**
     * 液态拉伸：把宽 w、高 h、圆角 radius 按拉伸强度 s（0..1）变形，结果写入 out[0..2]。
     *
     * <ul>
     *   <li>长边（高度不小于宽度时为高）拉长 ×(1 + 0.26 s)，短边收窄 ×(1 − 0.12 s)，中心不变；</li>
     *   <li>圆角 ×(1 + 0.45 s)，封顶在短边一半；</li>
     *   <li>结果保证宽高 ≥ 1、圆角 ≥ 0。</li>
     * </ul>
     *
     * <p>幅度按「像液体、但不畸形」校准：Liquid 预设（s=0.6）≈ 高 +15.6%、宽 −7.2%、
     * 圆角 +27%；滑块拉满（s=1）≈ 高 +26%、宽 −12%、圆角 +45%。
     * hook（窗口 + 图标共用同一矩形）与预览共用这一份实现。
     */
    public static void deform(float w, float h, float radius, float s, float[] out) {
        float grow = 1f + 0.26f * s;
        float squeeze = 1f - 0.12f * s;
        float nw;
        float nh;
        if (h >= w) {
            nh = h * grow;
            nw = w * squeeze;
        } else {
            nw = w * grow;
            nh = h * squeeze;
        }
        nw = Math.max(1f, nw);
        nh = Math.max(1f, nh);
        float nr = radius * (1f + 0.45f * s);
        float cap = Math.min(nw, nh) * 0.5f;
        if (nr > cap) {
            nr = cap;
        }
        if (nr < 0f) {
            nr = 0f;
        }
        out[0] = nw;
        out[1] = nh;
        out[2] = nr;
    }

    public static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
