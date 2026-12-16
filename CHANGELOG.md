# Changelog

本项目的所有重要变更都记录在此文件。格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，
版本号遵循语义化版本：正式版 `x.y.z`，预发布 `x.y.z-beta.N`。

## [1.0.0-beta.3] - 2026-12-16

### 流体拖尾 / 变形

- 重做流体拖尾：桌面端改为速度驱动的形变场 —— 沿运动方向拉长（法向收窄、圆角同步放大）、中心逆着运动滞后，
  三项各由一根闭式弹簧带回（Liquid 低阻尼落位回弹），统一作用于应用窗口与飞行图标共用的矩形/圆角；
  乘两端归零包络，起手与落位回到原厂形状，不再出现「滑杆拖了没反应」。
- 按 iOS 26/27 genie 行模型（`core/Genie.java`：9 行、m=0.231/0.45、`f(v)=1+mg−2mg·e(v)`）重写设置页变形预览：
  9 行各自跑弹簧并按合成器着色器相同的两行混合（√u）画成锥形圆角窗口，内容按行压缩；
  松手或自动演示都能看到图标侧先收窄、向目标流动的拖尾。
- 液态拉伸与 genie 预览共用同一套 `Tuning` 弹簧换算；预览说明与文案同步更新。

### 界面与系统适配

- 历史版本列表改为自定义弹窗（`HistoryPopup`）：大圆角 M3E 卡片、遮罩点击/返回键关闭、淡入上浮动画，
  列表高度随内容收缩、可滚动；每行保留版本徽章、日期、大小、说明与「安装」，下载状态实时刷新。
- 适配 Android 16 预测式侧滑返回：注册 `OnBackInvokedCallback`（跟手缩放内容），返回顺序为
  关闭历史弹窗 → 回到主页 → 退出；页面切换带淡入滑动。
- 适配状态栏：内容裁切在状态栏下方（`clipToPadding`），状态栏/刘海区域透明绘制并按深浅主题切换图标颜色；
  底部悬浮底栏与内容避让系统栏高度，横屏刘海左右也留出内边距。

## [1.0.0-beta.2] - 2026-12-16

### Added

- **悬浮底栏与分页**：设置页改为 `主页 / 调校 / 关于` 三页悬浮胶囊底栏；主页放总开关、变形预览与风格预设，
  调校页放弹簧手感、变形与模糊、生效范围、重启/重置；选项按类别归位。
- **关于页与更新中心**：
  - 「检查更新」从 `https://api.github.com/repos/MogroWang/HyperGesture/releases` 读取最新 Release，
    与当前 versionCode 比较并展示版本说明、日期、大小。
  - 「下载并安装」下载对应 APK 到缓存目录（手动跟随 GitHub 302 重定向、ZIP 魔数校验），完成后自动通过
    自带的只读 `ApkProvider`（`content://com.mws.hypergesture.apk`）拉起系统安装器；未授予「安装未知应用」
    时先跳转授权页，返回后自动继续打开安装器。
  - **历史版本列表**：展示 GitHub 上的全部 Release（含 pre-Release），每个版本可单独下载并安装，
    标注当前版本 / Beta / 正式版。
- **主页 Logo 去掉白色底板**：直接使用透明底品牌字标，深色主题自动换用 `logo_wordmark_dark`
  （Hyper 字标改白、品牌蓝提亮）；不再垫白色背景框。
- 新增 `ic_tab_home / ic_tab_tune / ic_tab_info` 矢量图标、`INTERNET` 与 `REQUEST_INSTALL_PACKAGES` 权限。

### Changed

- **响应倍率语义改为「越大越快」**：`response = 原值 ÷ 响应倍率`（1.4× = 快 40%，0.8× = 慢 20%）；
  跟手 / 弹性 / 柔和预设值相应换算为 1.40 / 1.18 / 0.80。旧版本（beta.1 及以前）的时间倍率在读取时
  自动取倒数迁移（`schema=2`），不会把旧用户的速度调反。
- 流体拖尾的滞后弹簧同样跟随响应倍率（倍率越大，拖尾弹簧收敛越快）。
- 弹簧手感、变形与模糊滑块的说明与读数按新语义更新。

### Fixed

- **变形拉伸与流体拖尾彻底改为「窗口与图标同一份形状」**：
  - 不再只改 `FloatingIconView2.update` 的图标矩形，改为在 `LocalWindowAnimImplementor.onAnimUpdate`
    与 `FastLaunchLocalWindowAnimImplementor.onAnimUpdate` 入口只改一次 `currentRect` 与 `CornerRadii`：
    应用窗口（任务表面的缩放/裁剪/圆角）与飞行图标收到同一个变形后的圆角矩形，打开/关闭/点击全程轮廓一致。
  - 移除上一版对窗口表面的额外纵向矩阵放大：桌面本来就会按变形矩形的宽高比裁剪窗口，二次拉伸会让
    窗口内容超出/跟不上图标卡片；去掉后冷启动与热启动的点击打开、上滑收起不再出现「图标一个形状、窗口另一个形状」的跳变。
- **变形包络改为两端零斜率的平滑钟形** `p²(1−p)^2.6`（归一化到峰值 1，峰值 ≈0.435）：
  修掉旧包络 `p^0.6(1−p)^1.1` 在起点斜率无穷大导致的起手跳变；幅度重新校准为
  长边 ×(1+0.26s)、短边 ×(1−0.12s)、圆角 ×(1+0.45s)（滑块 100% 时高 +26% / 宽 −12% / 圆角 +45%），
  Liquid 预设（s=0.6）下约为 +15.6% / −7.2% / +27%，观感像液体但不再夸张畸形。
- 拖尾弹簧会话边界重置更稳（动画类型切换或帧间隔 >180ms 重置），不再把上一段的余势带进下一段。
- 变形只作用于「应用 ↔ 桌面图标」飞行（`OPEN_FROM_HOME / CLOSE_TO_HOME / CLOSE_TO_HOME_CENTER /
  CLOSE_TO_DRAG / CLOSE_FROM_FEED / OPEN_FROM_ELEMENT`），最近任务等其它动画保持原厂形状。

## [1.0.0-beta.1] - 2026-12-16

首个公开测试版：面向 HyperOS 3（Android 16）的 libxposed API 102 系统手势动画调校模块。

### Added

- **LSPosed API 102 模块**：`META-INF/xposed/{module.prop, java_init.list, scope.list}` 元数据，
  固定作用域 `com.miui.home`（含 `:recents` 子进程），进程内后台线程每 0.7 s 刷新配置快照。
- **三组 hook（共 10 个）**：
  - `SpringParamsProvider$Companion.generateSpringBundlesByAnimType` → 重写每个窗口属性的弹簧参数
    （位置 `centerX/centerY`、尺寸 `Width/Height`、形状 `Ratio/Radius/RadiusRatio`、透明度 `Alpha/...`）。
  - `RecentBlurParams$Companion` 的 8 个状态方法 → 手势期间背景模糊半径 × 倍率。
  - `FloatingIconView2.update`（10 参）→ 飞行途中图标矩形的液态拉伸、圆角放大与流体拖尾。
- **纯 Android View 的 M3E 设置页**：Monet 动态取色与深浅色、32dp 大圆角卡片、弹簧驱动的药丸开关、
  多行药丸预设选择（`M3.ChipFlow`）、滑块与读数药丸、可拖动的「变形预览」画布。
- **7 个风格预设**：原厂 / 跟手 / 弹性 / 柔和 / **iOS 26** / **Liquid** / 自定义。
  - **iOS 26**：参考 kev1nweng/NothingKit 整理的 iOS 26 手势参数（`SBFluidSwitcherAnimationSettings` 等），
    按位置 / 尺寸 / 形状 / 透明度四组给出绝对阻尼比与 response：关闭 0.83/0.50s、0.84/0.55s、1.10/0.40s，
    打开临界阻尼 ≈0.30s，拖拽 0.86/0.14s；配 45% 变形拉伸、32% 拖尾与 ×1.10 模糊。
  - **Liquid**：Liquid Glass 式果冻形变（ζ 0.62–0.76、response 0.34–0.40s，|k|≈250–300），
    配 60% 变形拉伸、45% 拖尾与 ×1.15 模糊。
- **变形动画优化**：
  - 拉伸包络改为非对称钟形 `p^0.6 (1−p)^1.1`（峰值在进度 35% 附近，偏向图标一侧），两头严格归零。
  - 新增「流体拖尾」滑块（0–80%）：图标矩形/圆角用一根独立的滞后弹簧追随窗口（`Spring` 闭式求值，
    连续性重置），落位后余势再弹一下；与拉伸共用 `Tuning.deform` 并做上下界钳制。
  - 预览画布同步实现四组绝对弹簧与拖尾、拉伸，改参数即时可见。
- **品牌图标**：采用设计稿 `brand/hypergesture_graphic.svg` / `hypergesture_text.svg`。
  - 桌面主标：自适应图标（白底 + 居中图形标，高 54dp/108dp，含 monochrome），传统 `mipmap-*dpi` PNG 兜底。
  - 设置页标题使用带文字图标（白色品牌底板，深浅色都可读）。
  - `tools/svg2vd.py`（SVG → VectorDrawable 烘焙变换）与 `tools/gen_legacy_icons.js`（传统 PNG）可复现生成。
- **工程化**：`apk/build.sh` 一键构建（固定调试签名）、`tools/version.py` 版本号算术、
  `tools/changelog.py` 提取发布说明、`.github/workflows/build.yml` 构建 APK 并在 `v*` 标签发布
  pre-Release（beta）或正式 Release。

### Changed

- 预设参数模型拆成「倍率模式」与「绝对弹簧组模式」；拖动变形/模糊/拖尾滑块保留当前弹簧组，
  拖动弹簧倍率滑块退回倍率模式，预设自动落到「自定义」。
- 旧版保存的「自定义（preset=4）」在读取时自动迁移为新的「自定义（6）」（iOS 26 为 4 且带 `spring_profile=1`）。

### Fixed

- 清理桌面进程动画热路径参数问题的根因处理：共 3 个 hook 都只在配置快照允许时改写，异常一律退回原厂结果。
- 修复 `getRemotePreferences` 在 LSPosed 2.2.2 上始终读到默认值的问题 —— 改用模块自带只读
  `ConfigProvider`（`com.mws.hypergesture.config`）+ 0.7 s 快照。
- 修复在 system context 下调用 ContentProvider 触发的
  `SecurityException: Given calling package android does not match caller's uid`。
- 修复弹簧 hook 返回 `Object[]` 导致框架抛
  `ClassCastException: Return value's type from hook callback does not match the hooked method`
  并让桌面崩溃的问题（改为 `Array.newInstance(SpringParam.class, len)`）。
- 修复 `getInsetsController()` 在 `setContentView` 之前调用导致的设置页启动崩溃。

### Known limitations

- 只适配 HyperOS 3 桌面 `RELEASE-7.50.x` 的本地弹簧路径（`SfAnim is enabled: false`）；SF 路径机型弹簧/模糊仍生效，
  拉伸 hook 可能不再被调用，缺少的 hook 会跳过并记日志。
- 变形拉伸只改飞行图标矩形与圆角，不修改 SurfaceFlinger 着色器。
