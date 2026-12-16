package com.mws.hypergesture.core;

/**
 * 绝对弹簧组：按 iOS 26 / Liquid Glass 的公开研究参数，直接给出每个属性组的
 * 阻尼比（ζ）与 response（秒），替换系统原值（而不是乘倍率）。
 *
 * <p>HyperOS 的每个窗口属性都从 {@code SpringParamsProvider} 取一组独立的 (ζ, response)，
 * 模块把 {@code centerX/centerY} 归为「位置」、{@code Width/Height} 归为「尺寸」、
 * {@code Ratio/Radius/RadiusRatio} 归为「形状」、{@code Alpha/SurfaceExtAlpha/appLeashBlurRadius}
 * 归为「透明度」。iOS 的窗口形变正来自这三组弹簧落位节奏不同（位置最快、形状最慢），
 * 所以这里不是给所有属性一个统一曲线，而是分组给值。
 *
 * <p>参数出处（kev1nweng/NothingKit 的 docs/motion-research 与 FluidWindowHook）：
 *
 * <ul>
 *   <li><b>iOS 26（profile 1）</b>：上滑关闭（{@code SBGestureInitiatedIconZoomAnimationAttributesSwitcherModifier}）
 *       位置 ζ 0.8–0.86 / response 0.45–0.55、尺寸 ζ 0.84 / 0.55、布局（形状）ζ 1.1 / 0.425–0.375；
 *       从图标打开（genie zoom-up）临界阻尼 ζ 1.0 / response 0.30–0.34；拖动跟踪 ζ 0.86 左右 /
 *       response ≈0.15。这里取中间行并略收 pace：位置 0.83/0.50、尺寸 0.84/0.55、形状 1.10/0.40。</li>
 *   <li><b>Liquid（profile 2）</b>：Liquid Glass 的弹性形变（Kyant0/AndroidLiquidGlass：按压 ζ 0.6–0.7 @ k≈250
 *       → response ≈0.40；速度弹簧 ζ 0.5 @ k=300 → 0.36；文档 03-spring-engine-math.md）。
 *       位置 0.62–0.66 / 0.38–0.40、尺寸 0.68–0.70 / 0.36–0.38、形状 0.72–0.76 / 0.34–0.36。</li>
 * </ul>
 */
public final class SpringProfiles {

    public static final int PROFILE_MULTIPLIER = 0;
    public static final int PROFILE_IOS26 = 1;
    public static final int PROFILE_LIQUID = 2;

    public static final int CAT_OPEN = 0;
    public static final int CAT_CLOSE = 1;
    public static final int CAT_DRAG = 2;

    public static final int GRP_POSITION = 0;
    public static final int GRP_SIZE = 1;
    public static final int GRP_SHAPE = 2;
    public static final int GRP_ALPHA = 3;
    public static final int GRP_NONE = -1;

    public static final String[] GROUP_NAMES = {"位置", "尺寸", "形状", "透明度"};
    public static final String[] CATEGORY_NAMES = {"打开", "关闭", "拖拽"};

    /** [profile][category][group] = {damping ζ, response 秒}。profile 0 不查表（用倍率）。 */
    private static final float[][][][] TABLE = {
            // 0：倍率模式，占位
            null,
            // 1：iOS 26
            {
                    // OPEN：genie zoom-up，临界阻尼
                    {{1.00f, 0.30f}, {1.00f, 0.32f}, {1.00f, 0.30f}, {1.00f, 0.24f}},
                    // CLOSE：swipe home，位置快、形状慢（ζ 1.1）
                    {{0.83f, 0.50f}, {0.84f, 0.55f}, {1.10f, 0.40f}, {1.00f, 0.30f}},
                    // DRAG：跟手阶段
                    {{0.86f, 0.14f}, {0.86f, 0.14f}, {0.90f, 0.14f}, {1.00f, 0.16f}},
            },
            // 2：Liquid（果冻）
            {
                    {{0.62f, 0.38f}, {0.68f, 0.36f}, {0.72f, 0.34f}, {1.00f, 0.22f}},
                    {{0.66f, 0.40f}, {0.70f, 0.38f}, {0.76f, 0.36f}, {1.00f, 0.24f}},
                    {{0.80f, 0.16f}, {0.80f, 0.16f}, {0.85f, 0.16f}, {1.00f, 0.16f}},
            },
    };

    private SpringProfiles() {
    }

    public static String shortName(int profile) {
        switch (profile) {
            case PROFILE_IOS26:
                return "iOS 26";
            case PROFILE_LIQUID:
                return "Liquid";
            default:
                return "倍率";
        }
    }

    /** 动画类型 → 打开 / 关闭 / 拖拽。 */
    public static int categoryOf(String animType) {
        if (animType == null) {
            return CAT_CLOSE;
        }
        switch (animType) {
            case "OPEN_FROM_HOME":
            case "OPEN_FROM_ELEMENT":
            case "OPEN_FROM_RECENTS":
            case "APP_TO_APP":
            case "START_FIRST_TASK":
            case "CIRCLE_SMALL_VIEW":
                return CAT_OPEN;
            case "CLOSE_TO_DRAG":
                return CAT_DRAG;
            default:
                return CAT_CLOSE;
        }
    }

    /** 属性名（{@code SpringParam.key}）→ 弹簧组。认不出的属性返回 {@link #GRP_NONE}。 */
    public static int groupOf(String key) {
        if (key == null) {
            return GRP_NONE;
        }
        switch (key) {
            case "centerX":
            case "centerY":
                return GRP_POSITION;
            case "Width":
            case "Height":
                return GRP_SIZE;
            case "Ratio":
            case "Radius":
            case "RadiusRatio":
                return GRP_SHAPE;
            case "Alpha":
            case "SurfaceExtAlpha":
            case "appLeashBlurRadius":
                return GRP_ALPHA;
            default:
                return GRP_NONE;
        }
    }

    /**
     * 查表：返回 {damping, response}；profile 为 0、越界、或属性不认识时返回 null（走倍率模式）。
     */
    public static float[] target(int profile, String animType, String key) {
        if (profile <= PROFILE_MULTIPLIER || profile >= TABLE.length) {
            return null;
        }
        int group = groupOf(key);
        if (group == GRP_NONE) {
            return null;
        }
        return TABLE[profile][categoryOf(animType)][group];
    }

    /** 预设卡里的只读参数表：三行（打开/关闭/拖拽）× 四组。 */
    public static String describe(int profile) {
        if (profile <= PROFILE_MULTIPLIER || profile >= TABLE.length) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (int cat = 0; cat < CATEGORY_NAMES.length; cat++) {
            if (cat > 0) {
                b.append('\n');
            }
            b.append(CATEGORY_NAMES[cat]).append("  ");
            for (int grp = 0; grp < GROUP_NAMES.length; grp++) {
                if (grp > 0) {
                    b.append(" · ");
                }
                float[] t = TABLE[profile][cat][grp];
                b.append(GROUP_NAMES[grp]).append(' ')
                        .append(String.format(java.util.Locale.US, "%.2f", t[0]))
                        .append('/')
                        .append(String.format(java.util.Locale.US, "%.2f", t[1]));
            }
        }
        return b.toString();
    }
}
