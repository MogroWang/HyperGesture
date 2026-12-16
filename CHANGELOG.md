# Changelog

本项目的所有重要变更都记录在此文件。格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，
版本号遵循语义化版本：正式版 `x.y.z`，预发布 `x.y.z-beta.N`。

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
