package com.mws.hypergesture.ui;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.mws.hypergesture.R;
import com.mws.hypergesture.core.SpringProfiles;
import com.mws.hypergesture.rt.Prefs;

/**
 * HyperGesture 设置页（M3E 组件）：悬浮底栏把选项分成「主页 / 调校 / 关于」三页。
 *
 * <ul>
 *   <li><b>主页</b>：品牌标题、总开关、变形预览、风格预设。</li>
 *   <li><b>调校</b>：弹簧手感、变形与模糊、生效范围、重启与重置。</li>
 *   <li><b>关于</b>：应用信息、检查更新 / 下载并打开安装器、GitHub Release 历史版本、诊断信息。</li>
 * </ul>
 *
 * <p>所有参数写进 {@code hypergesture} SharedPreferences，桌面进程通过 ConfigProvider 每 0.7 s
 * 读一次内存快照；参数改动即时生效，无需重启桌面。
 */
public final class SettingsActivity extends Activity {

    private static final int PAGE_HOME = 0;
    private static final int PAGE_TUNE = 1;
    private static final int PAGE_ABOUT = 2;
    private static final String[] PAGE_LABELS = {"主页", "调校", "关于"};
    private static final int[] PAGE_ICONS = {
            R.drawable.ic_tab_home, R.drawable.ic_tab_tune, R.drawable.ic_tab_info};

    private M3 m3;
    private Prefs prefs;
    private SharedPreferences sp;

    private FrameLayout root;
    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout navBar;
    private final LinearLayout[] navItems = new LinearLayout[3];
    private final ImageView[] navIcons = new ImageView[3];
    private final TextView[] navLabels = new TextView[3];
    private int page = PAGE_HOME;
    private final int[] pageScroll = new int[3];
    private boolean navBuilt;
    private int barsBottom;

    private M3.ChipFlow presetSeg;
    private TextView presetDescView;
    private AboutPage aboutPage;
    private OnBackInvokedCallback backCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = Prefs.local(this);
        sp = prefs.raw();
        Prefs.migrate(sp);
        m3 = new M3(this, prefs.dynamicColor());
        setupWindow();
        buildRoot();
        aboutPage = new AboutPage(this, m3, new Runnable() {
            @Override
            public void run() {
                if (!isFinishing() && !isDestroyed() && page == PAGE_ABOUT) {
                    rebuild(scroll.getScrollY());
                }
            }
        });
        rebuild(0);
        registerBack();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyBarAppearance();
        if (aboutPage != null) {
            aboutPage.onResume();
        }
    }

    @Override
    protected void onDestroy() {
        if (backCallback != null) {
            try {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
            } catch (Throwable ignored) {
            }
            backCallback = null;
        }
        super.onDestroy();
    }

    /** Android 13+ 预测式返回（系统侧滑返回手势）：跟手缩放内容，松手后先关弹窗、再回主页、最后退出。 */
    private void registerBack() {
        try {
            OnBackInvokedDispatcher dispatcher = getOnBackInvokedDispatcher();
            backCallback = new OnBackAnimationCallback() {
                @Override
                public void onBackStarted(BackEvent e) {
                }

                @Override
                public void onBackProgressed(BackEvent e) {
                    float p = Math.max(0f, Math.min(1f, e.getProgress()));
                    if (root != null) {
                        root.setScaleX(1f - 0.05f * p);
                        root.setScaleY(1f - 0.05f * p);
                        root.setAlpha(1f - 0.16f * p);
                    }
                }

                @Override
                public void onBackCancelled() {
                    resetBackVisual();
                }

                @Override
                public void onBackInvoked() {
                    resetBackVisual();
                    if (!handleBack()) {
                        finish();
                    }
                }
            };
            dispatcher.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        } catch (Throwable t) {
            backCallback = null;
        }
    }

    private void resetBackVisual() {
        if (root == null) {
            return;
        }
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start();
    }

    /** @return true 表示已在页内处理（关闭弹窗或回到主页），false 交给系统退出。 */
    private boolean handleBack() {
        if (aboutPage != null && aboutPage.dismissHistoryPopup()) {
            return true;
        }
        if (page != PAGE_HOME) {
            switchPage(PAGE_HOME);
            return true;
        }
        return false;
    }

    @Override
    public void onBackPressed() {
        if (!handleBack()) {
            super.onBackPressed();
        }
    }

    private void setupWindow() {
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        w.setNavigationBarContrastEnforced(false);
        w.setStatusBarContrastEnforced(false);
        w.setDecorFitsSystemWindows(false);
        // 状态栏 / 刘海区域透明绘制，内容由 WindowInsets 让位
        android.view.WindowManager.LayoutParams lp = w.getAttributes();
        lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams
                .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        w.setAttributes(lp);
    }

    /** 系统栏深浅色要在 DecorView 装好之后才能设。 */
    private void applyBarAppearance() {
        try {
            WindowInsetsController c = getWindow().getInsetsController();
            int flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if (c != null) {
                c.setSystemBarsAppearance(m3.dark ? 0 : flags, flags);
            }
        } catch (Throwable ignored) {
        }
    }

    private void buildRoot() {
        root = new FrameLayout(this);
        root.setBackgroundColor(m3.background);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(m3.background);
        scroll.setClipToPadding(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        final int hpad = m3.dp(18);
        content.setPadding(hpad, m3.dp(10), hpad, m3.dp(110));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildNav();
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, m3.dp(64),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        nlp.bottomMargin = m3.dp(16);
        root.addView(navBar, nlp);

        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                barsBottom = bars.bottom;
                scroll.setPadding(bars.left, bars.top, bars.right, 0);
                content.setPadding(hpad, m3.dp(10), hpad,
                        m3.dp(28) + m3.dp(64) + m3.dp(16) + bars.bottom + m3.dp(14));
                ViewGroup.LayoutParams lp = navBar.getLayoutParams();
                if (lp instanceof FrameLayout.LayoutParams) {
                    ((FrameLayout.LayoutParams) lp).bottomMargin = m3.dp(16) + bars.bottom;
                    navBar.setLayoutParams(lp);
                }
                return insets;
            }
        });
        setContentView(root);
        applyBarAppearance();
    }

    /** 悬浮胶囊底栏：三项，选中项是一块主色容器药丸。 */
    private void buildNav() {
        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setGravity(Gravity.CENTER_VERTICAL);
        navBar.setPadding(m3.dp(6), m3.dp(6), m3.dp(6), m3.dp(6));
        GradientDrawable bg = m3.shape(m3.surfaceHigh, 999);
        bg.setStroke(Math.max(1, m3.dp(0.9f)), M3.blend(m3.outline, m3.surfaceHigh, 0.78f));
        navBar.setBackground(bg);
        navBar.setElevation(m3.dpf(8f));
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(m3.dp(10), m3.dp(4), m3.dp(10), m3.dp(4));
            ImageView icon = new ImageView(this);
            icon.setImageResource(PAGE_ICONS[i]);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(m3.dp(22), m3.dp(22));
            item.addView(icon, ilp);
            TextView label = m3.text(PAGE_LABELS[i], 11.5f, m3.onSurfaceVariant, 600);
            label.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = m3.dp(2);
            item.addView(label, tlp);
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    switchPage(idx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    m3.dp(88), ViewGroup.LayoutParams.MATCH_PARENT);
            if (i > 0) {
                lp.leftMargin = m3.dp(2);
            }
            navBar.addView(item, lp);
            navItems[i] = item;
            navIcons[i] = icon;
            navLabels[i] = label;
        }
        navBuilt = true;
        updateNav();
    }

    private void updateNav() {
        if (!navBuilt) {
            return;
        }
        for (int i = 0; i < 3; i++) {
            boolean on = i == page;
            navItems[i].setBackground(m3.shape(
                    on ? m3.primaryContainer : Color.TRANSPARENT, 999));
            int tint = on ? m3.onPrimaryContainer : m3.onSurfaceVariant;
            navIcons[i].setColorFilter(tint);
            navLabels[i].setTextColor(tint);
        }
    }

    private void switchPage(int target) {
        if (target == page) {
            scroll.smoothScrollTo(0, 0);
            return;
        }
        int dir = target > page ? 1 : -1;
        pageScroll[page] = scroll.getScrollY();
        page = target;
        updateNav();
        if (page == PAGE_ABOUT && aboutPage != null) {
            aboutPage.enter();
        }
        rebuild(pageScroll[page]);
        if (content != null) {
            content.setAlpha(0.35f);
            content.setTranslationX(dir * dp(26));
            content.animate().alpha(1f).translationX(0f).setDuration(220).start();
        }
    }

    private int dp(float v) {
        return m3.dp(v);
    }

    private static String fmt2(float v) {
        return String.format(java.util.Locale.US, "%.2f", v);
    }

    private LinearLayout newCard() {
        LinearLayout card = m3.card(m3.surface);
        GradientDrawable bg = m3.shape(m3.surface, 32);
        bg.setStroke(Math.max(1, dp(0.8f)), M3.blend(m3.outline, m3.surface, 0.80f));
        card.setBackground(bg);
        return card;
    }

    private View cardHeader(String title, String sub) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(8), 0, dp(4));
        box.addView(m3.title(title));
        if (sub != null) {
            TextView s = m3.body(sub);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            s.setPadding(0, dp(2), 0, 0);
            box.addView(s);
        }
        return box;
    }

    // ---------------------------------------------------------------- 重建整页

    private void rebuild(int keepY) {
        if (scroll == null) {
            return;
        }
        content.removeAllViews();
        if (page == PAGE_HOME) {
            buildHomePage();
        } else if (page == PAGE_TUNE) {
            buildTunePage();
        } else {
            content.addView(aboutPage.build());
        }
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.scrollTo(0, keepY);
            }
        });
    }

    private void addSection(String title) {
        content.addView(m3.section(title));
    }

    private void buildHomePage() {
        content.addView(buildHeader());

        content.addView(buildMasterCard());

        content.addView(buildPreviewCard());

        addSection("风格预设");
        content.addView(buildPresetCard());
    }

    private void buildTunePage() {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(6), dp(18), dp(6), dp(8));
        TextView overline = m3.label("TUNING · 调校");
        overline.setTextColor(m3.primary);
        head.addView(overline);
        TextView title = m3.display("手势参数");
        title.setPadding(0, dp(2), 0, dp(2));
        head.addView(title);
        head.addView(m3.body("按类别调弹簧手感、变形与模糊、生效范围；改动即时生效，下一次手势动画就会用上新参数。"));
        content.addView(head);

        addSection("弹簧手感");
        content.addView(buildSpringCard());

        addSection("变形与模糊");
        content.addView(buildMorphCard());

        addSection("生效范围");
        content.addView(buildScopeCard());

        content.addView(buildActionsCard());
    }

    private View buildHeader() {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(6), dp(14), dp(6), dp(12));
        TextView overline = m3.label("HYPEROS 3 · LSPOSED API 102");
        overline.setTextColor(m3.primary);
        head.addView(overline);

        // 直接用品牌字标（透明底）：深色主题换用白色字标变体，不再垫白色底板
        ImageView wordmark = new ImageView(this);
        wordmark.setImageResource(m3.dark ? R.drawable.logo_wordmark_dark : R.drawable.logo_wordmark);
        wordmark.setAdjustViewBounds(true);
        wordmark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int lw = dp(250);
        int lh = Math.round(lw * 196f / 966f);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(lw, lh);
        wlp.topMargin = dp(10);
        wlp.bottomMargin = dp(8);
        head.addView(wordmark, wlp);

        TextView tagline = m3.body("系统手势动画调校：弹簧手感、与窗口同步的液态变形与手势背景模糊。改动即时生效，下一次手势动画就会用上新参数。");
        tagline.setPadding(0, dp(2), 0, 0);
        head.addView(tagline);
        return head;
    }

    private View buildMasterCard() {
        LinearLayout card = newCard();
        final TextView badge = m3.text("", 12, m3.onPrimaryContainer, 600);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(12), dp(4), dp(12), dp(4));
        LinearLayout badgeRow = new LinearLayout(this);
        badgeRow.setOrientation(LinearLayout.HORIZONTAL);
        badgeRow.setGravity(Gravity.CENTER_VERTICAL);
        badgeRow.setPadding(0, dp(6), 0, dp(2));
        badgeRow.addView(badge);
        final TextView summary = m3.body("");
        summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        summary.setPadding(0, dp(6), 0, dp(2));

        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                boolean on = prefs.enabled();
                badge.setText(on ? "已开启" : "已关闭");
                badge.setBackground(m3.shape(on ? m3.primaryContainer : m3.surfaceHighest, 999));
                badge.setTextColor(on ? m3.onPrimaryContainer : m3.onSurfaceVariant);
                summary.setText(summaryText());
            }
        };

        View row = m3.row("启用手势调校", "关闭后 hook 只读不改，动画完全回到原厂。即时生效（桌面最长约 0.7 秒读到），无需重启。",
                prefs.enabled(), new M3.Compound() {
                    @Override
                    public void onChanged(boolean value) {
                        Prefs.putBool(sp, Prefs.K_ENABLED, value);
                        refresh.run();
                    }
                });
        card.addView(row);
        card.addView(m3.divider());
        card.addView(badgeRow);
        card.addView(summary);
        refresh.run();
        return card;
    }

    private String summaryText() {
        StringBuilder b = new StringBuilder();
        b.append("当前预设：").append(Prefs.PRESET_NAMES[prefs.preset()]);
        int profile = prefs.springProfile();
        if (profile != 0) {
            b.append(" · 弹簧 ").append(SpringProfiles.shortName(profile)).append(" 绝对弹簧组");
        } else {
            b.append(" · 响应速度 ×").append(fmt2(prefs.responseScale()));
            float ov = prefs.dampingOverride();
            b.append(" · 阻尼 ").append(ov > 0f ? "ζ " + fmt2(ov) + "（覆盖）" : "×" + fmt2(prefs.dampingScale()));
        }
        b.append(" · 变形 ").append(Math.round(prefs.morphStretch() * 100f)).append("%");
        b.append(" · 拖尾 ").append(Math.round(prefs.morphLag() * 100f)).append("%");
        b.append(" · 模糊 ×").append(fmt2(prefs.blurScale()));
        b.append("\n作用域 com.miui.home（含 :recents），参数在其后台线程每 0.7 秒刷新，改完直接做手势即可。若毫无变化：在 LSPosed 管理器启用 HyperGesture 并勾选「系统桌面」，再点「调校」页的「重启桌面进程」。");
        return b.toString();
    }

    private View buildPreviewCard() {
        LinearLayout card = newCard();
        card.addView(cardHeader("变形预览", "9 行 genie 逐行弹簧：与系统手势共用同一套公式"));
        MorphPreviewView preview = new MorphPreviewView(this, prefs);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(300));
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(8);
        preview.setLayoutParams(lp);
        card.addView(preview);
        TextView tip = m3.body("按住画面上下拖动再松手：慢拖过中点会落回桌面或展开，快速上甩/下甩按速度决定方向。弹簧参数随下方滑块实时变化。");
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tip.setPadding(0, 0, 0, dp(8));
        card.addView(tip);
        return card;
    }

    private View buildPresetCard() {
        LinearLayout card = newCard();
        presetSeg = new M3.ChipFlow(m3, Prefs.PRESET_NAMES, 4, prefs.preset());
        presetSeg.onChange = new M3.IntC() {
            @Override
            public void onChanged(int v) {
                if (v == Prefs.PRESET_CUSTOM) {
                    sp.edit().putInt(Prefs.K_PRESET, Prefs.PRESET_CUSTOM).apply();
                } else {
                    Prefs.applyPreset(sp, v);
                }
                rebuild(scroll.getScrollY());
            }
        };
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(8);
        card.addView(presetSeg, lp);
        presetDescView = m3.body(presetDesc(prefs.preset()));
        presetDescView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        presetDescView.setPadding(0, dp(2), 0, dp(6));
        card.addView(presetDescView);
        int profile = prefs.springProfile();
        if (profile != 0) {
            TextView label = m3.label("绝对弹簧组 · 阻尼比 ζ / response 秒（位置 · 尺寸 · 形状 · 透明度）");
            label.setPadding(0, dp(4), 0, dp(4));
            card.addView(label);
            TextView table = m3.mono(SpringProfiles.describe(profile));
            table.setTextColor(m3.onSurface);
            table.setPadding(dp(12), dp(8), dp(12), dp(10));
            table.setBackground(m3.shape(m3.surfaceHigh, 18));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.bottomMargin = dp(8);
            card.addView(table, tlp);
        }
        return card;
    }

    private static String presetDesc(int preset) {
        switch (preset) {
            case Prefs.PRESET_SNAPPY:
                return "跟手：响应速度 ×1.40（response 缩到 0.72×）、阻尼略增，窗口更快落到图标上，落位干脆不拖尾。";
            case Prefs.PRESET_BOUNCY:
                return "弹性：响应速度 ×1.18，阻尼比改由 0.72 覆盖（欠阻尼），位置、尺寸、圆角落位时会过冲再回弹；30% 变形拉伸 + 15% 拖尾，模糊 ×1.10。";
            case Prefs.PRESET_SOFT:
                return "柔和：响应速度 ×0.80（更慢更缓），附带 15% 变形拉伸与 1.2× 背景模糊。";
            case Prefs.PRESET_IOS26:
                return "iOS 26：按 NothingKit 整理的 iOS 26 手势参数分组给弹簧 —— 关闭时位置 0.83/0.50s、尺寸 0.84/0.55s、形状 1.10/0.40s（位置先到、形状后到，窗口像被倒进图标），打开临界阻尼 ≈0.30s；配 45% 变形拉伸 + 32% 拖尾 + 1.1× 模糊，窗口与图标同一变形。";
            case Prefs.PRESET_LIQUID:
                return "Liquid：Liquid Glass 式果冻形变（ζ 0.62–0.76、response 0.34–0.40s，|k|≈250–300），落位有明显但不散架的过冲回弹；配 60% 变形拉伸 + 45% 拖尾 + 1.15× 模糊。";
            case Prefs.PRESET_CUSTOM:
                return "自定义：滑块调出来的组合。动任何滑块都会自动落到这一档。";
            case Prefs.PRESET_STOCK:
            default:
                return "原厂：全部透传。模块挂在系统的参数入口上但不改任何数值，用来对照。";
        }
    }

    /** 拖动弹簧倍率滑块：退回倍率模式并落到「自定义」。 */
    private void markCustomMultiplier() {
        if (prefs.springProfile() != 0) {
            sp.edit().putInt(Prefs.K_SPRING_PROFILE, 0).apply();
        }
        markCustom();
    }

    /** 拖动变形 / 模糊 / 拖尾滑块：只把预设改成「自定义」，保留当前弹簧模式。 */
    private void markCustom() {
        if (prefs.preset() != Prefs.PRESET_CUSTOM) {
            sp.edit().putInt(Prefs.K_PRESET, Prefs.PRESET_CUSTOM).apply();
            if (presetSeg != null) {
                presetSeg.select(Prefs.PRESET_CUSTOM);
            }
            if (presetDescView != null) {
                presetDescView.setText(presetDesc(Prefs.PRESET_CUSTOM));
            }
        }
    }

    private View buildSpringCard() {
        LinearLayout card = newCard();
        if (prefs.springProfile() != 0) {
            TextView note = m3.body("当前弹簧由「" + SpringProfiles.shortName(prefs.springProfile())
                    + "」预设的绝对弹簧组驱动（见主页预设参数表）。拖动下面任一滑块会退回倍率模式并变为自定义。");
            note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            note.setPadding(0, dp(12), 0, dp(2));
            card.addView(note);
            card.addView(m3.divider());
        }
        card.addView(m3.slider("响应倍率（越大越快）", "速度倍率：> 1 更快更跟手（response = 原值 ÷ 倍率，1.4× = 快 40%），< 1 更慢更松。仅倍率模式生效。",
                prefs.responseScale(), 0.40f, 1.80f, "×", 1f, 2, new M3.FloatC() {
                    @Override
                    public void onChanged(float v) {
                        Prefs.putFloat(sp, Prefs.K_RESPONSE_SCALE, v);
                        markCustomMultiplier();
                    }
                }));
        card.addView(m3.divider());
        card.addView(m3.slider("阻尼倍率", "阻尼比倍率：乘在系统原阻尼比上。< 1 更容易过冲回弹，> 1 更稳但可能发闷（仅倍率模式）。",
                prefs.dampingScale(), 0.50f, 1.60f, "×", 1f, 2, new M3.FloatC() {
                    @Override
                    public void onChanged(float v) {
                        Prefs.putFloat(sp, Prefs.K_DAMPING_SCALE, v);
                        markCustomMultiplier();
                    }
                }));
        card.addView(m3.divider());
        card.addView(m3.slider("阻尼覆盖", "> 0 时直接指定阻尼比，不再乘倍率。0.70 左右过冲明显，1.00 为临界阻尼，0 表示不覆盖（仅倍率模式）。",
                prefs.dampingOverride(), 0.00f, 1.20f, "", 1f, 2, new M3.FloatC() {
                    @Override
                    public void onChanged(float v) {
                        Prefs.putFloat(sp, Prefs.K_DAMPING_OVERRIDE, v);
                        markCustomMultiplier();
                    }
                }));
        return card;
    }

    private View buildMorphCard() {
        LinearLayout card = newCard();
        card.addView(m3.slider("变形拉伸", "飞行中段把窗口与飞行图标沿同一份圆角矩形同步拉长/收窄并放大圆角（平滑钟形包络，两端归零），窗口内容与图标不再各变各的；0% 为原厂形状。",
                prefs.morphStretch(), 0f, 1f, "%", 100f, 0, new M3.FloatC() {
                    @Override
                    public void onChanged(float v) {
                        Prefs.putFloat(sp, Prefs.K_MORPH_STRETCH, v);
                        markCustom();
                    }
                }));
        card.addView(m3.divider());
        card.addView(m3.slider("流体拖尾", "速度驱动的液态拖尾：沿运动方向拉长、法向收窄、中心逆着运动滞后、圆角同步放大，再各由一根闭式弹簧带回（Liquid 低阻尼会回弹）；预览里为 9 行 genie 锥形，系统窗口内同步作用于应用窗口与飞行图标。0% 关闭。",
                prefs.morphLag(), 0f, 0.8f, "%", 100f, 0, new M3.FloatC() {
                    @Override
                    public void onChanged(float v) {
                        Prefs.putFloat(sp, Prefs.K_MORPH_LAG, v);
                        markCustom();
                    }
                }));
        card.addView(m3.divider());
        card.addView(m3.slider("背景模糊", "手势期间桌面背景的模糊半径倍率：0 关闭（手势中不再模糊），1 原厂，2 加倍。",
                prefs.blurScale(), 0f, 2f, "×", 1f, 2, new M3.FloatC() {
                    @Override
                    public void onChanged(float v) {
                        Prefs.putFloat(sp, Prefs.K_BLUR_SCALE, v);
                        markCustom();
                    }
                }));
        return card;
    }

    private View buildScopeCard() {
        LinearLayout card = newCard();
        card.addView(m3.row("回到桌面", "关闭方向：CLOSE_TO_HOME / CLOSE_TO_RECENTS / CLOSE_TO_ELEMENT 等",
                prefs.scopeClose(), new M3.Compound() {
                    @Override
                    public void onChanged(boolean value) {
                        Prefs.putBool(sp, Prefs.K_SCOPE_CLOSE, value);
                    }
                }));
        card.addView(m3.divider());
        card.addView(m3.row("打开应用", "打开方向：OPEN_FROM_HOME / OPEN_FROM_RECENTS / APP_TO_APP 等",
                prefs.scopeOpen(), new M3.Compound() {
                    @Override
                    public void onChanged(boolean value) {
                        Prefs.putBool(sp, Prefs.K_SCOPE_OPEN, value);
                    }
                }));
        card.addView(m3.divider());
        card.addView(m3.row("拖拽与打断", "CLOSE_TO_DRAG：手指还按着、窗口跟手的拖动阶段，以及中途改变意图后的接管",
                prefs.scopeDrag(), new M3.Compound() {
                    @Override
                    public void onChanged(boolean value) {
                        Prefs.putBool(sp, Prefs.K_SCOPE_DRAG, value);
                    }
                }));
        return card;
    }

    private TextView actionHint;

    private View buildActionsCard() {
        LinearLayout card = newCard();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(10), 0, dp(4));
        View restart = m3.button("重启桌面进程", m3.primary, m3.onPrimary, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestRestart();
                rebuild(scroll.getScrollY());
            }
        });
        row.addView(restart);
        View reset = m3.action("恢复原厂参数", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.resetTuning(sp);
                hintText = "已恢复原厂参数与全部生效范围。";
                rebuild(scroll.getScrollY());
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(10);
        row.addView(reset, lp);
        card.addView(row);
        if (hintText == null || hintText.isEmpty()) {
            if (restartHint) {
                hintText = "已请求重启桌面：桌面会自动退出并重启（约 1 秒），回来后再做一次手势即可。";
            } else {
                hintText = "";
            }
        }
        actionHint = m3.body(hintText);
        actionHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        actionHint.setPadding(0, dp(6), 0, dp(8));
        card.addView(actionHint);
        return card;
    }

    private String hintText = "";
    private boolean restartHint;

    private void requestRestart() {
        restartHint = true;
        hintText = "已请求重启桌面：桌面会自动退出并重启（约 1 秒），回来后再做一次手势即可。";
        sp.edit()
                .putLong(Prefs.K_RESTART, System.currentTimeMillis())
                .putString(Prefs.K_RESTART_PKG, "com.miui.home")
                .apply();
    }
}
