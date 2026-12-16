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

## 1.0.0-beta.2（2026-12-16 晚）

环境：小米 14（houji，OS3.0.302.0 / Android 16），Sukisu + LSPosed 2.2.2，桌面 `com.miui.home`，
APK `out/HyperGesture.apk`（versionName `1.0.0-beta.2` / versionCode `10002`，SHA-256 `5ecb1aa4…`）。

### 模块与 hook

- 重启桌面后模块日志：`变形通道就绪：onAnimUpdate 同步改写窗口与图标的矩形/圆角`，
  `已挂 LocalWindowAnimImplementor.onAnimUpdate`、`FastLaunchLocalWindowAnimImplementor.onAnimUpdate`，
  `hook 成功 11，跳过 0，拦截体异常 0，生效 hook 组 3`；全程 crash buffer 无 FATAL。
- 响应倍率（越大越快）：选「跟手」后 `response_scale=1.4`，桌面日志
  `CLOSE_TO_HOME_CENTER：centerX ζ 0.900→0.945 r 0.300→0.214`（0.30 ÷ 1.4 = 0.214），
  验证倍率越大 response 越小；旧配置迁移 `schema=2` 写入正常。
- 变形（Liquid：stretch 0.6 / lag 0.45）：
  - `OPEN_FROM_HOME 进度 0.07 拉伸 0.06 拖尾 0.04 宽 270→268 高 297→301 圆角 56.9→58.4`；
    高峰 `进度 0.44 拉伸 0.36 拖尾 0.27 宽 635→542 高 993→1055 圆角 120.4→…`。
  - `CLOSE_TO_HOME 进度 0.95 拉伸 0.00 拖尾 0.00 宽 207→207 高 240→241 圆角 43.1→43.3`（两端归零）。
  - 只挂两个 `onAnimUpdate`；已移除 `FloatingIconView2.update` 与 `SurfaceParams.applyTo` 两个 hook
    （后者额外乘纵向矩阵会把桌面已按矩形裁剪好的窗口内容二次拉伸，实测出现外层高卡片 + 内层矮黑窗的双形状）。
- 真机录屏逐帧（`screenrecord` + AVAssetReader 抽帧，53–81 fps）：
  - 冷启动点击设置图标（Liquid）：中段为单一完整的黑色圆角高卡片，窗口内容与卡片边缘完全贴合，无双层/缺口。
  - 热启动上滑回桌面：Settings 列表内容随卡片一起收窄拉长，四角与内容填充一致，落位到桌面图标无跳变。
  - 热启动点击打开：窗口从图标卡片连续放大到全屏，形状与圆角全程一致。

### 设置页 / 更新中心

- 悬浮胶囊底栏三页（主页 / 调校 / 关于）切换正常；主页 Logo 去掉白色底板，深色主题显示白色 Hyper 字标 +
  提亮蓝色 Gesture（`logo_wordmark_dark`），浅色主题用原字标；三页滚动、滑块、预设切换均无崩溃。
- 关于页：`检查更新` 拉到 GitHub Release `v1.0.0-beta.1`（Beta 预发布，2026-12-16，0.2 MB），
  当前 1.0.0-beta.2 (10002) 高于远端时提示「尚未发布的本地版本」；历史版本卡片展示版本徽章、日期、大小与说明。
- 历史版本下载与安装：点击 `安装` → 下载 `HyperGesture-1.0.0-beta.1.apk`（173 906 字节）到
  `cache/updates/`；未授权时跳到「安装未知应用」页，授权返回后自动拉起系统安装器
  （`com.miui.securitycenter/.miuipath.ui.ConfirmStartActivity` 确认安装弹窗出现，界面显示更新包名与大小）。
- 下载器改为手动跟随 GitHub 302 重定向并记录 `HyperGestureUpdate` 日志（自动跟随在设备上会读超时）。

## 1.0.0-beta.3（2026-12-16 晚）

环境：小米 14（houji，OS3.0.302.0 / Android 16），Sukisu + LSPosed 2.2.2，桌面 `com.miui.home`，
APK `out/HyperGesture.apk`（versionName `1.0.0-beta.3` / versionCode `10003`）。

### 流体拖尾 / 变形

- 重做方案：桌面端为速度驱动的形变场（45ms 指数平滑速度 → 拉长/滞后/圆角目标，五根闭式弹簧跟随，
  `sin(πp)^0.8` 两端归零包络 + `Tuning.deform`）；`SurfaceParams.applyTo` 的 `setStretchEffect` 方案经真机
  实测对容器 leash 无效（原厂合成器需要 buffer 与逐行着色补丁），已移除；预览端按 `core/Genie.java` 9 行 genie
  逐行弹簧绘制锥形窗口（两行最小二乘 + √u 混合 + 按行采样内容）。
- 真机日志（Liquid 预设，`preset=5 / spring_profile=2 / morph_stretch=0.6 / morph_lag=0.45`）：
  - `拖尾[OPEN_FROM_HOME/LocalWindowAnimImplementor] p=0.71 源 914×1733 拉长 31% 滞后 -25,-73 形变 797×2250 速度 2747,5828`
  - 起点 `p=0.03 形变 228×239`、落位 `p=1.00 形变 1224×2814（滞后 0,0）`，两端回到原厂尺寸与位置。
  - 录屏逐帧（`screenrecord` + AVAssetReader，104 fps）：打开中段窗口为明显拉长的圆角卡片，窗口与飞行图标
    轮廓一致；收起方向日志 `CLOSE_TO_HOME p=0.10 源 291×587 拉长 4%`、落位 `169×164` 无跳变。
  - 设置页预览录屏（120 fps）：自动演示打开/关闭时窗口呈锥形（图注 `genie 锥度 7%–9% · 拉伸 26%–40%`），
    图标侧先收窄、底边保持窗口运动，与 `Genie` 行模型一致。
- 崩溃缓冲区全程 0 条 FATAL。

### 历史版本弹窗 / 侧滑返回 / 状态栏

- 关于页「历史版本」卡片显示 `共 2 个版本 · 最新 v1.0.0-beta.2（Beta 预发布）`，点击「查看（2）」弹出
  **自定义**浮层：遮罩 + M3E 大圆角卡片、标题/关闭按钮、两行版本（徽章、日期、大小、说明、安装按钮），
  列表高度随内容收缩（布局验证 card 1110×1738，居中 y=533，顶部让位状态栏 134px）；点击「安装」进入下载
  并拉起系统安装器（MIUI 确认 InstallerX 弹窗出现）。
- 返回键顺序：弹窗打开 → 第一次返回关闭弹窗并停留关于页；第二次返回切回主页；第三次返回退出到桌面。
  系统侧滑返回（`input swipe 3 1300 700 1300 250`）在调校页触发 `OnBackInvokedCallback` 回到主页，进程未退出。
- 状态栏：内容裁切在状态栏下方（`clipToPadding=true` + insets），深浅色下状态栏图标与背景对比正常；
  底部导航胶囊避让手势条高度。
