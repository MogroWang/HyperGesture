package com.mws.hypergesture.core;

import com.mws.hypergesture.rt.Prefs;

/**
 * 参数换算：把 {@link Prefs} 里的用户设置映射成实际写进动画的数值。
 *
 * <p>模块的 hook 与设置页的预览共用这一份公式，所以「预览里看到的弹簧」就是
 * 「系统手势实际跑的弹簧」。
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

    /** 弹簧 response（秒）：系统原值乘以响应倍率。 */
    public static float response(Prefs p, float base) {
        return clamp(base * p.responseScale(), MIN_RESPONSE, MAX_RESPONSE);
    }

    /** 弹簧阻尼比：有覆盖用覆盖值，否则系统原值乘以阻尼倍率。 */
    public static float damping(Prefs p, float base) {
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

    /**
     * 变形拉伸量：飞行中段最强、两头归零（bell = 4p(1-p)）。
     * 返回 0 表示保持原厂形状。
     */
    public static float stretch(Prefs p, float progress) {
        float x = clamp(progress, 0f, 1f);
        float bell = 4f * x * (1f - x);
        return p.morphStretch() * bell;
    }

    public static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
