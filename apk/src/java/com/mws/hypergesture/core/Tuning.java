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
     * 两端点函数值与斜率都为 0 —— 起手不「蹦」、落位与真实图标/窗口严丝合缝。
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

    /**
     * 流体拖尾强度：0 关闭，1 为完整幅度，1.2 略加强。
     * 滑杆 0–0.8 映射为 0–1.2（Liquid 0.45 → 0.675，滑杆拉满 0.8 → 1.2）。
     */
    public static float trailStrength(Prefs p) {
        return clamp(p.morphLag() * 1.5f, 0f, 1.2f);
    }

    /** 拖尾形变弹簧的 response：Liquid 更快更弹，其余随响应倍率。 */
    public static float fluidResponse(Prefs p) {
        int profile = p.springProfile();
        if (profile == SpringProfiles.PROFILE_LIQUID) {
            return 0.13f;
        }
        if (profile == SpringProfiles.PROFILE_IOS26) {
            return 0.18f;
        }
        return clamp(0.20f / p.responseScale(), 0.08f, 0.6f);
    }

    /** 拖尾形变弹簧的阻尼比：Liquid 明显回弹，其余接近临界。 */
    public static float fluidDamping(Prefs p) {
        return p.springProfile() == SpringProfiles.PROFILE_LIQUID ? 0.62f : 0.86f;
    }

    /**
     * 液态拉伸：把宽 w、高 h、圆角 radius 按拉伸强度 s（0..1）变形，结果写入 out[0..2]。
     * 长边拉长 ×(1 + 0.26 s)、短边收窄 ×(1 − 0.12 s)，圆角 ×(1 + 0.45 s) 且 ≤ 短边一半。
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
