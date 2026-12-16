package com.mws.hypergesture.rt;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 设置。
 *
 * <p>注入进程（系统桌面）里读的是框架托管的远程设置（API 102 的
 * {@code getRemotePreferences(group)}），设置界面写的是自己进程里的同名 group ——
 * 框架保证两边是同一份，不需要把 prefs 文件改成世界可读。
 *
 * <p>两层参数：<b>基础</b>（风格预设、响应倍率、阻尼倍率、变形拉伸、模糊倍率）给不想理解
 * 弹簧参数的人；<b>高级</b>（阻尼覆盖）给要自己调回弹强度的人。预设写的就是这些参数，
 * 所以动过任何滑块，预设自动变成「自定义」，两层不会各说各话。
 */
public final class Prefs {

    public static final String PKG = "com.mws.hypergesture";
    /** 远程设置的 group 名，读写两边必须一致。 */
    public static final String GROUP = "hypergesture";

    // ---- 键名：一旦发布就不要改名（旧版本用户的设置会丢）。
    public static final String K_ENABLED = "enabled";
    public static final String K_PRESET = "preset";
    public static final String K_RESPONSE_SCALE = "response_scale";
    public static final String K_DAMPING_SCALE = "damping_scale";
    public static final String K_DAMPING_OVERRIDE = "damping_override";
    public static final String K_MORPH_STRETCH = "morph_stretch";
    public static final String K_BLUR_SCALE = "blur_scale";
    public static final String K_SCOPE_CLOSE = "scope_close";
    public static final String K_SCOPE_OPEN = "scope_open";
    public static final String K_SCOPE_DRAG = "scope_drag";
    public static final String K_VERBOSE = "verbose";
    public static final String K_DYNAMIC_COLOR = "dynamic_color";

    /** 重启请求（毫秒，wall clock）：注入进程的存活线程轮询，比自己的装入时刻新就自己退出。 */
    public static final String K_RESTART = "restart_request";
    public static final String K_RESTART_PKG = "restart_pkg";

    // ---- 风格预设
    public static final int PRESET_STOCK = 0;
    public static final int PRESET_SNAPPY = 1;
    public static final int PRESET_BOUNCY = 2;
    public static final int PRESET_SOFT = 3;
    public static final int PRESET_CUSTOM = 4;

    public static final String[] PRESET_NAMES = {"原厂", "跟手", "弹性", "柔和", "自定义"};

    /**
     * 每个预设写入的参数，依次是：
     * response 倍率、damping 倍率、damping 覆盖（0 = 不覆盖）、变形拉伸、模糊倍率。
     *
     * <ul>
     *   <li>原厂：全部 1.0 / 0，严格透传，模块不碰任何动画参数。</li>
     *   <li>跟手：response 缩到 0.72，弹簧更快收敛，阻尼略增，落位干脆不拖尾。</li>
     *   <li>弹性：阻尼覆盖 0.72（欠阻尼），尺寸、圆角与位置在落位时过冲回弹；同时开 30% 变形拉伸。</li>
     *   <li>柔和：response 放到 1.25，整体更慢更缓，模糊略加强。</li>
     * </ul>
     */
    public static final float[][] PRESET_VALUES = {
            {1.00f, 1.00f, 0.00f, 0.00f, 1.00f},
            {0.72f, 1.05f, 0.00f, 0.00f, 1.00f},
            {0.85f, 1.00f, 0.72f, 0.30f, 1.10f},
            {1.25f, 1.00f, 0.00f, 0.15f, 1.20f},
    };

    public static final float DEF_RESPONSE_SCALE = 1.0f;
    public static final float DEF_DAMPING_SCALE = 1.0f;
    public static final float DEF_DAMPING_OVERRIDE = 0.0f;
    public static final float DEF_MORPH_STRETCH = 0.0f;
    public static final float DEF_BLUR_SCALE = 1.0f;

    private final SharedPreferences sp;

    private Prefs(SharedPreferences sp) {
        this.sp = sp;
    }

    /** 设置界面进程。 */
    public static Prefs local(Context context) {
        return new Prefs(context.getSharedPreferences(GROUP, Context.MODE_PRIVATE));
    }

    /** 注入进程：框架给的远程设置。可能为 null（框架没提供时），那就全用默认值。 */
    public static Prefs remote(SharedPreferences remote) {
        return new Prefs(remote);
    }

    public SharedPreferences raw() {
        return sp;
    }

    private boolean bool(String key, boolean def) {
        if (sp == null) {
            return def;
        }
        try {
            return sp.getBoolean(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private float flt(String key, float def) {
        if (sp == null) {
            return def;
        }
        try {
            return sp.getFloat(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private int integer(String key, int def) {
        if (sp == null) {
            return def;
        }
        try {
            return sp.getInt(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    // ---------------------------------------------------------------- 开关

    /** 总开关。默认开：装上并勾选作用域后即按当前预设生效。 */
    public boolean enabled() {
        return bool(K_ENABLED, true);
    }

    public boolean verbose() {
        return bool(K_VERBOSE, false);
    }

    /** 跟随壁纸取色（Monet / M3E 动态色）。 */
    public boolean dynamicColor() {
        return bool(K_DYNAMIC_COLOR, true);
    }

    // ---------------------------------------------------------------- 预设与参数

    public int preset() {
        int p = integer(K_PRESET, PRESET_STOCK);
        return p < 0 || p > PRESET_CUSTOM ? PRESET_STOCK : p;
    }

    /** 整体速度：> 1 更快（response 变小）。范围 0.3–1.8。 */
    public float responseScale() {
        return clamp(flt(K_RESPONSE_SCALE, DEF_RESPONSE_SCALE), 0.3f, 1.8f);
    }

    /** 阻尼倍率：与系统原阻尼比相乘。范围 0.5–1.6。 */
    public float dampingScale() {
        return clamp(flt(K_DAMPING_SCALE, DEF_DAMPING_SCALE), 0.5f, 1.6f);
    }

    /** 阻尼覆盖：> 0 时直接取代系统阻尼比（< 1 会过冲回弹）。范围 0–1.2，0 = 不覆盖。 */
    public float dampingOverride() {
        return clamp(flt(K_DAMPING_OVERRIDE, DEF_DAMPING_OVERRIDE), 0f, 1.2f);
    }

    /** 变形拉伸强度：飞行途中窗口/图标的液态拉伸。范围 0–1。 */
    public float morphStretch() {
        return clamp(flt(K_MORPH_STRETCH, DEF_MORPH_STRETCH), 0f, 1f);
    }

    /** 手势背景模糊倍率：0 关闭（手势期间不模糊），1 原厂，2 加倍。范围 0–2。 */
    public float blurScale() {
        return clamp(flt(K_BLUR_SCALE, DEF_BLUR_SCALE), 0f, 2f);
    }

    public boolean scopeClose() {
        return bool(K_SCOPE_CLOSE, true);
    }

    public boolean scopeOpen() {
        return bool(K_SCOPE_OPEN, true);
    }

    public boolean scopeDrag() {
        return bool(K_SCOPE_DRAG, true);
    }

    // ---------------------------------------------------------------- 派生状态

    /** 弹簧参数是否有任何改动。 */
    public boolean springActive() {
        return Math.abs(responseScale() - 1f) > 0.005f
                || Math.abs(dampingScale() - 1f) > 0.005f
                || dampingOverride() > 0.001f;
    }

    /** 变形拉伸是否开启。 */
    public boolean morphActive() {
        return morphStretch() > 0.002f;
    }

    /** 模糊倍率是否不是原厂。 */
    public boolean blurActive() {
        return Math.abs(blurScale() - 1f) > 0.005f;
    }

    public boolean isPassthrough() {
        return !springActive() && !morphActive() && !blurActive();
    }

    /**
     * 某个动画类型是否在「生效范围」里。名字来自
     * {@code RectFSpringAnim.AnimType}（HyperOS 3 桌面），认不出的名字照常生效。
     */
    public boolean appliesToAnim(String animType) {
        if (animType == null) {
            return true;
        }
        switch (animType) {
            // 回到桌面 / 收进最近任务 / 收进图标（关闭方向）
            case "CLOSE_TO_HOME":
            case "CLOSE_TO_HOME_CENTER":
            case "CLOSE_FROM_FEED":
            case "CLOSE_TO_WORLD_CIRCLE":
            case "CLOSE_TO_RECENTS":
            case "CLOSE_TO_ELEMENT":
            case "CLOSE_TO_SMALL_WINDOW":
            case "CLOSE_TO_SMALL_WINDOW_ROTATE":
                return scopeClose();
            // 从桌面 / 图标 / 最近任务打开
            case "OPEN_FROM_HOME":
            case "OPEN_FROM_ELEMENT":
            case "OPEN_FROM_RECENTS":
            case "APP_TO_APP":
            case "START_FIRST_TASK":
            case "CIRCLE_SMALL_VIEW":
                return scopeOpen();
            // 手势拖动途中、返回桌面炸开
            case "CLOSE_TO_DRAG":
                return scopeDrag();
            default:
                return true;
        }
    }

    // ---------------------------------------------------------------- 写（设置页）

    public static void applyPreset(SharedPreferences sp, int preset) {
        if (sp == null) {
            return;
        }
        if (preset < 0 || preset >= PRESET_VALUES.length) {
            sp.edit().putInt(K_PRESET, PRESET_CUSTOM).apply();
            return;
        }
        float[] v = PRESET_VALUES[preset];
        sp.edit()
                .putInt(K_PRESET, preset)
                .putFloat(K_RESPONSE_SCALE, v[0])
                .putFloat(K_DAMPING_SCALE, v[1])
                .putFloat(K_DAMPING_OVERRIDE, v[2])
                .putFloat(K_MORPH_STRETCH, v[3])
                .putFloat(K_BLUR_SCALE, v[4])
                .apply();
    }

    /** 恢复原厂参数与全部生效范围（总开关保持开启）。 */
    public static void resetTuning(SharedPreferences sp) {
        if (sp == null) {
            return;
        }
        sp.edit()
                .putInt(K_PRESET, PRESET_STOCK)
                .putFloat(K_RESPONSE_SCALE, DEF_RESPONSE_SCALE)
                .putFloat(K_DAMPING_SCALE, DEF_DAMPING_SCALE)
                .putFloat(K_DAMPING_OVERRIDE, DEF_DAMPING_OVERRIDE)
                .putFloat(K_MORPH_STRETCH, DEF_MORPH_STRETCH)
                .putFloat(K_BLUR_SCALE, DEF_BLUR_SCALE)
                .putBoolean(K_SCOPE_CLOSE, true)
                .putBoolean(K_SCOPE_OPEN, true)
                .putBoolean(K_SCOPE_DRAG, true)
                .putBoolean(K_ENABLED, true)
                .apply();
    }

    /** 一行诊断：当前读到的全部参数。 */
    public String describe() {
        return "enabled=" + enabled()
                + ", preset=" + preset()
                + ", resp=" + responseScale()
                + ", dampScale=" + dampingScale()
                + ", dampOverride=" + dampingOverride()
                + ", stretch=" + morphStretch()
                + ", blur=" + blurScale()
                + ", scope(close/open/drag)=" + scopeClose() + "/" + scopeOpen() + "/" + scopeDrag()
                + ", springActive=" + springActive()
                + ", source=" + (sp == null ? "defaults(null)" : "prefs");
    }

    public static void putBool(SharedPreferences sp, String key, boolean v) {
        if (sp != null) {
            sp.edit().putBoolean(key, v).apply();
        }
    }

    public static void putFloat(SharedPreferences sp, String key, float v) {
        if (sp != null) {
            sp.edit().putFloat(key, v).apply();
        }
    }

    public static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
