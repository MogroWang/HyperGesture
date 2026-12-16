package com.mws.hypergesture.ui;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.mws.hypergesture.rt.BuildInfo;
import com.mws.hypergesture.rt.Updater;

import java.util.List;

/**
 * 历史版本弹窗：完全自定义的胶囊/大圆角浮层（非系统 AlertDialog），挂在 Activity 内容视图上，
 * 带淡入 + 上浮动画、遮罩点击关闭、返回键关闭；列表实时反映下载中 / 可安装状态。
 */
final class HistoryPopup {

    interface Host {
        List<Updater.Release> releases();

        boolean loading();

        String error();

        boolean downloadBusy();

        boolean isDownloading(Updater.Release r);

        void install(Updater.Release r);

        void reload();
    }

    private final Activity act;
    private final M3 m3;
    private final Host host;
    private final FrameLayout parent;

    private FrameLayout root;
    private LinearLayout card;
    private LinearLayout listBox;
    private boolean shown;

    HistoryPopup(Activity act, M3 m3, Host host) {
        this.act = act;
        this.m3 = m3;
        this.host = host;
        this.parent = act.findViewById(android.R.id.content);
    }

    boolean isShown() {
        return shown;
    }

    void show() {
        if (shown || parent == null) {
            return;
        }
        shown = true;
        build();
        if (root.getParent() == null) {
            parent.addView(root, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        root.requestApplyInsets();
        root.setAlpha(0f);
        card.setTranslationY(m3.dpf(34f));
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        root.animate().alpha(1f).setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
        card.animate().translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(260).setInterpolator(new DecelerateInterpolator()).start();
    }

    void dismiss() {
        if (!shown || root == null) {
            return;
        }
        shown = false;
        final View r = root;
        root = null;
        card = null;
        listBox = null;
        r.animate().alpha(0f).setDuration(150).withEndAction(new Runnable() {
            @Override
            public void run() {
                if (r.getParent() instanceof ViewGroup) {
                    ((ViewGroup) r.getParent()).removeView(r);
                }
            }
        }).start();
    }

    /** 重建列表（数据或下载状态变化时调用）。 */
    void refresh() {
        if (!shown || listBox == null) {
            return;
        }
        listBox.removeAllViews();
        populate(listBox);
    }

    private void build() {
        root = new FrameLayout(act);
        root.setClickable(true);
        root.setBackgroundColor(0x9A000000);
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(0, bars.top, 0, bars.bottom);
                return insets;
            }
        });

        card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 吃掉点击，不关闭
            }
        });
        GradientDrawable bg = m3.shape(m3.surfaceHigh, 32);
        bg.setStroke(Math.max(1, m3.dp(1f)), M3.blend(m3.outline, m3.surfaceHigh, 0.62f));
        card.setBackground(bg);
        card.setElevation(m3.dpf(18f));
        int pad = m3.dp(18);
        card.setPadding(pad, m3.dp(16), pad, m3.dp(14));

        // 标题行
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(act);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = m3.title("历史版本");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f);
        titles.addView(title);
        TextView sub = m3.body("GitHub Releases · 选中版本右侧「安装」下载并拉起系统安装器");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        sub.setPadding(0, m3.dp(2), 0, 0);
        titles.addView(sub);
        head.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView close = m3.text("关闭", 13f, m3.onSurfaceVariant, 600);
        close.setGravity(Gravity.CENTER);
        close.setPadding(m3.dp(14), m3.dp(8), m3.dp(14), m3.dp(8));
        close.setBackground(m3.shape(m3.surfaceHighest, 999));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        head.addView(close);
        card.addView(head);

        View div = m3.divider();
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, m3.dp(0.6f)));
        dlp.topMargin = m3.dp(12);
        dlp.bottomMargin = m3.dp(4);
        card.addView(div, dlp);

        // 滚动列表：按内容收缩，最高约屏幕 56%
        int screenH = act.getResources().getDisplayMetrics().heightPixels;
        int listH = Math.max(m3.dp(260), Math.round(screenH * 0.56f));
        ScrollView sv = new MaxScrollView(act, listH);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        sv.setClipToPadding(false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = m3.dp(8);
        listBox = new LinearLayout(act);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(m3.dp(2), 0, m3.dp(2), m3.dp(4));
        sv.addView(listBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(sv, slp);

        populate(listBox);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        int hmar = m3.dp(18);
        clp.leftMargin = hmar;
        clp.rightMargin = hmar;
        root.addView(card, clp);
    }

    private void populate(LinearLayout box) {
        List<Updater.Release> list = host.releases();
        boolean loading = host.loading();
        String err = host.error();
        if (loading && (list == null || list.isEmpty())) {
            box.addView(padText("正在获取版本列表…"));
            return;
        }
        if (err != null && (list == null || list.isEmpty())) {
            TextView retry = m3.text("重试获取", 13.5f, m3.primary, 600);
            retry.setGravity(Gravity.CENTER);
            retry.setPadding(m3.dp(16), m3.dp(12), m3.dp(16), m3.dp(12));
            retry.setBackground(m3.shape(m3.surfaceHighest, 999));
            retry.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.reload();
                }
            });
            LinearLayout wrap = new LinearLayout(act);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setPadding(0, m3.dp(10), 0, m3.dp(6));
            wrap.addView(padText("获取失败：" + err));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = m3.dp(8);
            wrap.addView(retry, rlp);
            box.addView(wrap);
            return;
        }
        if (list == null || list.isEmpty()) {
            box.addView(padText("还没有发布记录。"));
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            Updater.Release r = list.get(i);
            if (i > 0) {
                box.addView(m3.divider());
            }
            box.addView(buildRow(r));
        }
    }

    private TextView padText(String s) {
        TextView t = m3.body(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        t.setPadding(m3.dp(4), m3.dp(14), m3.dp(4), m3.dp(10));
        return t;
    }

    private View buildRow(final Updater.Release r) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(m3.dp(2), m3.dp(10), m3.dp(2), m3.dp(10));

        LinearLayout left = new LinearLayout(act);
        left.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView vtag = m3.title(r.tag);
        vtag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        head.addView(vtag);
        boolean current = r.code == BuildInfo.CODE || r.versionName.equals(BuildInfo.VERSION);
        String badgeText = current ? "当前版本" : (r.isBeta() ? "Beta" : "正式版");
        TextView badge = m3.text(badgeText, 10.5f,
                current ? m3.onPrimaryContainer : m3.onSurfaceVariant, 600);
        badge.setBackground(m3.shape(current ? m3.primaryContainer : m3.surfaceHighest, 999));
        badge.setPadding(m3.dp(8), m3.dp(2), m3.dp(8), m3.dp(2));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = m3.dp(8);
        head.addView(badge, blp);
        left.addView(head);

        StringBuilder meta = new StringBuilder();
        if (r.date() != null && !r.date().isEmpty()) {
            meta.append(r.date());
        }
        if (!r.sizeText().isEmpty()) {
            meta.append(meta.length() > 0 ? " · " : "").append(r.sizeText());
        }
        if (meta.length() > 0) {
            TextView mt = m3.body(meta.toString());
            mt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            mt.setPadding(0, m3.dp(2), 0, 0);
            left.addView(mt);
        }
        String notes = excerpt(r.body, 150);
        if (!notes.isEmpty()) {
            TextView nt = m3.body(notes);
            nt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            nt.setPadding(0, m3.dp(4), m3.dp(8), 0);
            left.addView(nt);
        }

        row.addView(left, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final boolean busy = host.isDownloading(r);
        boolean anyBusy = host.downloadBusy();
        TextView btn = m3.text(busy ? "下载中…" : "安装", 13.5f, m3.onPrimary, 600);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(m3.dp(16), m3.dp(10), m3.dp(16), m3.dp(10));
        btn.setBackground(m3.shape(m3.primary, 999));
        btn.setEnabled(!anyBusy);
        btn.setAlpha(anyBusy && !busy ? 0.4f : 1f);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!host.downloadBusy()) {
                    host.install(r);
                }
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = m3.dp(10);
        row.addView(btn, rlp);
        return row;
    }


    /** 高度随内容收缩、封顶 maxHeight 的滚动容器。 */
    private static final class MaxScrollView extends ScrollView {
        private final int maxHeight;

        MaxScrollView(Activity act, int maxHeight) {
            super(act);
            this.maxHeight = maxHeight;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int mode = MeasureSpec.getMode(heightMeasureSpec);
            int size = MeasureSpec.getSize(heightMeasureSpec);
            if (mode == MeasureSpec.UNSPECIFIED || mode == MeasureSpec.AT_MOST) {
                int cap = size > 0 ? Math.min(maxHeight, size) : maxHeight;
                super.onMeasure(widthMeasureSpec,
                        MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
                if (getMeasuredHeight() > cap) {
                    super.onMeasure(widthMeasureSpec,
                            MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY));
                }
                return;
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }

    private static String excerpt(String body, int max) {
        if (body == null) {
            return "";
        }
        String s = body.replace("\r\n", "\n").replace("`", "")
                .replace("**", "").replace("### ", "· ").replace("## ", "· ")
                .replace("###", "·").replace("##", "·")
                .replaceAll("(?m)^#+\\s*", "· ")
                .trim();
        if (s.startsWith("· ")) {
            int nl = s.indexOf('\n');
            if (nl > 0 && nl < 90) {
                s = s.substring(nl + 1).trim();
            }
        }
        s = s.replaceAll("(?m)^[-*]\\s+", "· ");
        s = s.replaceAll("\\n{3,}", "\n\n");
        if (s.length() > max) {
            s = s.substring(0, max).trim() + "…";
        }
        return s;
    }
}
