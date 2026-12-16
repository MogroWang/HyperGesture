package com.mws.hypergesture.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import com.mws.hypergesture.core.Genie;
import com.mws.hypergesture.core.Spring;
import com.mws.hypergesture.core.Tuning;
import com.mws.hypergesture.rt.Prefs;

/**
 * 变形预览：桌面上的一扇窗口被「倒回」图标。
 *
 * <p>按 iOS 26/27 genie 的逐行模型实现（见 {@link Genie}）：窗口纵向分 {@link Genie#ROWS} 行，
 * 每一行都是一整扇窗口，用位置 / 尺寸 / 圆角五根闭式弹簧（{@link Spring}）从起点飞向终点，
 * 只是 response 乘以该行的因子 {@code f(v) = 1 + m·g − 2m·g·e(v)}：
 *
 * <ul>
 *   <li>打开：m=0.231 作用于全部弹簧，靠近图标的行整体滞后；</li>
 *   <li>关闭：m=0.45 只作用于水平中心与宽度，靠近图标的行先收窄，上下边缘保持窗口自身的运动。</li>
 * </ul>
 *
 * <p>每一帧把 9 行拟合成合成器着色器用的两行形式（顶 / 底行的宽度与中心偏移 + √u 混合），
 * 再按行把窗口内容画到锥形圆角形状里 —— 与系统窗口获得逐行着色时的观感一致。
 * 弹簧参数由当前设置经 {@link Tuning} 换算，与模块 hook 同一套公式。
 */
final class MorphPreviewView extends View {

    private static final int N = Genie.ROWS;

    private static final class Row {
        final Spring cx = new Spring();
        final Spring w = new Spring();
        final Spring cy = new Spring();
        final Spring h = new Spring();
        final Spring r = new Spring();
    }

    private final Prefs prefs;
    private final M3 m;

    private final Row[] rows = new Row[N];
    private final float[] ys = new float[N];
    private final float[] ws = new float[N];
    private final float[] cs = new float[N];
    private final Genie.Shape shape = new Genie.Shape();

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path contour = new Path();
    private final RectF tmp = new RectF();
    private final RectF strip = new RectF();
    private final Rect srcRect = new Rect();

    private static final int CONTENT_W = 420;
    private static final int CONTENT_H = 930;
    private Bitmap content;

    /** 目标：0 = 收进图标，1 = 全屏窗口。初始停在桌面（图标），一段时间后自动演示展开。 */
    private float targetP = 0f;
    private float progress = 0f;

    private boolean dragging;
    private float downY;
    private float downP;
    private long lastMoveNs;
    private float dragVelocity; // 进度/秒
    private long lastTouchNs;
    private long lastAutoNs;
    private boolean initialized;

    MorphPreviewView(Context ctx, Prefs prefs) {
        super(ctx);
        this.prefs = prefs;
        this.m = new M3(ctx, prefs.dynamicColor());
        for (int i = 0; i < N; i++) {
            rows[i] = new Row();
        }
        stroke.setStyle(Paint.Style.STROKE);
        setClickable(true);
        setFocusable(true);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        lastAutoNs = System.nanoTime();
        postInvalidateOnAnimation();
    }

    private void ensureInit(long now) {
        if (initialized || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        initialized = true;
        if (content == null) {
            content = buildContent();
        }
        float w = iconSize();
        float h = iconSize();
        for (Row row : rows) {
            row.cx.start(iconCx(), 0, iconCx(), now, 0.3, 1.0);
            row.w.start(w, 0, w, now, 0.3, 1.0);
            row.cy.start(iconCy(), 0, iconCy(), now, 0.3, 1.0);
            row.h.start(h, 0, h, now, 0.3, 1.0);
            row.r.start(iconRadius(), 0, iconRadius(), now, 0.3, 1.0);
        }
    }

    // ---- 当前设置换算出的弹簧参数（与模块 hook 同一公式）
    private float resp(String key, boolean opening) {
        String type = opening ? "OPEN_FROM_HOME" : "CLOSE_TO_HOME";
        return Tuning.response(prefs, type, key, "Radius".equals(key) ? 0.34f : 0.40f);
    }

    private float damp(String key, boolean opening) {
        String type = opening ? "OPEN_FROM_HOME" : "CLOSE_TO_HOME";
        return Tuning.damping(prefs, type, key, 0.90f);
    }

    // ---- 几何
    private float iconSize() {
        float min = Math.min(getWidth(), getHeight());
        return Math.max(m.dpf(42f), min * 0.22f);
    }

    private float iconCx() {
        return getWidth() * 0.5f;
    }

    private float iconCy() {
        return getHeight() * 0.76f;
    }

    private float iconRadius() {
        return iconSize() * 0.26f;
    }

    private float fullCx() {
        return getWidth() * 0.5f;
    }

    private float fullCy() {
        return getHeight() * 0.5f;
    }

    private float fullW() {
        return getWidth();
    }

    private float fullH() {
        return getHeight();
    }

    private float fullRadius() {
        return m.dpf(22f);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    // ---- 目标切换

    /** 把 9 行从当前位置/速度送往 targetP。 */
    private void startTarget(long now, float vp) {
        boolean opening = targetP > 0.5f;
        float tcx = lerp(iconCx(), fullCx(), targetP);
        float tcy = lerp(iconCy(), fullCy(), targetP);
        float tw = Math.max(1f, lerp(iconSize(), fullW(), targetP));
        float th = Math.max(1f, lerp(iconSize(), fullH(), targetP));
        float tr = Math.max(0f, lerp(iconRadius(), fullRadius(), targetP));

        // genie 的 g：图标在完整窗口中的纵向位置；打开时取反（图标一侧的行滞后）
        float g = Genie.genieG(iconCy(), fullCy() - fullH() * 0.5f, fullH());
        // genie 强度：流体拖尾滑杆 0 关闭，0.45（Liquid）≈ 1.0，拉满略强
        float strength = Math.min(1.7f, prefs.morphLag() / 0.30f);
        float gEff = (opening ? -g : g) * strength;

        float spanCx = fullCx() - iconCx();
        float spanCy = fullCy() - iconCy();
        float spanW = fullW() - iconSize();
        float spanH = fullH() - iconSize();
        float spanR = fullRadius() - iconRadius();

        for (int i = 0; i < N; i++) {
            float v = i / (float) (N - 1);
            float f = Genie.rowFactor(gEff, v, opening);
            float fx = 1f + (f - 1f) * Math.min(1.6f, Math.max(0.0f, prefs.morphLag() / 0.30f));
            float fy = opening ? fx : 1f;
            Row row = rows[i];
            row.cx.start(row.cx.value(), vp * spanCx, tcx, now,
                    resp("centerX", opening) * fx, damp("centerX", opening));
            row.w.start(row.w.value(), vp * spanW, tw, now,
                    resp("Width", opening) * fx, damp("Width", opening));
            row.cy.start(row.cy.value(), vp * spanCy, tcy, now,
                    resp("centerY", opening) * fy, damp("centerY", opening));
            row.h.start(row.h.value(), vp * spanH, th, now,
                    resp("Height", opening) * fy, damp("Height", opening));
            row.r.start(row.r.value(), vp * spanR, tr, now,
                    resp("Radius", opening) * (opening ? fx : 1f), damp("Radius", opening));
        }
    }

    /** 手指直接控制：9 行都贴在同一几何上（拖动中不出现滞后），并保留松手速度。 */
    private void setImmediate(float p, float vp, long now) {
        progress = p;
        float cx = lerp(iconCx(), fullCx(), p);
        float cy = lerp(iconCy(), fullCy(), p);
        float w = Math.max(1f, lerp(iconSize(), fullW(), p));
        float h = Math.max(1f, lerp(iconSize(), fullH(), p));
        float r = Math.max(0f, lerp(iconRadius(), fullRadius(), p));
        float spanCx = fullCx() - iconCx();
        float spanCy = fullCy() - iconCy();
        float spanW = fullW() - iconSize();
        float spanH = fullH() - iconSize();
        float spanR = fullRadius() - iconRadius();
        for (Row row : rows) {
            row.cx.start(cx, vp * spanCx, cx, now, 0.3, 1.0);
            row.w.start(w, vp * spanW, w, now, 0.3, 1.0);
            row.cy.start(cy, vp * spanCy, cy, now, 0.3, 1.0);
            row.h.start(h, vp * spanH, h, now, 0.3, 1.0);
            row.r.start(r, vp * spanR, r, now, 0.3, 1.0);
        }
        // 当前 9 行取同一几何，避免下一帧 fit 用到旧值
        for (int i = 0; i < N; i++) {
            float v = i / (float) (N - 1);
            cs[i] = cx;
            ws[i] = w;
            ys[i] = cy + (v - 0.5f) * h;
        }
        Genie.fit(ys, ws, cs, N, shape);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        long now = System.nanoTime();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                downY = e.getY();
                downP = progress;
                lastMoveNs = now;
                dragVelocity = 0f;
                lastTouchNs = now;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!dragging) {
                    return true;
                }
                float dy = downY - e.getY();
                float p = clamp(downP + dy / (getHeight() * 0.62f), 0f, 1f);
                long dt = now - lastMoveNs;
                if (dt > 1_000_000L) {
                    float dp = p - progress;
                    float v = dp / (dt / 1e9f);
                    dragVelocity = clamp(dragVelocity * 0.6f + v * 0.4f, -9f, 9f);
                    lastMoveNs = now;
                }
                lastTouchNs = now;
                setImmediate(p, dragVelocity, now);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!dragging) {
                    return true;
                }
                dragging = false;
                lastTouchNs = now;
                float v = dragVelocity;
                if (v > 1.2f) {
                    targetP = 1f;
                } else if (v < -1.2f) {
                    targetP = 0f;
                } else {
                    targetP = progress < 0.5f ? 0f : 1f;
                }
                startTarget(now, v);
                lastAutoNs = now;
                postInvalidateOnAnimation();
                return true;
            }
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = System.nanoTime();
        ensureInit(now);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || !initialized) {
            return;
        }
        // 自动演示：闲置 2.6s 后每 1.8s 切换一次目标
        if (!dragging && now - lastTouchNs > 2_600_000_000L && now - lastAutoNs > 1_800_000_000L) {
            targetP = targetP > 0.5f ? 0f : 1f;
            startTarget(now, 0f);
            lastAutoNs = now;
        }

        // 逐行求值
        float avgW = 0f;
        float avgR = 0f;
        for (int i = 0; i < N; i++) {
            Row row = rows[i];
            row.cx.evaluate(now);
            row.w.evaluate(now);
            row.cy.evaluate(now);
            row.h.evaluate(now);
            row.r.evaluate(now);
            float v = i / (float) (N - 1);
            float rw = Math.max(1f, (float) row.w.value());
            float rh = Math.max(1f, (float) row.h.value());
            cs[i] = (float) row.cx.value();
            ws[i] = rw;
            ys[i] = (float) row.cy.value() + (v - 0.5f) * rh;
            avgW += rw;
            avgR += Math.max(0f, (float) row.r.value());
        }
        avgW /= N;
        avgR /= N;
        Genie.fit(ys, ws, cs, N, shape);
        progress = clamp((avgW - iconSize()) / Math.max(1f, fullW() - iconSize()), 0f, 1f);

        // ---------- 背景（裁成圆角卡片）
        float cardR = m.dpf(28f);
        contour.reset();
        tmp.set(0, 0, w, h);
        contour.addRoundRect(tmp, cardR, cardR, Path.Direction.CW);
        int save = c.save();
        c.clipPath(contour);

        int top = M3.blend(m.primaryContainer, m.background, m.dark ? 0.55f : 0.35f);
        int bottom = M3.blend(m.tertiaryContainer, m.background, m.dark ? 0.62f : 0.55f);
        paint.setShader(new LinearGradient(0, 0, 0, h, top, bottom, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        paint.setColor(M3.blend(m.tertiaryContainer, bottom, 0.35f));
        c.drawCircle(w * 0.86f, h * 0.16f, Math.min(w, h) * 0.30f, paint);
        paint.setColor(M3.blend(m.primaryContainer, top, 0.45f));
        c.drawCircle(w * 0.10f, h * 0.92f, Math.min(w, h) * 0.24f, paint);

        // ---------- 桌面层：应用图标网格 + 底栏，随窗口展开淡出
        float homeAlpha = clamp(1f - progress * 1.5f, 0f, 1f);
        if (homeAlpha > 0.01f) {
            drawHomeLayer(c, w, h, homeAlpha);
        }

        // ---------- 目标图标
        float isz = iconSize();
        tmp.set(iconCx() - isz / 2f, iconCy() - isz / 2f, iconCx() + isz / 2f, iconCy() + isz / 2f);
        drawAppIcon(c, tmp, iconRadius(), 0.30f + 0.70f * clamp(1f - progress * 1.2f, 0f, 1f));

        // ---------- 正在飞行的窗口（genie 锥形）
        drawGenieWindow(c, avgR, clamp((shape.width() - isz * 0.94f) / Math.max(1f, fullW() * 0.16f), 0f, 1f));

        c.restoreToCount(save);

        // ---------- 画布上的提示
        float stretch = Tuning.stretch(prefs, progress);
        float spread = shape.width() > 1f ? Math.abs(shape.wTop - shape.wBottom) : 0f;
        String hint;
        if (prefs.morphLag() > 0.02f && progress > 0.02f && progress < 0.98f) {
            hint = "genie 锥度 " + Math.round(spread * 100f) + "% · 拉伸 " + Math.round(stretch * 100f) + "%";
        } else if (prefs.morphLag() > 0.02f) {
            hint = "流体拖尾 " + Math.round(prefs.morphLag() * 100f) + "%";
        } else if (stretch > 0.02f) {
            hint = "变形拉伸 " + Math.round(stretch * 100f) + "%";
        } else {
            hint = "按住上下拖 · 松手看弹簧";
        }
        paint.setTextSize(m.dpf(11.5f));
        paint.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        paint.setColor(m.onSurface);
        float tw = paint.measureText(hint);
        tmp.set(m.dpf(12f), m.dpf(12f), m.dpf(12f) + tw + m.dpf(20f), m.dpf(12f) + m.dpf(26f));
        paint.setColor(M3.blend(m.surface, m.background, 0.12f));
        paint.setAlpha(235);
        c.drawRoundRect(tmp, m.dpf(999f), m.dpf(999f), paint);
        paint.setAlpha(255);
        paint.setColor(m.onSurface);
        c.drawText(hint, tmp.left + m.dpf(10f), tmp.centerY() - (paint.descent() + paint.ascent()) / 2f, paint);

        postInvalidateOnAnimation();
    }

    /**
     * 按合成器着色器的两行混合画 genie 锥形窗口：
     * 每行宽度 w(u) = mix(wTop, wBottom, φ(u))，中心 c(u) = mix(cxTop, cxBottom, φ(u))，
     * 内容按行横向映射到该行宽度（与 sf_genie.sksl 相同的 x′ 映射），圆角随行宽收窄。
     */
    private void drawGenieWindow(Canvas c, float radius, float alpha) {
        if (alpha <= 0.01f || content == null) {
            return;
        }
        float L = shape.left;
        float T = shape.top;
        float W = Math.max(1f, shape.width());
        float H = Math.max(1f, shape.height());
        float ecx = (shape.left + shape.right) * 0.5f;
        float r = Math.min(radius, Math.min(W, H) * 0.42f);
        float topHalf = 0.5f * shape.wTop * W;
        float botHalf = 0.5f * shape.wBottom * W;
        r = Math.min(r, Math.min(topHalf, botHalf));
        float topCx = ecx + shape.cxTop * W;
        float botCx = ecx + shape.cxBottom * W;

        // 锥形轮廓 + 四个圆角
        contour.reset();
        float rFrac = H > 1f ? Math.min(0.35f, r / H) : 0f;
        contour.moveTo(topCx - topHalf + r, T);
        contour.lineTo(topCx + topHalf - r, T);
        float rTopX = edgeRight(shape, ecx, W, Math.min(1f, rFrac));
        contour.quadTo(topCx + topHalf, T, rTopX, T + r);
        int edgeSteps = 12;
        for (int i = 1; i <= edgeSteps; i++) {
            float u = lerp(rFrac, 1f - rFrac, i / (float) edgeSteps);
            contour.lineTo(edgeRight(shape, ecx, W, u), T + u * H);
        }
        float rBotX = edgeRight(shape, ecx, W, Math.max(0f, 1f - rFrac));
        contour.quadTo(botCx + botHalf, T + H, botCx + botHalf - r, T + H);
        contour.lineTo(botCx - botHalf + r, T + H);
        contour.quadTo(botCx - botHalf, T + H, edgeLeft(shape, ecx, W, 1f - rFrac), T + H - r);
        for (int i = edgeSteps - 1; i >= 1; i--) {
            float u = lerp(rFrac, 1f - rFrac, i / (float) edgeSteps);
            contour.lineTo(edgeLeft(shape, ecx, W, u), T + u * H);
        }
        contour.quadTo(topCx - topHalf, T, topCx - topHalf + r, T);
        contour.close();

        int save = c.save();
        c.clipPath(contour);
        int strips = 40;
        float du = 1f / strips;
        int bw = content.getWidth();
        int bh = content.getHeight();
        for (int i = 0; i < strips; i++) {
            float u0 = i * du;
            float u1 = (i + 1) * du;
            float um = (u0 + u1) * 0.5f;
            float phi = Genie.blend(um, shape.sign);
            float halfW = 0.5f * lerp(shape.wTop, shape.wBottom, phi) * W;
            float cx = ecx + lerp(shape.cxTop, shape.cxBottom, phi) * W;
            float y0 = T + u0 * H;
            float y1 = T + u1 * H + 0.6f; // 轻叠 0.6px 避免条带缝隙
            strip.set(cx - halfW, y0, cx + halfW, y1);
            int sy0 = Math.round(u0 * (bh - 1));
            int sy1 = Math.round(u1 * (bh - 1));
            if (sy1 <= sy0) {
                sy1 = Math.min(bh, sy0 + 1);
            }
            srcRect.set(0, sy0, bw, sy1);
            paint.setAlpha(Math.round(255 * clamp(alpha, 0f, 1f)));
            c.drawBitmap(content, srcRect, strip, paint);
        }
        paint.setAlpha(255);
        c.restoreToCount(save);

        // 细窗框
        stroke.setStrokeWidth(Math.max(1f, m.dpf(1f)));
        stroke.setColor(M3.blend(m.outline, m.surface, 0.55f));
        stroke.setAlpha(Math.round(70 * alpha));
        c.drawPath(contour, stroke);
        stroke.setAlpha(255);
    }

    private static float edgeRight(Genie.Shape s, float ecx, float W, float u) {
        float phi = Genie.blend(u, s.sign);
        float half = 0.5f * lerp(s.wTop, s.wBottom, phi) * W;
        float cx = ecx + lerp(s.cxTop, s.cxBottom, phi) * W;
        return cx + half;
    }

    private static float edgeLeft(Genie.Shape s, float ecx, float W, float u) {
        float phi = Genie.blend(u, s.sign);
        float half = 0.5f * lerp(s.wTop, s.wBottom, phi) * W;
        float cx = ecx + lerp(s.cxTop, s.cxBottom, phi) * W;
        return cx - half;
    }

    /** 把伪应用内容画到固定尺寸的位图，供按行采样。 */
    private Bitmap buildContent() {
        Bitmap bmp = Bitmap.createBitmap(CONTENT_W, CONTENT_H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        RectF r = new RectF(0, 0, CONTENT_W, CONTENT_H);
        c.drawColor(m.surface);
        // 顶栏
        paint.setColor(m.background);
        c.drawRect(0, 0, CONTENT_W, 120, paint);
        paint.setColor(m.primary);
        c.drawCircle(64, 76, 28, paint);
        paint.setColor(M3.blend(m.onSurface, m.surface, 0.55f));
        c.drawRoundRect(new RectF(112, 58, 320, 82), 12, 12, paint);
        c.drawRoundRect(new RectF(112, 92, 240, 104), 6, 6, paint);
        // 大卡片
        paint.setColor(M3.blend(m.primaryContainer, m.surface, 0.35f));
        c.drawRoundRect(new RectF(28, 164, CONTENT_W - 28, 390), 32, 32, paint);
        paint.setColor(m.onPrimaryContainer);
        c.drawRoundRect(new RectF(60, 204, 260, 232), 14, 14, paint);
        paint.setColor(M3.blend(m.onPrimaryContainer, m.primaryContainer, 0.5f));
        c.drawRoundRect(new RectF(60, 252, 350, 270), 9, 9, paint);
        c.drawRoundRect(new RectF(60, 284, 300, 302), 9, 9, paint);
        paint.setColor(m.primary);
        c.drawRoundRect(new RectF(60, 326, 200, 362), 18, 18, paint);
        // 两个列表卡片
        for (int i = 0; i < 3; i++) {
            float top = 430 + i * 148;
            paint.setColor(M3.blend(m.surfaceHighest, m.surface, 0.35f));
            c.drawRoundRect(new RectF(28, top, CONTENT_W - 28, top + 124), 28, 28, paint);
            paint.setColor(M3.blend(m.primaryContainer, m.surface, 0.4f));
            c.drawRoundRect(new RectF(56, top + 26, 112, top + 82), 18, 18, paint);
            paint.setColor(M3.blend(m.onSurface, m.surface, 0.35f));
            c.drawRoundRect(new RectF(136, top + 34, 340, top + 54), 10, 10, paint);
            paint.setColor(M3.blend(m.onSurfaceVariant, m.surface, 0.55f));
            c.drawRoundRect(new RectF(136, top + 66, 290, top + 78), 6, 6, paint);
            paint.setColor(M3.blend(m.onSurfaceVariant, m.surface, 0.60f));
            c.drawRoundRect(new RectF(136, top + 88, 240, top + 98), 5, 5, paint);
        }
        return bmp;
    }

    private void drawHomeLayer(Canvas c, int w, int h, float alpha) {
        int col = M3.blend(m.onSurfaceVariant, m.primaryContainer, 0.35f);
        paint.setColor(col);
        paint.setAlpha(Math.round(110 * alpha));
        float size = m.dpf(20f);
        float gap = (w - size * 4f) / 5f;
        for (int row = 0; row < 2; row++) {
            for (int i = 0; i < 4; i++) {
                float l = gap + i * (size + gap);
                float t = m.dpf(38f) + row * (size + m.dpf(16f));
                if (t + size > h * 0.55f) {
                    continue;
                }
                tmp.set(l, t, l + size, t + size);
                c.drawRoundRect(tmp, size * 0.28f, size * 0.28f, paint);
            }
        }
        float dockTop = h - m.dpf(46f);
        paint.setAlpha(Math.round(80 * alpha));
        for (int i = 0; i < 4; i++) {
            float l = gap + i * (size + gap);
            tmp.set(l, dockTop, l + size, dockTop + size);
            c.drawRoundRect(tmp, size * 0.28f, size * 0.28f, paint);
        }
        paint.setAlpha(255);
    }

    private void drawAppIcon(Canvas c, RectF r, float radius, float alpha) {
        paint.setColor(m.primary);
        paint.setAlpha(Math.round(255 * clamp(alpha, 0f, 1f)));
        c.drawRoundRect(r, radius, radius, paint);
        paint.setAlpha(255);
        float s = r.width();
        paint.setColor(0xFFFFFFFF);
        tmp.set(r.left + s * 0.24f, r.top + s * 0.26f, r.right - s * 0.24f, r.top + s * 0.52f);
        c.drawRoundRect(tmp, s * 0.06f, s * 0.06f, paint);
        paint.setColor(0xCCFFFFFF);
        tmp.set(r.left + s * 0.24f, r.top + s * 0.60f, r.right - s * 0.38f, r.top + s * 0.66f);
        c.drawRoundRect(tmp, s * 0.03f, s * 0.03f, paint);
    }
}
