package com.mws.hypergesture.ui;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.mws.hypergesture.R;
import com.mws.hypergesture.rt.BuildInfo;
import com.mws.hypergesture.rt.Prefs;
import com.mws.hypergesture.rt.Updater;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 关于页：应用信息、检查更新（GitHub Release）、下载 APK 并自动拉起系统安装器、
 * 历史版本列表（任选版本下载安装）、诊断信息。
 */
final class AboutPage {

    private final Activity act;
    private final M3 m3;
    private final Runnable onChange;

    private boolean loading;
    private boolean loaded;
    private String error;
    private List<Updater.Release> releases;

    private static final int DL_IDLE = 0;
    private static final int DL_RUNNING = 1;
    private static final int DL_DONE = 2;
    private static final int DL_ERROR = 3;
    private static final int DL_NEED_PERM = 4;

    private int dlState = DL_IDLE;
    private Updater.Release dlRel;
    private long dlDone;
    private long dlTotal;
    private String dlError;
    private String dlNotice = "";
    private File dlFile;
    private boolean permSettingsOpened;

    // 当前挂载的下载进度控件（重建后重新绑定）
    private ProgressBar activeBar;
    private TextView activePercent;
    private TextView activeStatus;

    AboutPage(Activity act, M3 m3, Runnable onChange) {
        this.act = act;
        this.m3 = m3;
        this.onChange = onChange;
        this.releases = Updater.cached();
        if (this.releases != null) {
            this.loaded = true;
        } else {
            this.releases = new ArrayList<>();
        }
    }

    /** 切到关于页时调用：首次进入自动拉取 Releases。 */
    void enter() {
        if (!loaded && !loading && error == null) {
            load();
        }
        if (dlState == DL_NEED_PERM && dlFile != null && Updater.canInstall(act)) {
            startInstall();
        }
    }

    /** Activity.onResume：从「安装未知应用」授权页返回后自动继续拉起安装器。 */
    void onResume() {
        if (dlState == DL_NEED_PERM && dlFile != null && Updater.canInstall(act)) {
            startInstall();
        }
    }

    private void load() {
        loading = true;
        error = null;
        onChange.run();
        Updater.fetchReleases(true, new Updater.ReleasesCb() {
            @Override
            public void onDone(List<Updater.Release> list, String err) {
                loading = false;
                if (err != null) {
                    error = err;
                } else if (list != null) {
                    releases = list;
                    loaded = true;
                } else {
                    error = "没有拿到发布列表";
                }
                onChange.run();
            }
        });
    }

    // ---------------------------------------------------------------- 构建页面

    View build() {
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(buildHeader());
        root.addView(buildUpdateCard());
        if (dlState != DL_IDLE && dlRel != null) {
            root.addView(buildDownloadCard());
        }
        root.addView(buildHistoryCard());
        root.addView(buildDiagCard());
        return root;
    }

    private LinearLayout newCard() {
        LinearLayout card = m3.card(m3.surface);
        GradientDrawable bg = m3.shape(m3.surface, 32);
        bg.setStroke(Math.max(1, m3.dp(0.8f)), M3.blend(m3.outline, m3.surface, 0.80f));
        card.setBackground(bg);
        return card;
    }

    private View buildHeader() {
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(m3.dp(6), m3.dp(18), m3.dp(6), m3.dp(8));
        TextView overline = m3.label("ABOUT · 关于");
        overline.setTextColor(m3.primary);
        head.addView(overline);

        LinearLayout brandRow = new LinearLayout(act);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        brandRow.setPadding(0, m3.dp(10), 0, m3.dp(4));
        ImageView mark = new ImageView(act);
        mark.setImageResource(R.drawable.logo_graphic);
        mark.setAdjustViewBounds(true);
        int mh = m3.dp(48);
        int mw = Math.round(mh * 175f / 196f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(mw, mh);
        mlp.rightMargin = m3.dp(12);
        brandRow.addView(mark, mlp);

        LinearLayout titles = new LinearLayout(act);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(m3.headline("HyperGesture"));
        TextView ver = m3.body("版本 " + BuildInfo.VERSION + " · Build " + BuildInfo.CODE);
        ver.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        titles.addView(ver);
        brandRow.addView(titles);
        head.addView(brandRow);

        TextView tag = m3.body("面向 HyperOS 3（Android 16）的 LSPosed / libxposed API 102 手势动画调校模块。"
                + "更新包直接来自 GitHub Release，下载完成后会自动拉起系统安装器。");
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tag.setPadding(0, m3.dp(4), 0, 0);
        head.addView(tag);
        return head;
    }

    /** 自动检查更新：预发布版用户接收 beta；正式版用户只看正式 Release。 */
    private Updater.Release pickLatest() {
        if (releases == null || releases.isEmpty()) {
            return null;
        }
        boolean selfBeta = Updater.isBetaVersion(BuildInfo.VERSION);
        Updater.Release any = null;
        for (Updater.Release r : releases) {
            if (any == null) {
                any = r;
            }
            if (!selfBeta && !r.isBeta()) {
                return r;
            }
        }
        // 正式版用户只接收正式版更新；预发布版用户可以收到最新的 beta 或正式版
        return selfBeta ? any : null;
    }

    private View buildUpdateCard() {
        LinearLayout card = newCard();
        card.addView(m3.title("软件更新"));
        TextView status = m3.body("");
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        status.setPadding(0, m3.dp(6), 0, m3.dp(4));
        card.addView(status);

        LinearLayout actions = new LinearLayout(act);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, m3.dp(8), 0, m3.dp(6));

        if (loading) {
            status.setText("正在检查 GitHub Releases…");
            card.addView(progressBar(0));
            actions.addView(m3.action("刷新列表", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!loading) {
                        load();
                    }
                }
            }));
            card.addView(actions);
            return card;
        }

        if (error != null && releases.isEmpty()) {
            status.setText("检查更新失败：" + error);
            actions.addView(m3.button("重试", m3.primary, m3.onPrimary, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    load();
                }
            }));
            card.addView(actions);
            return card;
        }

        final Updater.Release latest = pickLatest();
        if (latest == null) {
            status.setText("暂无可用的 Release。");
            actions.addView(m3.action("重新检查", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    load();
                }
            }));
            card.addView(actions);
            return card;
        }

        boolean hasUpdate = latest.code > BuildInfo.CODE;
        if (hasUpdate) {
            String channel = latest.isBeta() ? "Beta 预发布" : "正式版";
            status.setText("发现新版本 " + latest.tag + "（" + channel + "）\n"
                    + latest.date() + (latest.sizeText().isEmpty() ? "" : " · " + latest.sizeText())
                    + " · 当前 " + BuildInfo.VERSION + " → " + latest.versionName);
            String notes = excerpt(latest.body, 620);
            if (!notes.isEmpty()) {
                TextView note = m3.body(notes);
                note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                note.setPadding(0, m3.dp(2), 0, m3.dp(4));
                note.setBackground(m3.shape(m3.surfaceHigh, 18));
                int p = m3.dp(12);
                note.setPadding(p, m3.dp(8), p, m3.dp(8));
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                nlp.topMargin = m3.dp(4);
                card.addView(note, nlp);
            }
            final boolean runningThis = dlState == DL_RUNNING && dlRel == latest;
            actions.addView(m3.button(runningThis ? "正在下载…" : "下载并安装 " + latest.tag,
                    m3.primary, m3.onPrimary, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (dlState != DL_RUNNING) {
                                startDownload(latest);
                            }
                        }
                    }));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = m3.dp(10);
            actions.addView(m3.action("重新检查", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    load();
                }
            }), lp);
        } else {
            String head;
            if (latest.code == BuildInfo.CODE) {
                head = "已是最新版本（当前 " + BuildInfo.VERSION + " · Build " + BuildInfo.CODE + "）";
            } else {
                head = "当前 " + BuildInfo.VERSION + "（Build " + BuildInfo.CODE
                        + "）比 GitHub 上最新发布 " + latest.tag + " 还新（尚未发布的本地版本）";
            }
            status.setText(head + "\n"
                    + "GitHub 最新发布：" + latest.tag + "（" + (latest.isBeta() ? "Beta 预发布" : "正式版") + "）"
                    + (latest.date().isEmpty() ? "" : " · " + latest.date()));
            actions.addView(m3.button("检查更新", m3.primary, m3.onPrimary, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    load();
                }
            }));
        }
        if (error != null) {
            TextView e = m3.body("上次刷新失败：" + error);
            e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            e.setPadding(0, m3.dp(4), 0, 0);
            card.addView(e);
        }
        card.addView(actions);
        return card;
    }

    private ProgressBar progressBar(int permille) {
        ProgressBar bar = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(permille);
        bar.setProgressTintList(ColorStateList.valueOf(m3.primary));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(
                M3.blend(m3.primary, m3.surface, 0.78f)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, m3.dp(8));
        lp.topMargin = m3.dp(6);
        lp.bottomMargin = m3.dp(4);
        bar.setLayoutParams(lp);
        return bar;
    }

    private View buildDownloadCard() {
        LinearLayout card = newCard();
        final Updater.Release rel = dlRel;
        String title;
        switch (dlState) {
            case DL_RUNNING:
                title = "正在下载 " + rel.tag;
                break;
            case DL_DONE:
                title = "已下载 " + rel.tag;
                break;
            case DL_NEED_PERM:
                title = "需要安装权限";
                break;
            case DL_ERROR:
            default:
                title = "下载 " + rel.tag + " 失败";
                break;
        }
        card.addView(m3.title(title));

        if (dlState == DL_RUNNING) {
            int permille = dlTotal > 0 ? (int) Math.min(1000, dlDone * 1000 / dlTotal) : 0;
            activeBar = progressBar(permille);
            card.addView(activeBar);
            activeStatus = m3.body(progressText());
            activeStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            activeStatus.setPadding(0, m3.dp(4), 0, m3.dp(4));
            card.addView(activeStatus);
            activePercent = null;
        } else {
            activeBar = null;
            activeStatus = null;
            activePercent = null;
            TextView msg = m3.body("");
            msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            msg.setPadding(0, m3.dp(6), 0, m3.dp(6));
            LinearLayout actions = new LinearLayout(act);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            actions.setPadding(0, m3.dp(4), 0, m3.dp(6));
            if (dlState == DL_ERROR) {
                msg.setText("下载失败：" + (dlError == null ? "未知错误" : dlError));
                actions.addView(m3.button("重试下载", m3.primary, m3.onPrimary, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startDownload(rel);
                    }
                }));
            } else if (dlState == DL_NEED_PERM) {
                msg.setText("系统要求先允许 HyperGesture「安装未知应用」，授权后返回会自动打开安装器。");
                actions.addView(m3.button("去允许安装", m3.primary, m3.onPrimary, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        permSettingsOpened = true;
                        Updater.openInstallPermissionSettings(act);
                    }
                }));
            } else {
                msg.setText((dlNotice.isEmpty() ? "下载完成，准备打开安装器。" : dlNotice)
                        + "\n安装包：" + (dlFile == null ? rel.versionName : dlFile.getName())
                        + "（" + (dlFile == null ? rel.sizeText() : mb(dlFile.length())) + "）");
                actions.addView(m3.button("再次打开安装器", m3.primary, m3.onPrimary, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startInstall();
                    }
                }));
            }
            card.addView(msg);
            card.addView(actions);
        }
        return card;
    }

    private View buildHistoryCard() {
        LinearLayout card = newCard();
        card.addView(m3.title("历史版本"));
        TextView sub = m3.body("以下版本来自 GitHub Releases（pre-Release 与正式版），点右侧「安装」即可下载对应 APK 并打开系统安装器。");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        sub.setPadding(0, m3.dp(4), 0, m3.dp(6));
        card.addView(sub);

        if (loading && releases.isEmpty()) {
            card.addView(m3.body("正在获取版本列表…"));
            return card;
        }
        if (error != null && releases.isEmpty()) {
            card.addView(m3.action("重试获取", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    load();
                }
            }));
            return card;
        }
        if (releases.isEmpty()) {
            card.addView(m3.body("还没有发布记录。"));
            return card;
        }

        int count = Math.min(releases.size(), 20);
        for (int i = 0; i < count; i++) {
            final Updater.Release r = releases.get(i);
            if (i > 0) {
                card.addView(m3.divider());
            }
            card.addView(buildReleaseRow(r));
        }
        return card;
    }

    private View buildReleaseRow(final Updater.Release r) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, m3.dp(10), 0, m3.dp(10));

        LinearLayout left = new LinearLayout(act);
        left.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(m3.title(r.tag));

        boolean current = r.code == BuildInfo.CODE || r.versionName.equals(BuildInfo.VERSION);
        String badgeText = current ? "当前版本" : (r.isBeta() ? "Beta" : "正式版");
        TextView badge = m3.text(badgeText, 11, current ? m3.onPrimaryContainer : m3.onSurfaceVariant, 600);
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
        if (r.name != null && !r.name.isEmpty() && !r.name.equals(r.tag)
                && !r.name.equals("HyperGesture " + r.tag)) {
            meta.append(meta.length() > 0 ? " · " : "").append(r.name);
        }
        if (meta.length() > 0) {
            TextView m = m3.body(meta.toString());
            m.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            m.setPadding(0, m3.dp(2), 0, 0);
            left.addView(m);
        }
        String notes = excerpt(r.body, 240);
        if (!notes.isEmpty()) {
            TextView n = m3.body(notes);
            n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            n.setPadding(0, m3.dp(4), m3.dp(6), 0);
            left.addView(n);
        }

        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(left, llp);

        final boolean busy = dlState == DL_RUNNING && dlRel == r;
        TextView btn = m3.text(busy ? "下载中…" : "安装", 13.5f, m3.primary, 600);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(m3.dp(14), m3.dp(10), m3.dp(14), m3.dp(10));
        btn.setBackground(m3.shape(m3.surfaceHigh, 999));
        btn.setEnabled(dlState != DL_RUNNING);
        btn.setAlpha(dlState == DL_RUNNING && !busy ? 0.45f : 1f);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (dlState != DL_RUNNING) {
                    startDownload(r);
                }
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = m3.dp(10);
        row.addView(btn, rlp);
        return row;
    }

    private View buildDiagCard() {
        LinearLayout card = newCard();
        card.addView(m3.title("关于与诊断"));
        StringBuilder b = new StringBuilder();
        b.append("版本  ").append(BuildInfo.VERSION).append(" (").append(BuildInfo.CODE).append(")\n");
        b.append("框架  LSPosed / Vector · libxposed API 102\n");
        b.append("作用域  com.miui.home（含 :recents 子进程）\n");
        b.append("日志标签  HyperGesture\n");
        b.append("配置通道  ConfigProvider（只读）· 0.7 s 快照\n");
        b.append("更新源  github.com/").append(Updater.REPO).append(" · Releases API\n");
        b.append("安装通道  ApkProvider（content://com.mws.hypergesture.apk）\n");
        b.append("hook  SpringParamsProvider → 弹簧重调 / 弹簧组\n");
        b.append("      RecentBlurParams → 背景模糊\n");
        b.append("      onAnimUpdate（窗口与图标共用矩形/圆角）→ 同步变形");
        TextView mono = m3.mono(b.toString());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = m3.dp(6);
        lp.bottomMargin = m3.dp(6);
        card.addView(mono, lp);

        LinearLayout actions = new LinearLayout(act);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.addView(m3.action("打开 GitHub 仓库", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/" + Updater.REPO));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    act.startActivity(i);
                } catch (Throwable ignored) {
                }
            }
        }));
        card.addView(actions);
        return card;
    }

    // ---------------------------------------------------------------- 下载与安装

    private String progressText() {
        int pct = dlTotal > 0 ? (int) Math.min(100, dlDone * 100 / dlTotal) : 0;
        StringBuilder b = new StringBuilder();
        b.append("下载进度 ").append(pct).append("%");
        b.append(" · ").append(mb(dlDone));
        if (dlTotal > 0) {
            b.append(" / ").append(mb(dlTotal));
        }
        return b.toString();
    }

    private void startDownload(final Updater.Release rel) {
        if (dlState == DL_RUNNING) {
            return;
        }
        dlRel = rel;
        dlState = DL_RUNNING;
        dlDone = 0;
        dlTotal = rel.apkSize > 0 ? rel.apkSize : 0;
        dlError = null;
        dlNotice = "";
        dlFile = null;
        permSettingsOpened = false;
        onChange.run();
        Updater.download(act, rel, new Updater.ProgressCb() {
            @Override
            public void onProgress(long done, long total) {
                if (dlState != DL_RUNNING) {
                    return;
                }
                dlDone = done;
                if (total > 0) {
                    dlTotal = total;
                }
                if (activeBar != null) {
                    int permille = dlTotal > 0 ? (int) Math.min(1000, done * 1000 / dlTotal) : 0;
                    activeBar.setProgress(permille);
                }
                if (activeStatus != null) {
                    activeStatus.setText(progressText());
                }
            }
        }, new Updater.FileCb() {
            @Override
            public void onDone(File file, String err) {
                if (err != null || file == null) {
                    dlState = DL_ERROR;
                    dlError = err == null ? "未知错误" : err;
                    dlFile = null;
                    onChange.run();
                    return;
                }
                dlFile = file;
                dlDone = file.length();
                dlTotal = file.length();
                if (Updater.canInstall(act)) {
                    startInstall();
                } else {
                    dlState = DL_NEED_PERM;
                    onChange.run();
                    if (!permSettingsOpened) {
                        permSettingsOpened = true;
                        Updater.openInstallPermissionSettings(act);
                    }
                }
            }
        });
    }

    private void startInstall() {
        if (dlFile == null || !dlFile.isFile()) {
            dlState = DL_ERROR;
            dlError = "安装包不存在，请重新下载";
            onChange.run();
            return;
        }
        try {
            if (!Updater.canInstall(act)) {
                dlState = DL_NEED_PERM;
                onChange.run();
                return;
            }
            act.startActivity(Updater.installIntent(act, dlFile));
            dlState = DL_DONE;
            dlNotice = "下载完成，已打开系统安装器（按提示确认安装）。";
            onChange.run();
        } catch (Throwable t) {
            dlState = DL_ERROR;
            dlError = "无法打开安装器：" + t.getMessage();
            onChange.run();
        }
    }

    private static String mb(long bytes) {
        if (bytes <= 0) {
            return "0 KB";
        }
        if (bytes < 1048576L) {
            return String.format(java.util.Locale.US, "%.0f KB", bytes / 1024f);
        }
        return String.format(java.util.Locale.US, "%.2f MB", bytes / 1048576f);
    }

    /** 把 Release 说明里的 Markdown 粗标记去掉并截断，保持列表清爽。 */
    private static String excerpt(String body, int max) {
        if (body == null) {
            return "";
        }
        String s = body.replace("\r\n", "\n").replace("`", "")
                .replace("**", "").replace("### ", "· ").replace("## ", "· ")
                .replace("###", "·").replace("##", "·")
                .replaceAll("(?m)^#+\\s*", "· ")
                .trim();
        // 去掉开头的版本标题行（与列表里的 tag 重复）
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
