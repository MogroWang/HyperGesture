package com.mws.hypergesture.core;

/**
 * iOS 26/27「genie」流体拖尾的行模型（依据公开的 SBSwitcherGenieEffectView 常量与
 * NothingKit / 小翁同学丶《如何为移动操作系统构建连贯、可打断、可并行的现代手势动画系统》）。
 *
 * <p>窗口沿纵向分成 {@link #ROWS} 行，每一行都是一整扇窗口，用同一组弹簧从起点飞到终点，
 * 只是 response 乘以该行的因子：
 *
 * <pre>
 *   f(v) = 1 + m·g − 2·m·g·e(v)
 * </pre>
 *
 * <ul>
 *   <li>{@code v∈[0,1]}：行在窗口中的归一化纵坐标（0 顶、1 底）；</li>
 *   <li>{@code g = clamp(2·(y_icon − y_top)/h − 1, −1, 1)}，负值再乘 0.75：
 *       图标在窗口底端时 g=+1，在顶端时 g=−1；打开时取 −g；</li>
 *   <li>{@code e(v) = √v}（g≥0）或 {@code 1 − √(1−v)}（g<0）；</li>
 *   <li>打开时 m = {@link #M_OPEN}=0.231，作用于该行全部弹簧（靠近图标的行整体滞后，
 *       图标一侧的边缘先随窗口中心移动，再展开）；</li>
 *   <li>关闭时 m = {@link #M_CLOSE}=0.45，只作用于水平方向的中心与宽度（靠近图标的行
 *       先收窄，上下边缘保持窗口自身的运动），远端行因子封顶在 1（与窗口同时落地）。</li>
 * </ul>
 *
 * <p>外形用合成器着色器同样的两行形式表达：只取顶行与底行的宽度 wt、wb 与中心偏移
 * ct、cb（以外接矩形宽度为单位），中间行用混合函数 φ(u) = √u 或 1−√(1−u) 插值。
 * 9 行按最小二乘拟合到这两行，取残差较小的 φ。hook 与设置页预览共用这一份数学。
 */
public final class Genie {

    public static final int ROWS = 9;
    public static final float M_OPEN = 0.231f;
    public static final float M_CLOSE = 0.45f;
    public static final float OPEN_MULTIPLIER = 1f;

    private Genie() {
    }

    public static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** 图标中心相对窗口的 genie 位置：图标在窗口底端 +1、顶端 −1，负值 ×0.75。 */
    public static float genieG(float iconCenterY, float windowTop, float windowHeight) {
        if (windowHeight <= 0.01f) {
            return 0f;
        }
        float g = clamp(2f * (iconCenterY - windowTop) / windowHeight - 1f, -1f, 1f);
        return g < 0f ? g * 0.75f : g;
    }

    /** 行 v 的 response 因子；opening 时全部弹簧取 f，关闭时只作用于水平方向且封顶 1。 */
    public static float rowFactor(float g, float v, boolean opening) {
        float m = opening ? M_OPEN : M_CLOSE;
        float vv = clamp(v, 0f, 1f);
        float e = g >= 0f ? (float) Math.sqrt(vv) : (float) (1.0 - Math.sqrt(1.0 - vv));
        float f = 1f + m * g - 2f * m * g * e;
        return opening ? f : Math.min(f, 1f);
    }

    /** 两行着色器外形的混合函数。 */
    public static float blend(float u, int sign) {
        float x = clamp(u, 0f, 1f);
        return sign > 0 ? (float) Math.sqrt(x) : (float) (1.0 - Math.sqrt(1.0 - x));
    }

    /** 拟合结果：外接矩形 + 顶/底行的宽度、中心偏移（以外接矩形宽度为单位）+ 混合符号。 */
    public static final class Shape {
        /** 外接矩形（屏幕坐标）。 */
        public float left, top, right, bottom;
        /** 顶行：宽度、中心 x（均以外接矩形宽度为单位，中心是相对外接矩形中心的偏移）。 */
        public float wTop, cxTop;
        /** 底行：同上。 */
        public float wBottom, cxBottom;
        /** +1 → φ=√u；−1 → φ=1−√(1−u)。 */
        public int sign = 1;

        public float width() {
            return right - left;
        }

        public float height() {
            return bottom - top;
        }
    }

    /**
     * 把 9 行（y / w / cx 三个数组，长度任意）最小二乘拟合成两行。
     *
     * @param rows 行数（≥2）
     */
    public static void fit(float[] ys, float[] ws, float[] cs, int rows, Shape out) {
        int n = Math.max(2, Math.min(rows, Math.min(ys.length, Math.min(ws.length, cs.length))));
        float top = Float.MAX_VALUE;
        float bottom = -Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            if (ys[i] < top) {
                top = ys[i];
            }
            if (ys[i] > bottom) {
                bottom = ys[i];
            }
        }
        if (bottom < top + 1f) {
            float c = (top + bottom) * 0.5f;
            top = c - 0.5f;
            bottom = c + 0.5f;
        }
        float span = bottom - top;
        double best = Double.MAX_VALUE;
        float bestWt = 1f;
        float bestWb = 1f;
        float bestCt = 0f;
        float bestCb = 0f;
        int bestSign = out.sign != 0 ? out.sign : 1;
        for (int s : new int[]{1, -1}) {
            double s00 = 0, s01 = 0, s11 = 0;
            double w0 = 0, w1 = 0, c0 = 0, c1 = 0;
            for (int i = 0; i < n; i++) {
                float u = clamp((ys[i] - top) / span, 0f, 1f);
                double f = blend(u, s);
                double g = 1.0 - f;
                s00 += g * g;
                s01 += g * f;
                s11 += f * f;
                w0 += g * ws[i];
                w1 += f * ws[i];
                c0 += g * cs[i];
                c1 += f * cs[i];
            }
            double det = s00 * s11 - s01 * s01;
            if (Math.abs(det) < 1e-9) {
                continue;
            }
            double wa = (w0 * s11 - w1 * s01) / det;
            double wb = (w1 * s00 - w0 * s01) / det;
            double ca = (c0 * s11 - c1 * s01) / det;
            double cb = (c1 * s00 - c0 * s01) / det;
            double err = 0;
            for (int i = 0; i < n; i++) {
                float u = clamp((ys[i] - top) / span, 0f, 1f);
                double f = blend(u, s);
                double dw = wa + (wb - wa) * f - ws[i];
                double dc = ca + (cb - ca) * f - cs[i];
                err += dw * dw + dc * dc;
            }
            if (err < best - 1e-6 || (Math.abs(err - best) <= 1e-6 && s == bestSign)) {
                best = err;
                bestWt = (float) Math.max(1.0, wa);
                bestWb = (float) Math.max(1.0, wb);
                bestCt = (float) ca;
                bestCb = (float) cb;
                bestSign = s;
            }
        }
        // 外接矩形：两端的圆/中心都要包住（等价于按端行算左/右边界的并集）
        float left = Float.MAX_VALUE;
        float right = -Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            float l = cs[i] - ws[i] * 0.5f;
            float r = cs[i] + ws[i] * 0.5f;
            if (l < left) {
                left = l;
            }
            if (r > right) {
                right = r;
            }
        }
        // 端行拟合可能比实际行略宽，外接矩形取两者较大者，避免着色器把两端裁掉
        float lFit = Math.min(bestCt - bestWt * 0.5f, bestCb - bestWb * 0.5f);
        float rFit = Math.max(bestCt + bestWt * 0.5f, bestCb + bestWb * 0.5f);
        left = Math.min(left, lFit);
        right = Math.max(right, rFit);
        if (right < left + 1f) {
            right = left + 1f;
        }
        float ew = right - left;
        float ecx = (left + right) * 0.5f;
        out.left = left;
        out.top = top;
        out.right = right;
        out.bottom = bottom;
        out.wTop = clamp(bestWt / ew, 0.05f, 2f);
        out.wBottom = clamp(bestWb / ew, 0.05f, 2f);
        out.cxTop = clamp((bestCt - ecx) / ew, -1f, 1f);
        out.cxBottom = clamp((bestCb - ecx) / ew, -1f, 1f);
        out.sign = bestSign;
    }
}
