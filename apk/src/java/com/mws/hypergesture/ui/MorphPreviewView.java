package com.mws.hypergesture.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import com.mws.hypergesture.core.Spring;
import com.mws.hypergesture.core.Tuning;
import com.mws.hypergesture.rt.Prefs;

/**
 * 变形预览：桌面上的一扇窗口被「倒回」图标。
 *
 * <p>位置、尺寸、圆角各用一根闭式求值的弹簧（{@link Spring}），参数由当前设置经
 * {@link Tuning} 换算而来 —— 与模块在系统桌面里改写 {@code SpringParamsProvider} 的公式
 * 完全一致；飞行中段的液态拉伸同样用 {@link Tuning#stretch} 计算。所以这里看到的回弹、
 * 拖尾与拉伸，就是手势动画实际会跑的曲线。
 *
 * <p>交互：按住画面上下拖，松手后弹簧接管；一段时间不操作会自动循环演示。
 */
final class MorphPreviewView extends View {

    private final Prefs prefs;
    private final M3 m;

    private final Spring scx = new Spring();
    private final Spring scy = new Spring();
    private final Spring sw = new Spring();
    private final Spring sh = new Spring();
    private final Spring sr = new Spring();

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF tmp = new RectF();
    private final Path clip = new Path();

    /** 目标：0 = 收进图标，1 = 全屏窗口。初始停在桌面（图标），一段时间后自动演示展开。 */
    private float targetP = 0f;
    private float progress = 0f;

    private boolean dragging;
    private float downY;
    private float downP;
    private float lastMoveY;
    private long lastMoveNs;
    private float dragVelocity; // 进度/秒
    private long lastTouchNs;
    private long lastAutoNs;
    private boolean initialized;

    MorphPreviewView(Context ctx, Prefs prefs) {
        super(ctx);
        this.prefs = prefs;
        this.m = new M3(ctx, prefs.dynamicColor());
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
        if (initialized && getWidth() > 0 && getHeight() > 0) {
            return;
        }
        if (getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        initialized = true;
        float resp = baseResponse();
        float damp = baseDamping();
        scx.start(lerp(iconCx(), fullCx(), progress), 0, lerp(iconCx(), fullCx(), progress), now, resp, damp);
        scy.start(lerp(iconCy(), fullCy(), progress), 0, lerp(iconCy(), fullCy(), progress), now, resp, damp);
        sw.start(lerp(iconSize(), fullW(), progress), 0, lerp(iconSize(), fullW(), progress), now, resp, damp);
        sh.start(lerp(iconSize(), fullH(), progress), 0, lerp(iconSize(), fullH(), progress), now, resp, damp);
        sr.start(lerp(iconRadius(), fullRadius(), progress), 0, lerp(iconRadius(), fullRadius(), progress), now, radiusResponse(), damp);
    }

    // ---- 当前设置换算出的弹簧参数（与模块 hook 同一公式）
    private float baseResponse() {
        return 0.40f;
    }

    private float radiusResponse() {
        return 0.34f;
    }

    private float baseDamping() {
        return 0.90f;
    }

    private float resp() {
        return Tuning.response(prefs, baseResponse());
    }

    private float radiusResp() {
        return Tuning.response(prefs, radiusResponse());
    }

    private float damp() {
        return Tuning.damping(prefs, baseDamping());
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
    private void startTarget(long now) {
        float resp = resp();
        float respR = radiusResp();
        float d = damp();
        scx.retarget(lerp(iconCx(), fullCx(), targetP), now, resp, d);
        scy.retarget(lerp(iconCy(), fullCy(), targetP), now, resp, d);
        sw.retarget(lerp(iconSize(), fullW(), targetP), now, resp, d);
        sh.retarget(lerp(iconSize(), fullH(), targetP), now, resp, d);
        sr.retarget(lerp(iconRadius(), fullRadius(), targetP), now, respR, d);
    }

    private void setImmediate(float p, float vp, long now) {
        progress = p;
        float resp = resp();
        float respR = radiusResp();
        float d = damp();
        float spanX = fullCx() - iconCx();
        float spanY = fullCy() - iconCy();
        float spanW = fullW() - iconSize();
        float spanH = fullH() - iconSize();
        float spanR = fullRadius() - iconRadius();
        scx.start(lerp(iconCx(), fullCx(), p), vp * spanX, lerp(iconCx(), fullCx(), p), now, resp, d);
        scy.start(lerp(iconCy(), fullCy(), p), vp * spanY, lerp(iconCy(), fullCy(), p), now, resp, d);
        sw.start(Math.max(1f, lerp(iconSize(), fullW(), p)), vp * spanW, Math.max(1f, lerp(iconSize(), fullW(), p)), now, resp, d);
        sh.start(Math.max(1f, lerp(iconSize(), fullH(), p)), vp * spanH, Math.max(1f, lerp(iconSize(), fullH(), p)), now, resp, d);
        sr.start(Math.max(0f, lerp(iconRadius(), fullRadius(), p)), vp * spanR, Math.max(0f, lerp(iconRadius(), fullRadius(), p)), now, respR, d);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        long now = System.nanoTime();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                downY = e.getY();
                downP = progress;
                lastMoveY = e.getY();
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
                    // 平滑一点，手抖不至于让初速度爆掉
                    dragVelocity = clamp(dragVelocity * 0.6f + v * 0.4f, -9f, 9f);
                    lastMoveY = e.getY();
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
                // 手指的方向比位置更能说明意图：快速上甩就算当时还没过中点也回桌面
                float v = dragVelocity;
                if (v > 1.2f) {
                    targetP = 1f;
                } else if (v < -1.2f) {
                    targetP = 0f;
                } else {
                    targetP = progress < 0.5f ? 0f : 1f;
                }
                float resp = resp();
                float respR = radiusResp();
                float d = damp();
                scx.start(scx.value(), v * (fullCx() - iconCx()), lerp(iconCx(), fullCx(), targetP), now, resp, d);
                scy.start(scy.value(), v * (fullCy() - iconCy()), lerp(iconCy(), fullCy(), targetP), now, resp, d);
                sw.start(sw.value(), v * (fullW() - iconSize()), lerp(iconSize(), fullW(), targetP), now, resp, d);
                sh.start(sh.value(), v * (fullH() - iconSize()), lerp(iconSize(), fullH(), targetP), now, resp, d);
                sr.start(sr.value(), v * (fullRadius() - iconRadius()), lerp(iconRadius(), fullRadius(), targetP), now, respR, d);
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
            startTarget(now);
            lastAutoNs = now;
        }
        scx.evaluate(now);
        scy.evaluate(now);
        sw.evaluate(now);
        sh.evaluate(now);
        sr.evaluate(now);

        float cx = (float) scx.value();
        float cy = (float) scy.value();
        float cw = Math.max(1f, (float) sw.value());
        float ch = Math.max(1f, (float) sh.value());
        float rad = Math.max(0f, (float) sr.value());

        // 归一化进度：0 = 图标大小，1 = 全屏
        float p = clamp((cw - iconSize()) / Math.max(1f, fullW() - iconSize()), 0f, 1f);
        float stretch = Tuning.stretch(prefs, p);
        if (stretch > 0.002f) {
            float grow = 1f + 0.38f * stretch;
            float squeeze = 1f - 0.20f * stretch;
            if (ch >= cw) {
                ch *= grow;
                cw *= squeeze;
            } else {
                cw *= grow;
                ch *= squeeze;
            }
            rad = Math.min(rad * (1f + 0.80f * stretch), Math.min(cw, ch) * 0.5f);
        }

        // ---------- 背景（裁成圆角卡片）
        float cardR = m.dpf(28f);
        clip.reset();
        tmp.set(0, 0, w, h);
        clip.addRoundRect(tmp, cardR, cardR, Path.Direction.CW);
        int save = c.save();
        c.clipPath(clip);

        int top = M3.blend(m.primaryContainer, m.background, m.dark ? 0.55f : 0.35f);
        int bottom = M3.blend(m.tertiaryContainer, m.background, m.dark ? 0.62f : 0.55f);
        paint.setShader(new LinearGradient(0, 0, 0, h, top, bottom, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        // 装饰形状：一大一小两个圆，M3E 的「形状语言」
        paint.setColor(M3.blend(m.tertiaryContainer, bottom, 0.35f));
        c.drawCircle(w * 0.86f, h * 0.16f, Math.min(w, h) * 0.30f, paint);
        paint.setColor(M3.blend(m.primaryContainer, top, 0.45f));
        c.drawCircle(w * 0.10f, h * 0.92f, Math.min(w, h) * 0.24f, paint);

        // ---------- 桌面层：应用图标网格 + 底栏，随窗口展开淡出
        float homeAlpha = clamp(1f - p * 1.5f, 0f, 1f);
        if (homeAlpha > 0.01f) {
            drawHomeLayer(c, w, h, homeAlpha);
        }

        // ---------- 目标图标
        float isz = iconSize();
        tmp.set(iconCx() - isz / 2f, iconCy() - isz / 2f, iconCx() + isz / 2f, iconCy() + isz / 2f);
        drawAppIcon(c, tmp, iconRadius(), 0.30f + 0.70f * clamp(1f - p * 1.2f, 0f, 1f));

        // ---------- 正在飞行的窗口
        rect.set(cx - cw / 2f, cy - ch / 2f, cx + cw / 2f, cy + ch / 2f);
        float windowAlpha = clamp((cw - isz * 0.94f) / Math.max(1f, fullW() * 0.16f), 0f, 1f);
        if (windowAlpha > 0.01f) {
            drawWindow(c, rect, rad, windowAlpha);
        }

        c.restoreToCount(save);

        // ---------- 画布上的提示
        String hint = stretch > 0.02f
                ? "变形拉伸 " + Math.round(stretch * 100f) + "%"
                : "按住上下拖 · 松手看弹簧";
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

        // 继续动画：自动演示循环期间一直重绘
        postInvalidateOnAnimation();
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
        // 底栏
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
        // 图标里的白色窗格
        float s = r.width();
        paint.setColor(0xFFFFFFFF);
        tmp.set(r.left + s * 0.24f, r.top + s * 0.26f, r.right - s * 0.24f, r.top + s * 0.52f);
        c.drawRoundRect(tmp, s * 0.06f, s * 0.06f, paint);
        paint.setColor(0xCCFFFFFF);
        tmp.set(r.left + s * 0.24f, r.top + s * 0.60f, r.right - s * 0.38f, r.top + s * 0.66f);
        c.drawRoundRect(tmp, s * 0.03f, s * 0.03f, paint);
    }

    private void drawWindow(Canvas c, RectF r, float radius, float alpha) {
        float w = r.width();
        float h = r.height();
        int save = c.save();
        float rad = Math.min(radius, Math.min(w, h) * 0.5f);
        clip.reset();
        clip.addRoundRect(r, rad, rad, Path.Direction.CW);
        c.clipPath(clip);
        // 窗口底色
        paint.setColor(m.surface);
        paint.setAlpha(Math.round(255 * alpha));
        c.drawRect(r, paint);
        paint.setAlpha(255);

        // 伪应用内容：顶栏 + 两张卡片 + 列表行，全部按窗口比例缩放
        float pad = Math.max(2f, w * 0.07f);
        float mini = Math.min(w, h) / 300f; // 内容尺度
        if (mini > 0.18f) {
            paint.setColor(M3.blend(m.primaryContainer, m.surface, 0.25f));
            paint.setAlpha(Math.round(255 * alpha));
            tmp.set(r.left + pad, r.top + pad, r.right - pad, r.top + pad + 46f * mini);
            c.drawRoundRect(tmp, 18f * mini, 18f * mini, paint);
            paint.setColor(m.primary);
            float dot = 16f * mini;
            c.drawCircle(tmp.left + 14f * mini + dot, tmp.centerY(), dot, paint);

            paint.setColor(M3.blend(m.surfaceHighest, m.surface, 0.2f));
            for (int i = 0; i < 2; i++) {
                float top = r.top + pad + 58f * mini + i * 62f * mini;
                if (top + 46f * mini > r.bottom - pad) {
                    break;
                }
                tmp.set(r.left + pad, top, r.right - pad, top + 46f * mini);
                c.drawRoundRect(tmp, 16f * mini, 16f * mini, paint);
                paint.setColor(M3.blend(m.onSurfaceVariant, m.surface, 0.55f));
                tmp.set(r.left + pad + 14f * mini, top + 14f * mini,
                        r.right - pad - 30f * mini, top + 22f * mini);
                c.drawRoundRect(tmp, 4f * mini, 4f * mini, paint);
                tmp.set(r.left + pad + 14f * mini, top + 27f * mini,
                        r.right - pad - 70f * mini, top + 33f * mini);
                c.drawRoundRect(tmp, 3f * mini, 3f * mini, paint);
                paint.setColor(M3.blend(m.surfaceHighest, m.surface, 0.2f));
            }
        }
        c.restoreToCount(save);
        // 窗框
        stroke.setStrokeWidth(Math.max(1f, m.dpf(1f)));
        stroke.setColor(M3.blend(m.outline, m.surface, 0.55f));
        stroke.setAlpha(Math.round(70 * alpha));
        tmp.set(r.left + 0.5f, r.top + 0.5f, r.right - 0.5f, r.bottom - 0.5f);
        c.drawRoundRect(tmp, rad, rad, stroke);
        stroke.setAlpha(255);
    }
}
