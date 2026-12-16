package com.mws.hypergesture.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.mws.hypergesture.core.Spring;

/**
 * Material 3 Expressive（m3e）的一套小设计系统，纯 Android View 实现，不引 AndroidX。
 *
 * <p>角色（primary / container / surface / outline）、大圆角容器、药丸开关与分段按钮都按
 * M3E 的规范来：形状更圆、层级更靠色阶、选中态用形状变化而不是阴影。颜色优先取系统
 * 调色板（Android 12+ 的 {@code system_accent1_*} / {@code system_neutral1_*}），跟随壁纸
 * 主题色与深浅色；取不到时退回固定的 M3 基线紫。
 *
 * <p>{@link Pill} 开关的拇指回弹用本项目自己的 {@link Spring} —— 设置页里的每一次拨动
 * 都跑在跟手势动画同一套弹簧方程上。
 */
final class M3 {

    // ---- 颜色角色
    final int background;
    final int surface;
    final int surfaceHigh;
    final int surfaceHighest;
    final int onSurface;
    final int onSurfaceVariant;
    final int outline;
    final int primary;
    final int onPrimary;
    final int primaryContainer;
    final int onPrimaryContainer;
    final int tertiary;
    final int tertiaryContainer;
    final int onTertiaryContainer;
    final int success;
    final int successContainer;
    final boolean dark;

    private final Context ctx;

    M3(Context ctx) {
        this(ctx, true);
    }

    /**
     * @param dynamic 是否跟随壁纸取色（Monet）。false 时用固定紫调 —— 角色关系不变。
     */
    M3(Context ctx, boolean dynamic) {
        this.ctx = ctx;
        dark = (ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int a1 = dynamic ? sys(ctx, "system_accent1_500", 0xFF6750A4) : 0xFF6750A4;
        int a1c = dynamic ? sys(ctx, "system_accent1_100", 0xFFEADDFF) : 0xFFEADDFF;
        int a3 = dynamic ? sys(ctx, "system_accent3_500", 0xFF7D5260) : 0xFF7D5260;
        int a3c = dynamic ? sys(ctx, "system_accent3_100", 0xFFFFD8E4) : 0xFFFFD8E4;
        if (dark) {
            background = dynamic ? sys(ctx, "system_neutral1_900", 0xFF141218) : 0xFF141218;
            surface = blend(background, 0xFFFFFFFF, 0.05f);
            surfaceHigh = blend(surface, a1, 0.10f);
            surfaceHighest = blend(surface, a1, 0.16f);
            onSurface = dynamic ? sys(ctx, "system_neutral1_50", 0xFFE6E0E9) : 0xFFE6E0E9;
            onSurfaceVariant = blend(onSurface, background, 0.40f);
            outline = blend(onSurface, background, 0.72f);
            primary = lighten(a1, 0.35f);
            onPrimary = 0xFF1D1B20;
            primaryContainer = blend(background, a1, 0.42f);
            onPrimaryContainer = lighten(a1c, 0.10f);
            tertiary = lighten(a3, 0.30f);
            tertiaryContainer = blend(background, a3, 0.40f);
            onTertiaryContainer = lighten(a3c, 0.12f);
            success = 0xFF5BD98A;
            successContainer = blend(background, 0xFF5BD98A, 0.24f);
        } else {
            background = dynamic ? sys(ctx, "system_neutral1_10", 0xFFFEF7FF) : 0xFFFEF7FF;
            surface = dynamic ? sys(ctx, "system_neutral2_50", 0xFFFFFBFE) : 0xFFFFFBFE;
            surfaceHigh = blend(background, a1, 0.06f);
            surfaceHighest = blend(background, a1, 0.11f);
            onSurface = dynamic ? sys(ctx, "system_neutral1_900", 0xFF1D1B20) : 0xFF1D1B20;
            onSurfaceVariant = blend(onSurface, background, 0.30f);
            outline = blend(onSurface, background, 0.62f);
            primary = a1;
            onPrimary = 0xFFFFFFFF;
            primaryContainer = a1c;
            onPrimaryContainer = blend(a1, 0xFF000000, 0.55f);
            tertiary = a3;
            tertiaryContainer = a3c;
            onTertiaryContainer = blend(a3, 0xFF000000, 0.55f);
            success = 0xFF1F8A4C;
            successContainer = blend(background, 0xFF1F8A4C, 0.14f);
        }
    }

    // ---- 尺寸
    int dp(float v) {
        return Math.round(ctx.getResources().getDisplayMetrics().density * v);
    }

    float dpf(float v) {
        return ctx.getResources().getDisplayMetrics().density * v;
    }

    // ---- 排版：Expressive 的层级靠字号 + 字重 + 字距拉开
    TextView display(String s) {
        TextView t = text(s, 34, onSurface, 700);
        t.setLetterSpacing(-0.02f);
        t.setLineSpacing(dp(2), 1f);
        return t;
    }

    TextView headline(String s) {
        TextView t = text(s, 22, onSurface, 700);
        t.setLetterSpacing(-0.01f);
        return t;
    }

    TextView title(String s) {
        return text(s, 16, onSurface, 600);
    }

    TextView body(String s) {
        TextView t = text(s, 14, onSurfaceVariant, 400);
        t.setLineSpacing(dp(3), 1f);
        return t;
    }

    TextView label(String s) {
        TextView t = text(s, 12, onSurfaceVariant, 600);
        t.setLetterSpacing(0.04f);
        return t;
    }

    TextView mono(String s) {
        TextView t = text(s, 12, onSurfaceVariant, 400);
        t.setTypeface(Typeface.MONOSPACE);
        t.setLineSpacing(dp(2), 1f);
        return t;
    }

    TextView text(String s, float sizeSp, int color, int weight) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL), weight >= 600
                ? Typeface.BOLD : Typeface.NORMAL);
        return t;
    }

    // ---- 形状
    GradientDrawable shape(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** 一张 32dp 大圆角的容器卡片。M3E 的容器层级靠色阶区分，不靠阴影。 */
    LinearLayout card(int color) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(shape(color, 32));
        l.setPadding(dp(20), dp(10), dp(20), dp(10));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = dp(12);
        l.setLayoutParams(p);
        return l;
    }

    View gap(int h) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(h)));
        return v;
    }

    View divider() {
        View v = new View(ctx);
        v.setBackgroundColor(blend(outline, background, 0.75f));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.6f)));
        p.topMargin = dp(4);
        p.bottomMargin = dp(4);
        v.setLayoutParams(p);
        return v;
    }

    // ---- 组件

    /** 一行：左边标题 + 说明，右边开关。整行可点。 */
    View row(String title, String sub, boolean value, Compound c) {
        LinearLayout r = new LinearLayout(ctx);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(12), 0, dp(12));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(title(title));
        if (sub != null) {
            TextView s = body(sub);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            s.setPadding(0, dp(3), 0, 0);
            texts.addView(s);
        }
        r.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Pill pill = new Pill(this, value);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(52), dp(32));
        lp.leftMargin = dp(12);
        pill.setLayoutParams(lp);
        pill.onChange = c;
        r.addView(pill);
        r.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                pill.toggle();
            }
        });
        return r;
    }

    interface Compound {
        void onChanged(boolean value);
    }

    /** 滑块 + 药丸读数。{@code scale} 把 0..1 的滑块值映射成显示的数。 */
    View slider(String title, String sub, float value, float min, float max,
                String unit, float scale, int decimals, final FloatC c) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(12), 0, dp(14));

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(title(title), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView read = text(format(value * scale, decimals) + unit, 13, onPrimaryContainer, 600);
        read.setBackground(shape(primaryContainer, 999));
        read.setPadding(dp(10), dp(3), dp(10), dp(3));
        head.addView(read);
        box.addView(head);

        if (sub != null) {
            TextView s = body(sub);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            s.setPadding(0, dp(3), 0, dp(6));
            box.addView(s);
        }

        SeekBar bar = new SeekBar(ctx);
        bar.setMax(1000);
        bar.setProgressDrawable(track());
        bar.setThumb(thumb());
        bar.setSplitTrack(false);
        bar.setProgress(Math.round((value - min) / (max - min) * 1000f));
        bar.setPadding(0, dp(8), 0, dp(8));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                float v = min + (max - min) * (p / 1000f);
                read.setText(format(v * scale, decimals) + unit);
                // 读数轻轻跳一下：拖动时「数值在跟手」这件事才看得见。
                read.animate().cancel();
                read.setScaleX(1.08f);
                read.setScaleY(1.08f);
                read.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                if (fromUser && c != null) {
                    c.onChanged(v);
                }
            }

            public void onStartTrackingTouch(SeekBar sb) {
            }

            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
        box.addView(bar);
        return box;
    }

    interface FloatC {
        void onChanged(float v);
    }

    static String format(float v, int decimals) {
        if (decimals <= 0) {
            return String.valueOf(Math.round(v));
        }
        return String.format(java.util.Locale.US, "%." + decimals + "f", v);
    }

    interface IntC {
        void onChanged(int v);
    }

    /**
     * 分段选择（M3E 的 segmented button）：一排等宽的药丸，选中的那个填主色。
     */
    static final class Segmented extends LinearLayout {

        private final M3 m;
        private final TextView[] items;
        private int selected;
        IntC onChange;

        Segmented(M3 m, String[] labels, int selected) {
            super(m.ctx);
            this.m = m;
            this.selected = selected;
            setOrientation(HORIZONTAL);
            items = new TextView[labels.length];
            for (int i = 0; i < labels.length; i++) {
                final int index = i;
                TextView t = m.text(labels[i], 12.5f, m.onSurface, 600);
                t.setGravity(Gravity.CENTER);
                t.setPadding(m.dp(4), m.dp(10), m.dp(4), m.dp(10));
                t.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (index == selected) {
                            return;
                        }
                        select(index);
                        if (onChange != null) {
                            onChange.onChanged(index);
                        }
                    }
                });
                LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
                if (i > 0) {
                    lp.leftMargin = m.dp(6);
                }
                addView(t, lp);
                items[i] = t;
            }
            apply();
        }

        /** 只改选中态，不回调。 */
        void select(int index) {
            if (index < 0 || index >= items.length) {
                return;
            }
            selected = index;
            apply();
        }

        private void apply() {
            for (int i = 0; i < items.length; i++) {
                boolean on = i == selected;
                items[i].setBackground(m.shape(on ? m.primary : m.surfaceHigh, 999));
                items[i].setTextColor(on ? m.onPrimary : m.onSurface);
            }
        }
    }

    /**
     * 多行药丸选择（M3E 的 segmented / chip group）：每行 {@code columns} 个等宽药丸，
     * 选中态填主色。预设变多后（7 个）比单行分段按钮更清楚，手指也更好点。
     */
    static final class ChipFlow extends LinearLayout {

        private final M3 m;
        private final TextView[] items;
        private int selected;
        IntC onChange;

        ChipFlow(M3 m, String[] labels, int columns, int selected) {
            super(m.ctx);
            this.m = m;
            this.selected = selected;
            setOrientation(VERTICAL);
            items = new TextView[labels.length];
            int rows = (labels.length + columns - 1) / columns;
            for (int r = 0; r < rows; r++) {
                LinearLayout row = new LinearLayout(m.ctx);
                row.setOrientation(HORIZONTAL);
                LayoutParams rlp = new LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (r > 0) {
                    rlp.topMargin = m.dp(6);
                }
                addView(row, rlp);
                for (int col = 0; col < columns; col++) {
                    final int index = r * columns + col;
                    if (index >= labels.length) {
                        View spacer = new View(m.ctx);
                        row.addView(spacer, new LayoutParams(0, 1, 1f));
                        continue;
                    }
                    TextView t = m.text(labels[index], 12.5f, m.onSurface, 600);
                    t.setGravity(Gravity.CENTER);
                    t.setPadding(m.dp(4), m.dp(10), m.dp(4), m.dp(10));
                    t.setOnClickListener(new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (index == selected) {
                                return;
                            }
                            select(index);
                            if (onChange != null) {
                                onChange.onChanged(index);
                            }
                        }
                    });
                    LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
                    if (col > 0) {
                        lp.leftMargin = m.dp(6);
                    }
                    row.addView(t, lp);
                    items[index] = t;
                }
            }
            apply();
        }

        /** 只改选中态，不回调。 */
        void select(int index) {
            if (index < 0 || index >= items.length) {
                return;
            }
            selected = index;
            apply();
        }

        private void apply() {
            for (int i = 0; i < items.length; i++) {
                if (items[i] == null) {
                    continue;
                }
                boolean on = i == selected;
                items[i].setBackground(m.shape(on ? m.primary : m.surfaceHigh, 999));
                items[i].setTextColor(on ? m.onPrimary : m.onSurface);
            }
        }
    }

    private GradientDrawable track() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(blend(primary, surface, 0.70f));
        g.setCornerRadius(dp(999));
        g.setSize(1, dp(10));
        return g;
    }

    private GradientDrawable thumb() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(primary);
        g.setCornerRadius(dp(999));
        g.setSize(dp(6), dp(24));
        return g;
    }

    /** 药丸按钮。 */
    View button(String s, int bg, int fg, View.OnClickListener l) {
        TextView t = text(s, 14, fg, 600);
        t.setGravity(Gravity.CENTER);
        t.setBackground(shape(bg, 999));
        t.setPadding(dp(22), dp(13), dp(22), dp(13));
        t.setOnClickListener(l);
        press(t);
        return t;
    }

    /** 轻量按钮：用于卡片里的次要操作。 */
    TextView action(String s, View.OnClickListener l) {
        TextView t = text(s, 13.5f, primary, 600);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(11), dp(14), dp(11));
        t.setBackground(shape(surfaceHigh, 999));
        t.setOnClickListener(l);
        press(t);
        return t;
    }

    /** 按下去缩小一点、松手弹回。 */
    private void press(final View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        view.animate().cancel();
                        view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().cancel();
                        view.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
    }

    /** 小节标题。 */
    View section(String s) {
        TextView t = label(s);
        t.setPadding(dp(8), dp(14), dp(8), dp(8));
        return t;
    }

    // ---- 工具
    private static int sys(Context ctx, String name, int def) {
        int id = ctx.getResources().getIdentifier(name, "color", "android");
        if (id == 0) {
            return def;
        }
        try {
            return ctx.getColor(id);
        } catch (Throwable t) {
            return def;
        }
    }

    static int blend(int a, int b, float f) {
        f = Math.max(0f, Math.min(1f, f));
        int ar = Color.red(a), ag = Color.green(a), ab = Color.blue(a);
        int br = Color.red(b), bg = Color.green(b), bb = Color.blue(b);
        return Color.rgb((int) (ar + (br - ar) * f), (int) (ag + (bg - ag) * f),
                (int) (ab + (bb - ab) * f));
    }

    private static int lighten(int c, float f) {
        return blend(c, 0xFFFFFFFF, f);
    }

    // ---------------------------------------------------------------- 开关

    /**
     * M3E 的药丸开关：拇指不是瞬间移位，而是走过去 —— 用本项目的临界阻尼弹簧，
     * 关闭时是小圆、打开时拉长成药丸。
     */
    static final class Pill extends View {

        private final M3 m;
        private final Spring pos = new Spring();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float response = 0.28f;
        private boolean on;
        private long last;
        Compound onChange;

        Pill(M3 m, boolean initial) {
            super(m.ctx);
            this.m = m;
            this.on = initial;
            pos.start(initial ? 1 : 0, 0, initial ? 1 : 0, 0L, response, 1.0);
            setClickable(true);
            setFocusable(true);
            setMinimumWidth(m.dp(52));
            setMinimumHeight(m.dp(36));
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggle();
                }
            });
        }

        void toggle() {
            on = !on;
            long now = System.nanoTime();
            pos.retarget(on ? 1 : 0, now, response, 1.0);
            last = now;
            invalidate();
            if (onChange != null) {
                onChange.onChanged(on);
            }
        }

        boolean value() {
            return on;
        }

        @Override
        protected void onDraw(Canvas c) {
            long now = System.nanoTime();
            if (last == 0) {
                last = now;
            }
            pos.evaluate(now);
            if (!pos.isSettled(0.002)) {
                postInvalidateOnAnimation();
            }
            float t = (float) pos.value();
            float w = getWidth();
            float h = getHeight();
            float radius = h / 2f;
            r.set(0, 0, w, h);
            int track = M3.blend(m.surfaceHighest, m.primary, t);
            paint.setColor(track);
            c.drawRoundRect(r, radius, radius, paint);

            float thumbW = h * (0.55f + 0.28f * t);
            float thumbH = h * 0.55f;
            float cx = h * 0.5f + (w - h) * t;
            float cy = h / 2f;
            int fg = M3.blend(m.outline, m.onPrimary, t);
            paint.setColor(fg);
            r.set(cx - thumbW / 2f, cy - thumbH / 2f, cx + thumbW / 2f, cy + thumbH / 2f);
            c.drawRoundRect(r, thumbH / 2f, thumbH / 2f, paint);
        }
    }
}
