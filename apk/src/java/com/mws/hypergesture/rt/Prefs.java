package com.mws.hypergesture.rt;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 设置。
 *
 * <p>设置页把参数写进自己进程里名为 {@code hypergesture} 的 SharedPreferences；桌面进程里的
 * {@link ConfigStore} 通过 {@link ConfigProvider} 每 0.7 秒读一次生成 {@link Prefs} 快照。
 * 两边共用这一套键名、默认值、预设与派生判断。
 *
 * <p>两套弹簧模型：
 *
 * <ul>
 *   <li><b>倍率模式</b>（{@code spring_profile = 0}）：基础参数（响应倍率、阻尼倍率、阻尼覆盖、
 *       变形拉伸、流体拖尾、模糊倍率）乘在系统原值上。原厂 / 跟手 / 弹性 / 柔和 / 自定义走这套。</li>
 *   <li><b>绝对弹簧组模式</b>（{@code spring_profile = 1 或 2}）：直接指定位置 / 尺寸 / 形状 /
 *       透明度四组弹簧的阻尼比与 response（见 {@code core.SpringProfiles}），
 *       iOS 26 / Liquid 两个预设走这套，倍率保持 1 / 1 / 0。</li>
 * </ul>
 *
 * <p>任何滑块被拖动后预设都会落到「自定义」；在绝对弹簧组预设下拖动弹簧倍率滑块会退回倍率模式，
 * 拖动变形/模糊/拖尾滑块则保留当前的绝对弹簧组。
 */
public final class Prefs {

    public static final String PKG = "com.mws.hypergesture";
    /** 配置 group 名，设置页与 {@link ConfigProvider} 必须一致。 */
    public static final String GROUP = "hypergesture";

    // ---- 键名：一旦发布就不要改名（旧版本用户的设置会丢）。
    public static final String K_ENABLED = "enabled";
    public static final String K_PRESET = "preset";
    public static final String K_RESPONSE_SCALE = "response_scale";
    public static final String K_DAMPING_SCALE = "damping_scale";
    public static final String K_DAMPING_OVERRIDE = "damping_override";
    public static final String K_SPRING_PROFILE = "spring_profile";
    public static final String K_MORPH_STRETCH = "morph_stretch";
    public static final String K_MORPH_LAG = "morph_lag";
    public static final String K_BLUR_SCALE = "blur_scale";
    public static final String K_SCOPE_CLOSE = "scope_close";
    public static final String K_SCOPE_OPEN = "scope_open";
    public static final String K_SCOPE_DRAG = "scope_drag";
    public static final String K_VERBOSE = "verbose";
    public static final String K_DYNAMIC_COLOR = "dynamic_color";
    /** 配置语义版本：2 起响应倍率 = 速度倍率（越大越快，response = base / scale）。 */
    public static final String K_SCHEMA = "schema";
    public static final int SCHEMA = 2;

    /** 重启请求（毫秒，wall clock）：注入进程的轮询线程看到比自己装入时刻新的请求就自己退出。 */
    public static final String K_RESTART = "restart_request";
    public static final String K_RESTART_PKG = "restart_pkg";

    // ---- 风格预设
    public static final int PRESET_STOCK = 0;
    public static final int PRESET_SNAPPY = 1;
    public static final int PRESET_BOUNCY = 2;
    public static final int PRESET_SOFT = 3;
    public static final int PRESET_IOS26 = 4;
    public static final int PRESET_LIQUID = 5;
    public static final int PRESET_CUSTOM = 6;

    public static final String[] PRESET_NAMES = {"原厂", "跟手", "弹性", "柔和", "iOS 26", "Liquid", "自定义"};

    /**
     * 每个预设写入的参数，依次是：
     * response 倍率、damping 倍率、damping 覆盖（0 = 不覆盖）、变形拉伸、模糊倍率、
     * 流体拖尾（morph_lag）、绝对弹簧组（spring_profile：0 倍率模式 / 1 iOS 26 / 2 Liquid）。
     *
     * <ul>
     *   <li>原厂：全部 1.0 / 0，严格透传，模块不碰任何动画参数。</li>
     *   <li>跟手：响应倍率 1.40（速度 ×1.4，response 0.72×），弹簧更快收敛，阻尼略增，落位干脆不拖尾。</li>
     *   <li>弹性：响应 1.18，阻尼覆盖 0.72（欠阻尼），尺寸、圆角与位置在落位时过冲回弹；30% 变形拉伸 + 15% 拖尾。</li>
     *   <li>柔和：响应倍率 0.80（更慢更缓），附带 15% 变形拉伸与 1.2× 背景模糊。</li>
     *   <li>iOS 26：绝对弹簧组（关闭 位置 0.83/0.50 · 尺寸 0.84/0.55 · 形状 1.10/0.40；打开临界阻尼 ~0.30），
     *       45% 变形拉伸 + 32% 流体拖尾 + 1.1× 模糊。参数取自 NothingKit 对 iOS 26 的研究。</li>
     *   <li>Liquid：Liquid Glass 风格果冻（|k|≈250–300，ζ 0.62–0.76），60% 变形拉伸 + 45% 拖尾。</li>
     * </ul>
     */
    public static final float[][] PRESET_VALUES = {
            // resp(速度倍率), dampScale, override, stretch, blur, lag, profile
            {1.00f, 1.00f, 0.00f, 0.00f, 1.00f, 0.00f, 0f},
            {1.40f, 1.05f, 0.00f, 0.00f, 1.00f, 0.00f, 0f},
            {1.18f, 1.00f, 0.72f, 0.30f, 1.10f, 0.15f, 0f},
            {0.80f, 1.00f, 0.00f, 0.15f, 1.20f, 0.00f, 0f},
            {1.00f, 1.00f, 0.00f, 0.45f, 1.10f, 0.32f, 1f},
            {1.00f, 1.00f, 0.00f, 0.60f, 1.15f, 0.45f, 2f},
    };

    public static final float DEF_RESPONSE_SCALE = 1.0f;
    public static final float DEF_DAMPING_SCALE = 1.0f;
    public static final float DEF_DAMPING_OVERRIDE = 0.0f;
    public static final float DEF_MORPH_STRETCH = 0.0f;
    public static final float DEF_MORPH_LAG = 0.0f;
    public static final float DEF_BLUR_SCALE = 1.0f;
    public static final int DEF_SPRING_PROFILE = 0;

    private final SharedPreferences sp;

    private Prefs(SharedPreferences sp) {
        this.sp = sp;
    }

    /** 设置界面进程。 */
    public static Prefs local(Context context) {
        return new Prefs(context.getSharedPreferences(GROUP, Context.MODE_PRIVATE));
    }

    /** 注入进程：{@link ConfigStore} 用 Bundle 快照构造出的内存只读实例。 */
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
        if (p < 0 || p > PRESET_CUSTOM) {
            return PRESET_STOCK;
        }
        // 迁移：早期版本「自定义」= 4，现在 4 是 iOS 26（一定同时写入了 spring_profile != 0）。
        if (p == PRESET_IOS26 && springProfile() == 0) {
            return PRESET_CUSTOM;
        }
        return p;
    }

    /**
     * 旧配置迁移（幂等，读写 SharedPreferences 的两个进程都可以调用）。
     *
     * <p>1.0.0-beta.1 的「响应倍率」是时间倍率（越小越快，response = base × scale）；从
     * beta.2 起改为速度倍率（越大越快，response = base / scale）。旧数据只需把倍率取倒数，
     * 跟手/弹性/柔和的预设值也随之换算成 1/0.72、1/0.85、1/1.25。
     */
    public static void migrate(SharedPreferences sp) {
        if (sp == null) {
            return;
        }
        try {
            if (sp.getInt(K_SCHEMA, 1) >= SCHEMA) {
                return;
            }
            SharedPreferences.Editor e = sp.edit();
            if (sp.contains(K_RESPONSE_SCALE)) {
                float old = sp.getFloat(K_RESPONSE_SCALE, 1.0f);
                if (old > 0.05f) {
                    e.putFloat(K_RESPONSE_SCALE, clamp(1f / old, 0.4f, 1.8f));
                }
            }
            e.putInt(K_SCHEMA, SCHEMA).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 整体速度：> 1 更快（response 变小）。范围 0.4–1.8。仅倍率模式使用。 */
    public float responseScale() {
        return clamp(flt(K_RESPONSE_SCALE, DEF_RESPONSE_SCALE), 0.40f, 1.80f);
    }

    /** 阻尼倍率：与系统原阻尼比相乘。范围 0.5–1.6。仅倍率模式使用。 */
    public float dampingScale() {
        return clamp(flt(K_DAMPING_SCALE, DEF_DAMPING_SCALE), 0.5f, 1.6f);
    }

    /** 阻尼覆盖：> 0 时直接取代系统阻尼比（< 1 会过冲回弹）。范围 0–1.2，0 = 不覆盖。 */
    public float dampingOverride() {
        return clamp(flt(K_DAMPING_OVERRIDE, DEF_DAMPING_OVERRIDE), 0f, 1.2f);
    }

    /** 绝对弹簧组：0 = 倍率模式，1 = iOS 26，2 = Liquid。 */
    public int springProfile() {
        int p = integer(K_SPRING_PROFILE, DEF_SPRING_PROFILE);
        return p < 0 || p > 2 ? 0 : p;
    }

    /** 变形拉伸强度：飞行途中窗口/图标的液态拉伸。范围 0–1。 */
    public float morphStretch() {
        return clamp(flt(K_MORPH_STRETCH, DEF_MORPH_STRETCH), 0f, 1f);
    }

    /** 流体拖尾强度：图标矩形用一根滞后的弹簧追随窗口，飞行中出现拖尾与轻微过冲。范围 0–0.8。 */
    public float morphLag() {
        return clamp(flt(K_MORPH_LAG, DEF_MORPH_LAG), 0f, 0.8f);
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

    /** 弹簧参数是否有任何改动（绝对弹簧组也算）。 */
    public boolean springActive() {
        return springProfile() != 0
                || Math.abs(responseScale() - 1f) > 0.005f
                || Math.abs(dampingScale() - 1f) > 0.005f
                || dampingOverride() > 0.001f;
    }

    /** 变形（拉伸或拖尾）是否开启。 */
    public boolean morphActive() {
        return morphStretch() > 0.002f || morphLag() > 0.002f;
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
                .putInt(K_SCHEMA, SCHEMA)
                .putInt(K_PRESET, preset)
                .putFloat(K_RESPONSE_SCALE, v[0])
                .putFloat(K_DAMPING_SCALE, v[1])
                .putFloat(K_DAMPING_OVERRIDE, v[2])
                .putFloat(K_MORPH_STRETCH, v[3])
                .putFloat(K_BLUR_SCALE, v[4])
                .putFloat(K_MORPH_LAG, v[5])
                .putInt(K_SPRING_PROFILE, (int) v[6])
                .apply();
    }

    /** 恢复原厂参数与全部生效范围（总开关保持开启）。 */
    public static void resetTuning(SharedPreferences sp) {
        if (sp == null) {
            return;
        }
        sp.edit()
                .putInt(K_SCHEMA, SCHEMA)
                .putInt(K_PRESET, PRESET_STOCK)
                .putFloat(K_RESPONSE_SCALE, DEF_RESPONSE_SCALE)
                .putFloat(K_DAMPING_SCALE, DEF_DAMPING_SCALE)
                .putFloat(K_DAMPING_OVERRIDE, DEF_DAMPING_OVERRIDE)
                .putInt(K_SPRING_PROFILE, DEF_SPRING_PROFILE)
                .putFloat(K_MORPH_STRETCH, DEF_MORPH_STRETCH)
                .putFloat(K_MORPH_LAG, DEF_MORPH_LAG)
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
                + ", profile=" + springProfile()
                + ", resp=" + responseScale()
                + ", dampScale=" + dampingScale()
                + ", dampOverride=" + dampingOverride()
                + ", stretch=" + morphStretch()
                + ", lag=" + morphLag()
                + ", blur=" + blurScale()
                + ", scope(close/open/drag)=" + scopeClose() + "/" + scopeOpen() + "/" + scopeDrag()
                + ", springActive=" + springActive()
                + ", source=" + (sp == null ? "defaults(null)" : "snapshot");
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

    public static void putInt(SharedPreferences sp, String key, int v) {
        if (sp != null) {
            sp.edit().putInt(key, v).apply();
        }
    }

    public static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
