# 验证记录（小米 14 / houji / HyperOS 3.0.302.0 / Android 16）

环境：`23127PN0CC`（houji），系统 `OS3.0.302.0.WNCCNXM`，Android 16（API 36），Sukisu（`u:r:ksu:s0`），
LSPosed 2.2.2（7954），桌面 `com.miui.home` RELEASE-7.50.06.2581。
模块版本 `1.0.0-beta.1`（versionCode 10001），APK 调试签名 SHA-256
`1e3a6df5faa3ab3e6addf78176a5679b750d8c4ff00a983a8a713401abdfa671`。

## 1. 安装与作用域

- `adb install -r out/HyperGesture.apk` 成功；LSPosed 数据库 `modules` / `modules_state(enabled=1)` /
  `scope(com.miui.home)` 均已登记（由 LSPosed 管理器激活）。
- 重启桌面进程（`am force-stop com.miui.home`）后 LSPosed 模块日志：

```
模块已装入进程 com.miui.home · v1.0.0-beta.1（LSPosed 2.2.2，API 102）
已挂 SpringParamsProvider.generateSpringBundlesByAnimType
已挂 RecentBlurParams.Companion.getAppMoveStateParams
已挂 RecentBlurParams.Companion.getAppStateParams
已挂 RecentBlurParams.Companion.getHomeExitHoldParams
已挂 RecentBlurParams.Companion.getHomeHoldParams
已挂 RecentBlurParams.Companion.getHomeStateParams
已挂 RecentBlurParams.Companion.getRecentDragParams
已挂 RecentBlurParams.Companion.getRecentHoldParams
已挂 RecentBlurParams.Companion.getRecentStateParams
已挂 FloatingIconView2.update
com.miui.home：hook 成功 10，跳过 0，拦截体异常 0，生效 hook 组 3
```

## 2. 配置通道问题与修正

- 初版用 `getRemotePreferences("hypergesture")`：hook 能被命中，但读到的始终是默认值
  （`preset=0, resp=1.0, springActive=false`），而设置页进程的
  `/data/user/0/com.mws.hypergesture/shared_prefs/hypergesture.xml` 已写入 `preset=2` 等值。
- 改为 APK 内只读 `ConfigProvider`（`content://com.mws.hypergesture.config`）：
  - 用 system context 调 `ContentResolver.call` 会被系统拒绝：
    `SecurityException: Given calling package android does not match caller's uid 10144`；
  - 改为等待 `ActivityThread.currentApplication()` 返回宿主 Application（`packageName` 与
    `opPackageName` 均不是 `android`）后再调用，读取成功：

```
配置已读取：enabled=true, preset=2, resp=0.85, dampScale=1.0, dampOverride=0.72, stretch=0.3, blur=1.1,
scope(close/open/drag)=true/true/true, springActive=true, source=prefs
```

## 3. 崩溃与修正

- 首次带参数生效时桌面崩溃：
  `java.lang.ClassCastException: Return value's type from hook callback does not match the hooked method`，
  栈顶在 `RectFSpringAnim.setAnimParamByType` → hook 的 `chain.proceed()`。
  原因：`generateSpringBundlesByAnimType` 声明返回 `SpringParam[]`，hook 返回了 `Object[]`。
  修正：`Array.newInstance(SpringParam.class, len)`；修正后桌面 pid 稳定，`logcat -b crash` 无新 FATAL。

## 4. 预设「弹性」（响应 ×0.85、阻尼覆盖 0.72、变形 30%、模糊 ×1.10）

从设置页选「弹性」后做上滑手势，模块日志：

```
模糊重调[com.miui.home] getAppStateParams：120.000 → 132.000
弹簧重调[com.miui.home] OPEN_FROM_HOME：centerX ζ 1.100→0.720 r 0.300→0.255;
  centerY ζ 1.100→0.720 r 0.300→0.255; Width ζ 1.100→0.720 r 0.300→0.255;
  Height ζ 1.100→0.720 r 0.300→0.255; RadiusRatio ζ 1.100→0.720 r 0.300→0.255;
  Radius ζ 1.100→0.720 r 0.300→0.255; Ratio ζ 1.100→0.720 r 0.300→0.255; …
模糊重调[com.miui.home] getAppStateParams：120.000 → 132.000
弹簧重调[com.miui.home] CLOSE_TO_DRAG：centerX ζ 0.860→0.720 r 0.150→0.128; …
模糊重调[com.miui.home] getAppMoveStateParams：114.458 → 125.904
模糊重调[com.miui.home] getRecentStateParams：120.000 → 132.000
变形拉伸[com.miui.home] 进度 0.03 强度 0.04 高度 959.115→972.566 圆角 59.046→60.790
```

中途慢速滑动的屏幕截图可见：窗口缩成圆角卡片悬停在中部、桌面图标重新出现、背景壁纸处于模糊状态，
无花屏/裁切残留；松手后回到桌面且无崩溃。

## 5. 总开关（即时生效）

在设置页点「启用手势调校」开关关闭后：

```
shared_prefs: enabled=false
logcat: 配置已读取：enabled=false, preset=2, …
        spring 未改写（CLOSE_TO_DRAG）：enabled=false, …
        blur 未改写 getAppStateParams：enabled=false, …
        morph 未改写：enabled=false, …
```

再次打开后恢复 `enabled=true` 与改写日志。

## 6. 预设「跟手」（响应 ×0.72、阻尼 ×1.05、变形 0、模糊 ×1.00）

```
shared_prefs: preset=1 response_scale=0.72 damping_scale=1.05 damping_override=0.0
              morph_stretch=0.0 blur_scale=1.0 enabled=true
弹簧重调[com.miui.home] CLOSE_TO_DRAG：centerX ζ 0.860→0.903 r 0.150→0.108; …
blur 未改写 getAppStateParams / morph 未改写（参数为原厂值，正确跳过）
```

## 7. 滑块（变形拉伸）

在设置页把「变形拉伸」从 30% 拖到 70%：

```
shared_prefs: morph_stretch=0.7 preset=4（自定义）
UI: 变形拉伸 70%，分段按钮选中「自定义」
桌面进程日志：配置已读取：enabled=true, preset=4, … stretch=0.651 … → stretch=0.7
```

## 8. 设置页

`SettingsActivity` 冷启动、滚动、预设切换、滑块拖动、总开关切换均无崩溃；配色跟随 Monet（浅色为淡蓝紫），
`M3E` 卡片、药丸开关、分段按钮、滑块与变形预览 Canvas 均正常渲染。

---

# 第二轮：品牌图标、iOS 26 / Liquid 预设、流体拖尾（2026-12-16 下午）

## 9. 品牌图标

- `tools/svg2vd.py` 从 `brand/*.svg` 生成 `logo_graphic.xml`（250 路径）、`logo_wordmark.xml`（251 路径）、
  `ic_launcher_foreground.xml`（250 路径，108dp 画布内图形标高 54dp）；`mipmap-anydpi-v26/ic_launcher*.xml` 为
  白底（`#FFFFFFFF`）+ 上述前景 + monochrome；`mipmap-*dpi/ic_launcher*.png`（48–192px）为传统兜底。
- 重新安装并重启桌面后：桌面「HyperGesture」图标显示为白色圆角底 + 居中蓝色图形标（截图核对，大小与相邻图标协调）。
- 设置页顶部显示带文字图标（图形 + HyperGesture 字标，白色圆角底板；「Hyper」为黑色字所以深浅色都垫白底），
  「关于与诊断」卡片标题带 22dp 高的图形标；截图核对渲染正常。

## 10. 预设 `iOS 26`（preset=4，`spring_profile=1`）

设置页点「iOS 26」后 `hypergesture.xml`：

```
preset=4, spring_profile=1, morph_stretch=0.45, morph_lag=0.32, blur_scale=1.1,
response_scale=1.0, damping_scale=1.0, damping_override=0.0
```

桌面进程日志（`配置已读取 … profile=1, stretch=0.45, lag=0.32, blur=1.1, springActive=true`）：

```
弹簧重调[com.miui.home] OPEN_FROM_HOME：centerX ζ 1.100→1.000 r 0.300→0.300;
  Width ζ 1.100→1.000 r 0.300→0.320; Radius ζ 1.100→1.000 r 0.300→0.300; …
弹簧重调[com.miui.home] CLOSE_TO_DRAG：centerX ζ 0.860→0.860 r 0.150→0.140;
  RadiusRatio ζ 0.860→0.900 r 0.150→0.140; Radius ζ 0.860→0.900 r 0.150→0.140; …
模糊重调[com.miui.home] getAppStateParams：120.000 → 132.000
变形拉伸[com.miui.home] 进度 0.02 拉伸 0.14 拖尾 0.10 高度 804.753→876.449 圆角 52.746→59.084
```

（`变形拉伸` 那一行是在桌面当前页已有其图标的 App 上滑回桌面时出现；从图标不在当前页的 App 上滑回桌面不会创建
`FloatingIconView2`，不会触发该 hook。）

## 11. 预设 `Liquid`（preset=5，`spring_profile=2`）

```
shared_prefs: preset=5, spring_profile=2, morph_stretch=0.6, morph_lag=0.45, blur_scale=1.15
模糊重调[com.miui.home] getAppStateParams：120.000 → 138.000
弹簧重调[com.miui.home] CLOSE_TO_DRAG：centerX ζ 0.860→0.800 r 0.150→0.160;
  Width ζ 0.860→0.800 r 0.150→0.160; Radius ζ 0.860→0.850 r 0.150→0.160; …
模糊重调[com.miui.home] getAppMoveStateParams：103.165 → 118.640
变形拉伸[com.miui.home] 进度 0.08 拉伸 0.36 拖尾 0.27 高度 757.319→953.601 圆角 53.646→69.653
```

- 慢速上滑中段截图（Liquid）：窗口以圆角卡片形态向图标收缩、背景壁纸处于模糊态、预览卡片内显示
  「变形拉伸 36% · 拖尾 27%」；无花屏、无残留裁切，桌面进程 `logcat -b crash` 无新 FATAL，pid 稳定。
- 设置页截图：预设药丸两行（原厂/跟手/弹性/柔和，iOS 26/Liquid/自定义），选中 Liquid 后下方显示绝对弹簧组参数表
  （关闭 0.66/0.40 · 0.70/0.38 · 0.76/0.36 · 1.00/0.24；拖拽 …），弹簧卡片顶部提示「当前弹簧由 Liquid 预设的
  绝对弹簧组驱动…」，变形拉伸 60%、流体拖尾 45%、背景模糊 1.15× 读数正常。

## 12. 迁移与兼容

- 旧版 `preset=4`（自定义）且无 `spring_profile` 的数据读取为「自定义（6）」，不会误显示为 iOS 26；
  选中 iOS 26 后 `spring_profile=1`，正常识别。
- 本轮所有构建与调试期间未出现 hook 拦截异常；桌面进程 pid 15557 全程稳定。

（2026-12-16）
