package com.mws.hypergesture.rt;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * GitHub Release 更新中心：拉取发布列表、下载 APK、拉起系统安装器。纯 {@code HttpURLConnection}
 * + Android 内置 {@link JSONObject}，不引第三方库。
 *
 * <p>数据来源：{@code https://api.github.com/repos/MogroWang/HyperGesture/releases}。
 * 版本号来自 Release tag（{@code v1.0.0-beta.2} / {@code v1.0.0}），与 {@code tools/version.py}
 * 同一套换算规则得到可比较的 versionCode。所有回调都 post 到主线程。
 */
public final class Updater {

    public static final String REPO = "MogroWang/HyperGesture";
    public static final String API = "https://api.github.com/repos/" + REPO + "/releases?per_page=50";
    private static final Pattern VER = Pattern.compile("^(\\d+)\\.(\\d+)\\.(\\d+)(?:-beta\\.([1-8]))?$");

    private Updater() {
    }

    /** 一个发布版本。 */
    public static final class Release {
        public String tag;
        public String versionName;
        public String name;
        public String body;
        public String publishedAt;
        public String apkUrl;
        public long apkSize;
        public boolean prerelease;
        public int code;

        public boolean isBeta() {
            return prerelease || versionName.contains("-beta");
        }

        public String date() {
            return publishedAt != null && publishedAt.length() >= 10
                    ? publishedAt.substring(0, 10) : "";
        }

        public String sizeText() {
            if (apkSize <= 0) {
                return "";
            }
            return String.format(java.util.Locale.US, "%.1f MB", apkSize / 1048576f);
        }
    }

    public interface ReleasesCb {
        void onDone(List<Release> list, String error);
    }

    public interface ProgressCb {
        void onProgress(long done, long total);
    }

    public interface FileCb {
        void onDone(File file, String error);
    }

    private static ExecutorService pool;
    private static Handler main;
    private static List<Release> cache;
    private static long cacheAt;

    private static synchronized ExecutorService pool() {
        if (pool == null) {
            pool = Executors.newCachedThreadPool();
        }
        return pool;
    }

    private static synchronized Handler main() {
        if (main == null) {
            main = new Handler(Looper.getMainLooper());
        }
        return main;
    }

    /** 解析版本名：{@code 1.0.0-beta.2 -> 10002}，{@code 1.0.0 -> 10009}；非法返回 -1。 */
    public static int parseVersionCode(String v) {
        if (v == null) {
            return -1;
        }
        Matcher m = VER.matcher(v.trim());
        if (!m.matches()) {
            return -1;
        }
        int base = Integer.parseInt(m.group(1)) * 10000
                + Integer.parseInt(m.group(2)) * 100
                + Integer.parseInt(m.group(3)) * 10;
        String beta = m.group(4);
        return base + (beta == null ? 9 : Integer.parseInt(beta));
    }

    public static boolean isBetaVersion(String v) {
        return v != null && v.contains("-beta");
    }

    public static List<Release> cached() {
        synchronized (Updater.class) {
            return cache;
        }
    }

    /** 拉取 Releases；{@code force=false} 时 60 秒内复用缓存。 */
    public static void fetchReleases(boolean force, final ReleasesCb cb) {
        synchronized (Updater.class) {
            if (!force && cache != null && System.currentTimeMillis() - cacheAt < 60_000L) {
                final List<Release> copy = cache;
                main().post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onDone(copy, null);
                    }
                });
                return;
            }
        }
        pool().execute(new Runnable() {
            @Override
            public void run() {
                String error = null;
                List<Release> list = null;
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(API);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(20000);
                    conn.setRequestProperty("User-Agent", "HyperGesture/" + BuildInfo.VERSION);
                    conn.setRequestProperty("Accept", "application/vnd.github+json");
                    int code = conn.getResponseCode();
                    if (code != 200) {
                        throw new IOException("GitHub API HTTP " + code);
                    }
                    String json = readAll(conn.getInputStream());
                    list = parse(json);
                    synchronized (Updater.class) {
                        cache = list;
                        cacheAt = System.currentTimeMillis();
                    }
                } catch (Throwable t) {
                    error = friendly(t);
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
                final List<Release> result = list;
                final String err = error;
                main().post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onDone(result, err);
                    }
                });
            }
        });
    }

    private static List<Release> parse(String json) throws Exception {
        JSONArray arr = new JSONArray(json);
        List<Release> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null || o.optBoolean("draft", false)) {
                continue;
            }
            String tag = o.optString("tag_name", "");
            String v = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
            int vc = parseVersionCode(v);
            if (vc < 0) {
                continue;
            }
            String apkUrl = null;
            long apkSize = 0;
            JSONArray assets = o.optJSONArray("assets");
            if (assets != null) {
                for (int j = 0; j < assets.length(); j++) {
                    JSONObject a = assets.optJSONObject(j);
                    if (a == null) {
                        continue;
                    }
                    String n = a.optString("name", "");
                    if (n.toLowerCase(java.util.Locale.US).endsWith(".apk")) {
                        apkUrl = a.optString("browser_download_url", null);
                        apkSize = a.optLong("size", 0);
                        break;
                    }
                }
            }
            if (apkUrl == null || apkUrl.isEmpty()) {
                continue;
            }
            Release r = new Release();
            r.tag = tag;
            r.versionName = v;
            r.name = o.optString("name", tag);
            r.body = o.optString("body", "");
            r.publishedAt = o.optString("published_at", "");
            r.apkUrl = apkUrl;
            r.apkSize = apkSize;
            r.prerelease = o.optBoolean("prerelease", false);
            r.code = vc;
            out.add(r);
        }
        Collections.sort(out, new Comparator<Release>() {
            @Override
            public int compare(Release a, Release b) {
                if (a.code != b.code) {
                    return b.code - a.code;
                }
                return String.valueOf(b.publishedAt).compareTo(String.valueOf(a.publishedAt));
            }
        });
        return out;
    }

    private static String readAll(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) > 0) {
                sb.append(buf, 0, n);
            }
        }
        return sb.toString();
    }

    private static String friendly(Throwable t) {
        String m = t.getMessage();
        if (t instanceof java.net.UnknownHostException) {
            return "网络不可用（无法解析 github.com）";
        }
        if (t instanceof java.net.SocketTimeoutException) {
            return "连接 GitHub 超时，请检查网络后重试";
        }
        return m == null ? t.getClass().getSimpleName() : m;
    }

    /** 下载指定版本 APK 到缓存目录 updates/。先写 .part 再改名，校验 ZIP 魔数。 */
    public static void download(final Context ctx, final Release rel, final ProgressCb progress,
                                final FileCb cb) {
        final Context app = ctx.getApplicationContext();
        pool().execute(new Runnable() {
            @Override
            public void run() {
                File file = null;
                String error = null;
                HttpURLConnection conn = null;
                try {
                    File dir = ApkProvider.updatesDir(app);
                    final File dst = new File(dir, "HyperGesture-" + rel.versionName + ".apk");
                    final File part = new File(dir, dst.getName() + ".part");
                    URL url = new URL(rel.apkUrl);
                    int code = -1;
                    // 手动跟随重定向：GitHub 的下载会 302 到 release-assets.githubusercontent.com，
                    // 某些 ROM 上 HttpURLConnection 的自动跨域重定向会丢连接/卡到读超时。
                    for (int hop = 0; hop < 6; hop++) {
                        conn = (HttpURLConnection) url.openConnection();
                        conn.setConnectTimeout(15000);
                        conn.setReadTimeout(30000);
                        conn.setInstanceFollowRedirects(false);
                        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) HyperGesture/" + BuildInfo.VERSION);
                        conn.setRequestProperty("Accept", "application/octet-stream, */*");
                        conn.setRequestProperty("Accept-Encoding", "identity");
                        conn.setRequestProperty("Connection", "close");
                        code = conn.getResponseCode();
                        android.util.Log.i("HyperGestureUpdate", "GET " + url + " -> " + code);
                        if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                            String loc = conn.getHeaderField("Location");
                            conn.disconnect();
                            conn = null;
                            if (loc == null || loc.isEmpty()) {
                                throw new IOException("重定向缺少 Location");
                            }
                            url = new URL(url, loc);
                            continue;
                        }
                        break;
                    }
                    if (code != 200) {
                        throw new IOException("下载失败 HTTP " + code);
                    }
                    long total = conn.getContentLengthLong();
                    if (total <= 0) {
                        total = rel.apkSize;
                    }
                    final long totalF = total;
                    InputStream in = conn.getInputStream();
                    long got = 0;
                    long lastPost = 0;
                    byte[] buf = new byte[16384];
                    try (FileOutputStream fos = new FileOutputStream(part)) {
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            fos.write(buf, 0, n);
                            got += n;
                            long now = System.currentTimeMillis();
                            if (now - lastPost > 120L || got == totalF) {
                                lastPost = now;
                                final long g = got;
                                main().post(new Runnable() {
                                    @Override
                                    public void run() {
                                        progress.onProgress(g, totalF);
                                    }
                                });
                            }
                        }
                        fos.flush();
                    }
                    if (got < 1024) {
                        throw new IOException("下载的文件为空");
                    }
                    // 校验 ZIP 魔数 "PK"
                    try (InputStream chk = new java.io.FileInputStream(part)) {
                        int b0 = chk.read();
                        int b1 = chk.read();
                        if (b0 != 'P' || b1 != 'K') {
                            throw new IOException("下载内容不是 APK（可能被重定向到错误页）");
                        }
                    }
                    if (dst.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        dst.delete();
                    }
                    if (!part.renameTo(dst)) {
                        throw new IOException("无法保存更新包");
                    }
                    file = dst;
                } catch (Throwable t) {
                    android.util.Log.w("HyperGestureUpdate", "download failed", t);
                    error = friendly(t);
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
                final File done = file;
                final String err = error;
                main().post(new Runnable() {
                    @Override
                    public void run() {
                        if (err == null) {
                            progress.onProgress(done.length(), done.length());
                        }
                        cb.onDone(done, err);
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- 安装

    public static boolean canInstall(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) {
            return true;
        }
        try {
            return ctx.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable t) {
            return true;
        }
    }

    public static Intent installIntent(Context ctx, File apk) {
        Uri uri = ApkProvider.uriFor(apk);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        i.putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true);
        return i;
    }

    /** 打开「安装未知应用」授权页（各厂商 ROM 可能有差异，取不到就退回应用详情页）。 */
    public static void openInstallPermissionSettings(Context ctx) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + ctx.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable t) {
            try {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + ctx.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            } catch (Throwable ignored) {
            }
        }
    }
}
