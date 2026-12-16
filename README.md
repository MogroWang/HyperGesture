# HyperGesture

<p align="center">
  <img src="brand/hypergesture_text_white.svg" width="520" alt="HyperGesture">
</p>

[![build](https://github.com/MogroWang/HyperGesture/actions/workflows/build.yml/badge.svg)](https://github.com/MogroWang/HyperGesture/actions/workflows/build.yml)

面向 **HyperOS 3（Android 16）** 的 LSPosed 模块（**libxposed API 102**），用来调整系统手势动画：
弹簧手感、窗口/图标的液态变形（拉伸 + 流体拖尾）、手势期间背景模糊。参考
[kev1nweng/NothingKit](https://github.com/kev1nweng/NothingKit) 对 **iOS 26 / iOS 27 流体窗口**与
**Liquid Glass** 的动画参数，提供 `iOS 26`、`Liquid` 等 7 个预设。所有参数都能在自带设置页里开关和调节，
写入后在桌面进程后台线程里约 0.7 秒刷新一次，下一次手势动画立即生效。

当前版本：**1.0.0-beta.3**（见 [CHANGELOG.md](CHANGELOG.md)）。实测环境：小米 14（`houji`，
OS3.0.302.0，Android 16 / API 36），Sukisu + LSPosed 2.2.2，桌面 `com.miui.home` RELEASE-7.50.06.2581。

---

## 特性

- **三组 hook（11 个）**：弹簧参数、手势背景模糊、变形；全部只在配置允许时改写，异常一律退回原厂。
- **7 个预设**：原厂 / 跟手 / 弹性 / 柔和 / **iOS 26** / **Liquid** / 自定义；6 个滑块：响应倍率（**越大越快**）、
  阻尼倍率、阻尼覆盖、变形拉伸、流体拖尾、背景模糊倍率（弹簧三项仅在倍率模式下生效）。
- **变形动画优化**：窗口与飞行图标共用同一份变形后的矩形/圆角（在 `onAnimUpdate` 入口只改一次）；
  **流体拖尾**改为速度驱动的液态形变场（沿运动方向拉长、法向收窄、中心滞后、圆角放大，各由一根闭式弹簧带回，
  Liquid 低阻尼回弹）；预览按 iOS genie 的 9 行模型绘制真正锥形窗口。
- **M3E 设置页**：悬浮胶囊底栏分三页 —— **主页**（Logo、总开关、9 行 genie 变形预览、风格预设）、**调校**（弹簧手感、
  变形与模糊、生效范围、重启/重置）、**关于**（检查更新、下载并自动拉起系统安装器、**自定义历史版本弹窗**、诊断）。
  Monet 动态取色 + 深浅色、手写 M3E 组件（药丸开关、多行药丸选择、粗轨道滑块、32dp 大圆角卡片）；
  适配 Android 16 预测式侧滑返回（关弹窗 → 回主页 → 退出）与状态栏（内容让位、深浅色图标自适应）。
- **品牌图标**：桌面主标为设计稿图形标居中放在白色背景上（自适应图标 + 传统 PNG）；主页标题直接用透明底字标
  （深色主题用白色字标变体），不再垫白色底板。
- **工程化**：无 Gradle（`apk/build.sh` 一键构建，固定调试签名）、GitHub Actions CI、按版本号自动发布
  pre-Release（beta）或正式 Release。

## 它改了什么（三组 hook）

HyperOS 3 的上滑回桌面动画由系统桌面 `com.miui.home` 驱动：`RectFSpringAnim` 用一组弹簧逐帧求值窗口的
`centerX / centerY / Width / Height / Ratio / Radius / RadiusRatio / Alpha`，`LocalWindowAnimImplementor`
把它写进窗口事务，`RecentBlurViewElement` 驱动背景模糊，`FloatingIconView2` 画图标与窗口之间的变形。
模块只对准这些参数入口，不改 UI 结构、不碰私有字段：

| 组 | 目标（`com.miui.home`） | 改写内容 | 对应设置 |
|---|---|---|---|
| 弹簧参数 | `SpringParamsProvider$Companion#generateSpringBundlesByAnimType(AnimType, RectF, RectF)` 返回 `SpringParam[]` | 倍率模式：`response ÷ 响应倍率`（倍率越大越快）、`damping × 阻尼倍率`（或阻尼覆盖）；绝对弹簧组模式：按属性组直接替换为 iOS 26 / Liquid 的 (ζ, response) | 预设、响应倍率、阻尼倍率、阻尼覆盖、生效范围 |
| 手势背景模糊 | `RecentBlurParams$Companion` 中 8 个返回 `RecentBlurParams` 的状态方法 | `blurRadius × 模糊倍率`（钳到 0–360 px） | 背景模糊 |
| 窗口/图标变形 | `LocalWindowAnimImplementor.onAnimUpdate` 与 `FastLaunchLocalWindowAnimImplementor.onAnimUpdate` 的 `(RectF, progress, alpha, CornerRadii, cb)` | 在入口只改一次矩形与圆角：速度驱动的流体拖尾（沿运动拉长/法向收窄/中心滞后/圆角放大，闭式弹簧跟随）+ 液态拉伸；应用窗口与 `FloatingIconView2` 飞行图标收到同一个圆角矩形 | 变形拉伸、流体拖尾 |

- `SpringParamsProvider` 同时被本地弹簧路径 `RectFSpringAnim` 与合成器弹簧路径 `SfWindowAnimImplementor`
  使用，支持 SF 动画的机型也能吃到弹簧调校（本机 `SfAnim is enabled: false`，走本地路径）。
- 所有改写只在 **总开关打开** + **对应参数不是原厂值** + **动画类型在「生效范围」内** 时发生；任何异常都退回原厂结果。
- 返回数组必须用 `Array.newInstance(paramClass, len)` 构造为 `SpringParam[]`：libxposed 会校验 hook 回调
  返回值与声明类型一致，`Object[]` 会让桌面抛
  `ClassCastException: Return value's type from hook callback does not match the hooked method`。
- 变形为什么不再 hook `FloatingIconView2`、也不再改窗口表面矩阵：桌面自己会把 `currentRect` 的宽高比用于
  任务表面裁剪（窗口内容正好填满矩形），图标视图也按矩形与圆角绘制；只要在 `onAnimUpdate` 把同一份变形后的
  rect/radii 交给下游，窗口与图标天然贴合。只改图标会让窗口不变，额外乘纵向矩阵会把已贴合的内容二次拉伸，
  两者都会在点击打开 / 收起时出现两个形状（beta.1 的问题，beta.2 已移除）。

## 预设与 iOS 26 / Liquid 参数

`Prefs.PRESET_VALUES`（依次：响应倍率、阻尼倍率、阻尼覆盖、变形拉伸、模糊倍率、流体拖尾、弹簧组）。
**响应倍率是速度倍率：数值越大越快**（`response = 原值 ÷ 倍率`，1.40× = 快 40%）；beta.1 的时间倍率旧配置
在读取时自动取倒数迁移。

| 预设 | 响应倍率 | 阻尼倍率 | 阻尼覆盖 | 变形拉伸 | 模糊倍率 | 流体拖尾 | 弹簧组 |
|---|---|---|---|---|---|---|---|
| 原厂 | 1.00 | 1.00 | 0 | 0% | 1.00 | 0% | 倍率 |
| 跟手 | 1.40 | 1.05 | 0 | 0% | 1.00 | 0% | 倍率 |
| 弹性 | 1.18 | 1.00 | 0.72 | 30% | 1.10 | 15% | 倍率 |
| 柔和 | 0.80 | 1.00 | 0 | 15% | 1.20 | 0% | 倍率 |
| **iOS 26** | 1.00 | 1.00 | 0 | 45% | 1.10 | 32% | iOS 26 |
| **Liquid** | 1.00 | 1.00 | 0 | 60% | 1.15 | 45% | Liquid |
| 自定义 | 由滑块决定 | | | | | | 保留或退回倍率 |

**绝对弹簧组**（`core/SpringProfiles.java`，表中为 `ζ / response 秒`）。HyperOS 每个属性各有 (ζ, response)，
模块把 `centerX/centerY` 归为位置、`Width/Height` 为尺寸、`Ratio/Radius/RadiusRatio` 为形状、
`Alpha/SurfaceExtAlpha/appLeashBlurRadius` 为透明度；不同组落位节奏不同，就是窗口「变形」的来源：

| 预设 | 场景 | 位置 | 尺寸 | 形状 | 透明度 |
|---|---|---|---|---|---|
| iOS 26 | 关闭（上滑回桌面） | 0.83 / 0.50 | 0.84 / 0.55 | 1.10 / 0.40 | 1.00 / 0.30 |
| iOS 26 | 打开（从图标） | 1.00 / 0.30 | 1.00 / 0.32 | 1.00 / 0.30 | 1.00 / 0.24 |
| iOS 26 | 拖拽跟手 | 0.86 / 0.14 | 0.86 / 0.14 | 0.90 / 0.14 | 1.00 / 0.16 |
| Liquid | 关闭 | 0.66 / 0.40 | 0.70 / 0.38 | 0.76 / 0.36 | 1.00 / 0.24 |
| Liquid | 打开 | 0.62 / 0.38 | 0.68 / 0.36 | 0.72 / 0.34 | 1.00 / 0.22 |
| Liquid | 拖拽跟手 | 0.80 / 0.16 | 0.80 / 0.16 | 0.85 / 0.16 | 1.00 / 0.16 |

参数出处（NothingKit 的 `docs/motion-research/01-ios26-spec.md`、`19-m7-ios27-calibration.md`、
`03-spring-engine-math.md`、`FluidWindowHook.kt`）：

- iOS 26 上滑关闭：位置 ζ 0.8–0.86 / response 0.45–0.55、尺寸 ζ 0.84 / 0.55、布局（形状）ζ 1.1 / 0.425–0.375
  —— 位置先到、形状后到，窗口像被「倒进」图标；从图标打开：临界阻尼 ζ 1.0 / response 0.30–0.34；
  跟踪 ζ 0.86 左右 / response ≈0.15。这里取中间行并略收 pace。
- Liquid：Liquid Glass 的果冻形变 —— 按压 ζ 0.6–0.7 @ k≈250（response≈0.40s），速度弹簧 ζ 0.5 @ k=300（0.36s）。

**弹簧模式切换规则**：在绝对弹簧组预设下拖动「响应倍率 / 阻尼倍率 / 阻尼覆盖」会退回倍率模式并变成自定义；
拖动「变形拉伸 / 流体拖尾 / 背景模糊」只改预设标签，保留当前弹簧组。早期版本的「自定义（preset=4）」
（没有 `spring_profile` 键）读取时自动迁移为新的「自定义（6）」。

## 变形动画

`core/Tuning.java` 里的公式由 hook 与设置页预览共用：

- **统一样式与连续性**：在 `onAnimUpdate` 入口只改一次 `currentRect` 与 `CornerRadii`，应用窗口与飞行图标
  共用同一份变形后的圆角矩形；只作用于图标飞行类动画（`OPEN_FROM_HOME / CLOSE_TO_HOME / CLOSE_TO_HOME_CENTER /
  CLOSE_TO_DRAG / CLOSE_FROM_FEED / OPEN_FROM_ELEMENT`）。
- **拉伸包络**：`e(p) = p² (1−p)^2.6 / peak`，`p∈[0,1]`（0 = 贴在图标上，1 = 全屏），峰值在 p≈0.435；
  两端点的值与斜率都为 0，起手和落位都不会跳变（beta.1 的 `p^0.6(1−p)^1.1` 在 p=0 斜率无穷大，会有起手跳变）。
- **`Tuning.deform(w, h, r, s)`**：长边 ×(1+0.26s)、短边 ×(1−0.12s)，圆角 ×(1+0.45s) 且不超过短边一半。
  滑块 100% 时高 +26% / 宽 −12% / 圆角 +45%；Liquid（s=0.6）约 +15.6% / −7.2% / +27%。
- **流体拖尾**：按 iOS 26/27 genie 行模型（`core/Genie.java`）与博客的逐行弹簧思路，在单一图层能改的范围内
  落成速度驱动的形变场：平滑速度 → 目标量「沿运动方向拉长（最多 +38%，法向收窄 ×0.42）」「中心逆运动滞后
  （±13% 高）」「圆角放大（×0.85 拉长量）」，三项各由一根闭式弹簧（Liquid response 0.13s/ζ 0.62，其余
  0.20s÷倍率/ζ 0.86）跟随，再乘两端归零的 `sin(πp)^0.8` 包络与 `Tuning.deform` 拉伸；会话间隔 >180ms
  或动画类型切换时重置。真实桌面窗口在未替换合成器着色器的设备上只能以矩形飞行，因此桌面端表现为
  窗口/图标同步的拉伸、滞后与回弹；设置页预览按 9 行逐行弹簧绘制完整 genie 锥形，作为效果参照。

## 品牌图标

- **桌面主标**：用图形标（`brand/hypergesture_graphic.svg`），居中放在**白色背景**上，高约 54/108 dp（落在自适应
  图标 66dp 安全区内）。`mipmap-anydpi-v26/ic_launcher.xml` 为自适应图标（白底 + `drawable/ic_launcher_foreground.xml` +
  monochrome），`mipmap-*dpi/ic_launcher.png`（48/72/96/144/192）与 `ic_launcher_round.png` 为传统兜底。
- **主页标题**：直接使用透明底 `drawable/logo_wordmark.xml`（不再垫白色底板）；深色主题自动换用
  `drawable/logo_wordmark_dark.xml`（Hyper 字标改白、品牌蓝提亮），详见 `AboutPage` 里的图形标。
- 生成：`python3 tools/svg2vd.py` 把两个 SVG（仅 `M/L/C/Z` + 轴对齐 `translate/scale/flip`）的嵌套变换烘焙成
  VectorDrawable；`tools/gen_legacy_icons.js` 用 sharp 生成传统 PNG（仅换稿时手动跑一次，CI 不需要 Node）。

## 配置通道

libxposed 的 `getRemotePreferences(group)` 在本机 LSPosed 2.2.2 上读到的始终是默认值（实测），所以模块改用
APK 内的**只读 ContentProvider**：

```
设置页（com.mws.hypergesture 进程，SharedPreferences "hypergesture"）
        │ 同一进程、同一份 SharedPreferences
        ▼
ConfigProvider  content://com.mws.hypergesture.config  call("get") → Bundle（导出、只读、无写入口）
        │ 桌面进程内 ConfigStore 后台线程每 0.7 s 读一次（必须用宿主 Application Context）
        ▼
不可变 Prefs 快照（volatile）── hook 只做一次 volatile 读，不在动画热路径上跨进程调用
```

- 总开关关闭时 hook 照常挂着但只读不改，效果与原厂一致，**切换即时生效，无需重启**。
- 「重启桌面进程」写 `restart_request` 时间戳；桌面进程轮询线程看到比本进程装入时刻新的请求就
  `killProcess(myPid())`，系统把桌面拉回来并重新装入模块（更新 APK 或 LSPosed 作用域后使用）。

## 设置页（M3E）

纯 Android View 手写的一套 M3E 小组件（`ui/M3.java`）：Monet 动态取色 + 深浅色、32dp 大圆角卡片、
`ChipFlow` 多行药丸选择、弹簧驱动的药丸开关（拇指用与本项目相同的 `core/Spring` 闭式弹簧方程）、
粗轨道滑块 + 读数药丸、药丸按钮。页面由**悬浮胶囊底栏**分成三页：

- **主页**：透明底品牌字标（无白色底板）、总开关、变形预览画布（`ui/MorphPreviewView.java`：9 行 genie 逐行弹簧，
  每行位置/尺寸/圆角按当前预设与行因子换算，拟合成两行后按行采样绘制锥形窗口，可按住拖动、松手看弹簧、闲置自动演示）、风格预设（两行药丸
  `原厂 / 跟手 / 弹性 / 柔和` 与 `iOS 26 / Liquid / 自定义`，绝对弹簧组预设下方显示参数表）。
- **调校**：弹簧手感（响应倍率 0.40–1.80×，**越大越快**；阻尼倍率、阻尼覆盖）、变形与模糊（变形拉伸 0–100%、
  流体拖尾 0–80%、背景模糊 0–2.00×）、生效范围（回到桌面 / 打开应用 / 拖拽与打断）、重启桌面进程、恢复原厂参数。
- **关于**：应用信息与诊断；**软件更新**（检查更新、版本说明；有新版时可下载并自动拉起系统安装器）；
  **历史版本**（自定义弹窗 `HistoryPopup`：大圆角 M3E 卡片 + 遮罩、淡入上浮动画、内容自适应高度滚动，
  每行任选版本下载安装）；未授予「安装未知应用」时先跳转授权页，返回后自动继续安装。
  侧滑返回按「关闭历史弹窗 → 回到主页 → 退出」处理并跟手缩放；页面切换带滑动淡入；内容避让状态栏/刘海/导航栏。
  下载保存到 `cache/updates/HyperGesture-<version>.apk`，经只读 `ApkProvider`（`content://com.mws.hypergesture.apk`）
  以 `content://` URI + 读授权交给系统安装器；更新源为
  `https://api.github.com/repos/MogroWang/HyperGesture/releases`。

## 构建、CI 与发布

只依赖 Android SDK（build-tools 36 的 `aapt2`/`d8`/`zipalign`/`apksigner`）与 JDK 11+，不需要 Gradle：

```bash
./apk/build.sh              # 调试签名（固定密钥，可覆盖安装）
./apk/build.sh --release    # 发布签名（需要 signing/release.jks 或 CI secrets）
adb install -r out/HyperGesture.apk
```

版本号唯一来源 `apk/version.properties`（`version=1.0.0-beta.3`），由 `tools/version.py` 换算 versionCode：
`-beta.N` → base+N；正式版 `x.y.z` → base+9（同一版本 beta 永远小于正式版，可直接覆盖安装）。

**CI**（`.github/workflows/build.yml`）：

- 所有触发都会构建 APK、校验 `META-INF/xposed` 元数据并上传 artifact `HyperGesture-<version>`。
- **自动发布**：推送 `main`（或手动 `workflow_dispatch`）时，CI 读取 `apk/version.properties` 得到版本号 `X`：
  - 若 GitHub 上还没有 `vX` 的 Release，就自动创建并推送标签 `vX`，从 `CHANGELOG.md` 抽取该版本说明，
    创建 GitHub Release 并上传 `out/HyperGesture.apk`；
  - 版本号含 `-beta.N` → **pre-Release**（`prerelease: true`，标题带「Beta 预发布」）；正式版 `x.y.z` →
    正式 **Release**（`make_latest: true`）；
  - 若 `vX` 的 Release 已存在（同一版本多次提交），只重新构建并上传 artifact，不覆盖已有 Release。
- 也兼容手动推送 `v*` 标签：先校验标签与 `apk/version.properties` 一致再发布。
- PR 只构建，不发布。同一版本发布后再提交代码不会重复发版；要发新版只需改 `apk/version.properties`
  （和 `CHANGELOG.md`）并推到 `main`。
- 签名：默认用仓库固定的调试密钥；在仓库 Secrets 配置 `RELEASE_KEYSTORE_BASE64`（Base64 编码的 keystore）、
  `RELEASE_KEYSTORE_PASSWORD`、可选 `RELEASE_KEY_ALIAS` 时自动改用 `--release` 签名。

发布流程（无需手动打标签）：

```bash
# 1. 更新 apk/version.properties（beta 用 1.0.0-beta.3，正式版用 1.0.0）与 CHANGELOG.md
git add -A && git commit -m "release: 1.0.0-beta.3"
# 2. 推送 main，CI 自动判断版本号、打标签并发布 pre-Release 或 Release
git push origin main
```

## 安装与启用

1. `adb install -r out/HyperGesture.apk`（或从 Release 下载 APK 安装）。
2. LSPosed / Vector 管理器里启用 **HyperGesture**，作用域只勾选 **系统桌面（`com.miui.home`）**。
   安装后 LSPosed 会弹「Xposed 模块尚未激活」通知，点其中的「激活模块」即可登记并勾选作用域。
3. 重启桌面进程：点设置页「重启桌面进程」或 `su -c 'am force-stop com.miui.home'` 后按 Home 键。
4. 打开 HyperGesture 选一个预设（推荐先试 **iOS 26**），回到桌面从一个**当前页有图标的 App** 上滑回桌面。
   改动 0.7 秒内被桌面进程读到，不需要重启。

## 验证摘要

完整记录见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。本轮新增验证：

- 图标：桌面图标为白底居中图形标；设置页顶部带文字图标（浅/深色均可读）；「关于与诊断」卡片图形标正常。
- iOS 26 预设：
  `CLOSE_TO_DRAG：centerX ζ 0.860→0.860 r 0.150→0.140; Radius ζ 0.860→0.900 r 0.150→0.140; …`、
  `OPEN_FROM_HOME：centerX ζ 1.100→1.000 r 0.300→0.300; Width ζ 1.100→1.000 r 0.300→0.320; …`、
  `模糊重调 120→132`、`变形拉伸 进度 0.02 拉伸 0.14 拖尾 0.10 高度 804.753→876.449 圆角 52.746→59.084`。
- Liquid 预设：
  `CLOSE_TO_DRAG：centerX ζ 0.860→0.800 r 0.150→0.160; Radius ζ 0.860→0.850 r 0.150→0.160; …`、
  `模糊重调 120→138`、`变形拉伸 进度 0.08 拉伸 0.36 拖尾 0.27 高度 757.319→953.601 圆角 53.646→69.653`。
- 慢速上滑中段截图：窗口以圆角卡片形态向图标收缩、背景模糊正常、无花屏/裁切残留；桌面进程无 FATAL。

## 目录

```
HyperGesture/
├── README.md / CHANGELOG.md / AGENTS.md（agent.md → AGENTS.md）
├── .github/workflows/build.yml      CI：构建 + 按版本自动发布
├── brand/                           设计稿 SVG（图形标、带文字标及其白底版）
├── apk/
│   ├── build.sh / version.properties / keys/ / libs/libxposed-api-102.jar
│   └── src/
│       ├── AndroidManifest.xml（Activity + 只读 ConfigProvider + 只读 ApkProvider）
│       ├── res/  drawable（logo_*、ic_launcher_foreground、ic_tab_*）、mipmap-*、values
│       ├── resources/META-INF/xposed/{module.prop, java_init.list, scope.list}
│       └── java/com/mws/hypergesture/
│           ├── core/  Spring · Tuning · SpringProfiles
│           ├── rt/    Prefs · ConfigProvider · ConfigStore · MemoryPrefs · HLog · Updater · ApkProvider
│           ├── xposed/ Module · Hooks · LauncherHooks · MorphDriver
│           └── ui/    M3 · MorphPreviewView · SettingsActivity · AboutPage · HistoryPopup · AboutPage
├── tools/  version.py · svg2vd.py · gen_legacy_icons.js · changelog.py
├── docs/VERIFICATION.md
└── out/HyperGesture.apk              构建产物（不入库）
```

## 排查

- 日志：`adb logcat -s HyperGesture:*` 或 LSPosed 模块日志（标签 `HyperGesture`）。`配置已读取：…` 给出当时的
  `enabled/preset/profile/stretch/lag/blur` 快照；`弹簧重调 / 模糊重调 / 变形拉伸` 给出实际改写值。
- 日志里 `hook 成功 10` 但无 `弹簧重调`：检查总开关、预设是否为「原厂」、对应参数是否为原厂值、动画类型是否被
  「生效范围」过滤（verbose 日志会写 `未改写` 及全部参数）。
- 没有 `变形拉伸` 且窗口只是缩成卡片：这次落点是最近任务（`CLOSE_TO_RECENTS`）或图标不在当前桌面页 —— 变形 hook
  只在窗口飞回桌面图标（`FloatingIconView2`）时触发，从桌面当前页已有的图标上滑即可。
- 出现 `ClassCastException: Return value's type from hook callback…`：hook 返回数组类型与声明不符，见上文 `SpringParam[]`。
- 设置页改了参数没反应：确认 LSPosed 里启用了模块、勾选 `com.miui.home`，并重启过桌面进程（使模块加载）。

## 限制

- 只适配 HyperOS 3 桌面 `RELEASE-7.50.x` 的本地弹簧路径；其它固件类名/方法签名若有变化，缺失的 hook 会被跳过并记日志。
- 变形拉伸/拖尾只改 `FloatingIconView2` 的飞行图标矩形与圆角，不修改 SurfaceFlinger 着色器；SF 动画路径机型上
  弹簧与模糊调校仍生效，拉伸 hook 可能不再被调用。
- 配置通道 `ConfigProvider` 导出但只读，只返回非敏感的调校参数。
- 绝对弹簧组参数是依据 NothingKit 公开研究做的近似复刻，不是 iOS 原厂逐帧等价的精确移植。
- iOS 26 / Liquid 预设的形变幅度（45%/60% 拉伸、32%/45% 拖尾）是针对手机竖屏图标飞行调的观感值，可自行微调。
