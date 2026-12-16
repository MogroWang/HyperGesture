# AGENTS.md — HyperGesture 开发指南

面向在本仓库里工作的编码代理（以及新加入的维护者）。先读这一页，再读 `README.md` 与 `docs/VERIFICATION.md`。

## 项目一句话

HyperOS 3（Android 16）上基于 **libxposed API 102** 的手势动画调校模块（LSPosed / Vector）：
不改系统分区，在桌面进程 `com.miui.home` 里改手势弹簧参数、图标变形（拉伸 + 流体拖尾）与手势背景模糊，
自带纯 Android View 手写的 Material 3 Expressive（M3E）设置页。目标设备实测：
小米 14（houji，OS3.0.302.0，Android 16），Sukisu + LSPosed 2.2.2。

## 构建（无 Gradle）

只用 Android SDK（build-tools 36 的 `aapt2`/`d8`/`zipalign`/`apksigner`）与 JDK 11+：

```bash
./apk/build.sh              # 调试签名（apk/keys 固定密钥，指纹 1e3a6df5…dba6，可覆盖安装）
./apk/build.sh --release    # 需要 signing/release.jks（或 CI secrets，见下）
./apk/build.sh --version    # 打印 versionCode
python3 tools/version.py code 1.0.0-beta.1
```

产物：`out/HyperGesture.apk`（`out/` 已在 `.gitignore`，不入库）。`apk/build.sh` 会把
`apk/version.properties` 的版本写进生成的 `rt/BuildInfo.java`，并把 aapt2 生成的 `R.java`
一起编译（设置页引用 `R.drawable.logo_*` / mipmap 图标）。

## 目录速查

| 路径 | 作用 |
|---|---|
| `apk/version.properties` | 唯一版本号来源（`version=x.y.z` 或 `x.y.z-beta.N`） |
| `apk/src/resources/META-INF/xposed/` | API 102 元数据：`module.prop`（min/target=102，staticScope=true）、`java_init.list`、`scope.list`（仅 `com.miui.home`） |
| `apk/src/java/.../xposed/Module.java` | API 102 入口：`onModuleLoaded` / `onPackageLoaded` / `onPackageReady`，只对 `com.miui.home` 及其子进程生效 |
| `.../xposed/LauncherHooks.java` | 三组 hook 的安装（弹簧 / 模糊 / 变形），异常捕获后退回原厂 |
| `.../xposed/MorphDriver.java` | 变形引擎：onAnimUpdate 入口统一改写窗口与图标的矩形/圆角；流体拖尾为速度驱动形变场（拉长/滞后/圆角，闭式弹簧），反射适配 `CornerRadii` |
| `.../core/Tuning.java` | 唯一换算公式：倍率 / 绝对弹簧组 → 实际 (ζ, response)；变形包络、拉伸 `deform()`、拖尾强度/弹簧；hook 与预览共用 |
| `.../core/Genie.java` | iOS genie 行模型：`rowFactor(g,v,opening)`（m=0.231/0.45）、`genieG()`、9 行→两行最小二乘 `fit()`；预览与文档共用 |
| `.../core/SpringProfiles.java` | iOS 26 / Liquid 绝对弹簧组参数表（按 打开/关闭/拖拽 × 位置/尺寸/形状/透明度） |
| `.../core/Spring.java` | 闭式求值阻尼弹簧（临界/欠/过阻尼），预览与拖尾用 |
| `.../rt/Prefs.java` | 键名、默认值、预设表 `PRESET_VALUES`、旧配置迁移 `migrate()`（`schema=2`）、派生判断、`describe()` 诊断 |
| `.../rt/Updater.java` | 更新中心：拉取 GitHub Releases、解析版本号/APK 资产、手动跟随重定向下载 APK、校验 ZIP、拉起安装器/授权页 |
| `.../rt/ApkProvider.java` | 只读 APK 通道 `content://com.mws.hypergesture.apk/updates/<name>.apk`（cache/updates 下的 .apk） |
| `.../rt/ConfigProvider.java` / `MemoryPrefs.java` / `ConfigStore.java` | 只读配置通道：设置页 SharedPreferences → Bundle → 桌面进程 0.7s 快照（hook 只做 volatile 读） |
| `.../rt/HLog.java` | 同时写 logcat 与 LSPosed 模块日志，标签 `HyperGesture` |
| `.../ui/M3.java` | M3E 小组件：色板、卡片、`Pill` 开关、`ChipFlow`、`Segmented`、滑块、按钮 |
| `.../ui/SettingsActivity.java` | 设置页宿主：悬浮底栏（主页 / 调校 / 关于）、主页（总开关/预览/预设）、调校页（弹簧/变形模糊/范围/重启重置）、预测式返回与状态栏适配 |
| `.../ui/AboutPage.java` | 关于页：检查更新、下载 APK 并自动拉起安装器（含未知来源授权回流）、历史版本入口、诊断 |
| `.../ui/HistoryPopup.java` | 自定义历史版本弹窗（非系统 AlertDialog）：M3E 大圆角卡片、遮罩/返回关闭、上浮淡入、内容自适应滚动、版本安装状态 |
| `.../ui/MorphPreviewView.java` | 预览画布：9 行 genie 逐行弹簧，拟合成两行后按行采样绘制锥形窗口，可拖动、松手看弹簧、闲置自动演示 |
| `brand/*.svg` | 设计稿原件（图形标、带文字标）；`tools/svg2vd.py` 生成 `res/drawable/logo_*.xml`、`ic_launcher_foreground.xml`（不要把生成物手改） |
| `tools/gen_legacy_icons.js` | 可选：用 sharp 重新生成 `mipmap-*dpi` PNG（需要 `NODE_PATH` 指向已装 sharp 的目录） |
| `tools/changelog.py` | 从 `CHANGELOG.md` 抽某版本发布说明，供 CI 写 Release body |
| `.github/workflows/build.yml` | CI：push/PR 构建并上传 artifact；push main 自动按版本号补打标签并发布 pre-Release（beta）或 Release（已有 Release 则跳过） |
| `docs/VERIFICATION.md` | 真机验证记录（每次改动后追加一行/一节） |

## 三组 hook（全部在 `LauncherHooks.java`）

1. **弹簧**：`com.miui.home.recents.util.SpringParamsProvider$Companion#generateSpringBundlesByAnimType(AnimType, RectF, RectF)`
   → 替换返回的 `SpringParam[]`。**必须用 `Array.newInstance(paramClass, len)` 构造**（返回 `Object[]` 会被框架
   抛 `ClassCastException: Return value's type from hook callback does not match the hooked method` 并让桌面崩溃）。
   `SpringParam` 公开构造器 `(String key, float damping, float response, float impulse)`，getter `getKey/getDamping/getResponse`。
2. **模糊**：`RecentBlurParams$Companion` 里所有返回 `RecentBlurParams` 的方法（反射扫描，当前 8 个）→ 用公开构造器
   `(blurRadius, dimming, dampingRatio, response)` 重建，只改模糊半径。
3. **变形**：`LocalWindowAnimImplementor.onAnimUpdate(RectF, float, float, CornerRadii, IValueCallBack)` 与
   `FastLaunchLocalWindowAnimImplementor.onAnimUpdate`（签名相同）。`args[0]=currentRect`、`args[1]=progress(0..1)`、
   `args[3]=CornerRadii`（桌面私有类，用反射读写，构造器 `(float,float,float,float)`）。
   在入口**只改一次** rect 与 radii（`MorphDriver.transform`：速度平滑 → 拉长/滞后/圆角三项目标由闭式弹簧
   跟随 + `Tuning.deform` 拉伸；再乘 `sin(πp)^0.8` 包络），然后 `chain.proceed(newArgs)`。下游的应用窗口（`ClipAnimationHelper`：按宽度等比缩放 + 按 rect 宽高比裁剪）与
   飞行图标（`FloatingIconView2.update`）都会自然收到同一份变形后的圆角矩形 —— **不要再单独 hook FloatingIconView2，
   也不要额外改窗口表面矩阵**：桌面会按 rect 宽高比裁剪窗口内容，它本来就填满 rect；额外乘纵向矩阵会让冷启动/热启动
   的窗口内容与图标卡片分成两个形状（beta.1 的跳变根因）。

约定：

- hook 回调里任何异常都不能逃出去：先 `chain.proceed()` 再在 try/catch 里算改写；失败返回原结果。
- `SpringParamsProvider` 同时被本地弹簧路径 `RectFSpringAnim` 与 SF 路径 `SfWindowAnimImplementor` 使用；本机
  `SfAnim is enabled: false`，只有本地路径。`CLOSE_TO_DRAG` 只在「窗口跟手」阶段，`CLOSED_TO_HOME` 落回图标时才创建
  `FloatingIconView2`；想验证变形 hook 必须从桌面当前页已有的图标上滑回桌面（去最近任务不会触发）。
- 生效条件：`prefs.enabled() && 对应参数非原厂 && prefs.appliesToAnim(animType)`。

## 配置通道（重要坑）

- 本机 LSPosed 2.2.2 的 `getRemotePreferences("hypergesture")` 在注入进程里**始终读到默认值**（实测），不要改回它。
- 正确通道：`ConfigProvider`（`content://com.mws.hypergesture.config`，`call("get")` 返回 Bundle，导出但只读）
  + `ConfigStore` 后台线程每 700ms 刷新不可变快照。**新增配置键时**：`Prefs`（键常量 + getter + 默认 +
  `ConfigProvider.call` 里 put 该值 + `MemoryPrefs` 不用改）。不要漏 `ConfigProvider`，否则桌面进程读不到。
- `ContentResolver.call` 必须用宿主 **Application** 的 Context（`ActivityThread.currentActivityThread().getApplication()`）；
  用 system context 会被系统以 `Given calling package android does not match caller's uid` 拒绝。
  `ConfigStore.isAppContext` 同时检查 `packageName` 与 `opPackageName` 都不是 `"android"`。
- 总开关关闭时 hook 仍挂着但只读不改（等价原厂、即时生效）；「重启桌面进程」通过 `restart_request` 时间戳让
  桌面进程自己 `killProcess(myPid())`。设置页的 `SharedPreferences` group 必须是 `hypergesture`。

## 预设 / 参数模型

- 预设索引：`0 原厂 / 1 跟手 / 2 弹性 / 3 柔和 / 4 iOS 26 / 5 Liquid / 6 自定义`。
  `PRESET_VALUES` 每行 7 个值：`response_scale, damping_scale, damping_override, morph_stretch, blur_scale, morph_lag, spring_profile`。
- **响应倍率是速度倍率（越大越快）**：`Tuning.response = 原值 ÷ responseScale`，`Tuning.lagResponse` 同样除以它；
  `PRESET_VALUES` 里跟手/弹性/柔和为 1.40 / 1.18 / 0.80。beta.1 及以前是时间倍率，`Prefs.migrate()` 在
  `schema<2` 时把旧值取倒数并写入 `schema=2`（`SettingsActivity` 与 `ConfigProvider.call` 都会调用）。
- `spring_profile`：`0` 倍率模式（原厂/跟手/弹性/柔和/自定义）；`1` iOS 26；`2` Liquid。非 0 时 `Tuning.response/damping`
  查 `SpringProfiles.TABLE`（覆盖系统原值），倍率保持 1/1/0。
- 改弹簧倍率滑块 → 写 `K_SPRING_PROFILE=0` + 预设=自定义；改变形/模糊/拖尾滑块 → 只改预设=自定义（保留弹簧组）。
- 迁移规则：`preset==4 && spring_profile==0` 视为旧版「自定义」返回 `PRESET_CUSTOM`。不要删除这条，除非提升版本并写迁移。
- iOS 26 参数出处：`kev1nweng/NothingKit` 的 `docs/motion-research/01-ios26-spec.md`、
  `19-m7-ios27-calibration.md`、`FluidWindowHook.kt`（关闭：位置 0.8–0.86/0.45–0.55、尺寸 0.84/0.55、布局 1.1/0.425–0.375；
  打开：临界阻尼 0.30–0.34；genie 每行独立弹簧、图标侧先收窄）。Liquid 出处：同仓库 `03-spring-engine-math.md`
  （Liquid Glass：ζ 0.6–0.7 @ k≈250，速度弹簧 ζ 0.5 @ k=300）。
- 变形公式：拉伸包络 `p²(1−p)^2.6 / peak`（峰值 p≈0.435，两端值与斜率都为 0）；拉伸 `deform(w,h,r,s)`：
  长边 ×(1+0.26s)、短边 ×(1−0.12s)、圆角 ×(1+0.45s) 且 ≤ 短边一半。
- 流体拖尾：速度 45ms 指数平滑 → 每帧目标 `elong=clamp(|v|·0.000095·strength,0,0.38)·env`、
  `dy=clamp(−vy·0.022·strength,±0.13h)·env`、`dx=clamp(−vx·0.016·strength,±0.10w)·env`、
  `dw=−w·elong·0.42·dirY`、`dh=h·elong·(0.35+0.65·dirY)`、`dr=r·elong·0.85`；五项各由闭式弹簧跟随
  （`fluidResponse`：Liquid 0.13s、iOS26 0.18s、其余 0.20s÷倍率；`fluidDamping`：Liquid 0.62 其余 0.86）；
  `strength = morphLag×1.5`，`env = sin(πp)^0.8`（两端严格归零）。会话间隔 >180ms 或动画类型切换重置。
  只对图标飞行类动画生效（`OPEN_FROM_HOME / CLOSE_TO_HOME / CLOSE_TO_HOME_CENTER / CLOSE_TO_DRAG /
  CLOSE_FROM_FEED / OPEN_FROM_ELEMENT`）。
- genie 预览：`MorphPreviewView` 维护 9 行 × 5 根弹簧（位置/尺寸/圆角），每行 response × `Genie.rowFactor`
  （打开 m=0.231 作用于全部弹簧，关闭 m=0.45 只作用于水平中心/宽度与圆角、纵向保持窗口自身节奏），
  每帧 `Genie.fit()` 拟合成顶/底两行 + √u 混合，再按行采样绘制锥形圆角窗口。

## 品牌资源

- 桌面图标：`mipmap-anydpi-v26/ic_launcher*.xml` = 白底（`@color/ic_launcher_background` = `#FFFFFFFF`）+ 居中图形标
  （`drawable/ic_launcher_foreground.xml`，108dp 画布，高 54dp）；`mipmap-*dpi/ic_launcher*.png` 为传统兜底。
- 主页标题：透明底 `drawable/logo_wordmark.xml`，**不垫白色底板**；深色主题换用 `drawable/logo_wordmark_dark.xml`
  （Hyper 字标改白、品牌蓝提亮）。About 页标题旁是 `drawable/logo_graphic.xml`。
- 底栏图标：`drawable/ic_tab_home.xml`、`ic_tab_tune.xml`、`ic_tab_info.xml`（单色，代码里 setColorFilter）。
- 更换设计稿：覆盖 `brand/*.svg` → `python3 tools/svg2vd.py` → 需要时重跑 `tools/gen_legacy_icons.js` → 真机看图标。

## 真机调试流程（adb + root）

```bash
./apk/build.sh && adb install -r out/HyperGesture.apk
adb shell 'su -c "am force-stop com.miui.home"'; adb shell 'input keyevent KEYCODE_WAKEUP; input keyevent KEYCODE_HOME'
adb logcat -c; adb shell 'am start -n com.mws.hypergesture/.ui.SettingsActivity'; sleep 2
adb shell 'input swipe 600 2620 600 1100 280'     # 从 HyperGesture 图标上滑回桌面才触发变形 hook
adb logcat -d | grep -E "HyperGesture: (弹簧重调|模糊重调|变形拉伸|配置已读取)"
adb shell 'su -c "logcat -d -b crash -t 60" | grep FATAL
```

- 设置页 UI 坐标：`adb shell uiautomator dump /sdcard/w.xml && adb pull /sdcard/w.xml` 后按文本找 bounds。
  悬浮底栏三项：主页 / 调校 / 关于（底栏是浮层，滚动内容可能被它压住，定位 chip 前先滚够或确认 bounds 不在底栏区域）。
  预设药丸（主页）：两行 原厂/跟手/弹性/柔和、iOS 26/Liquid/自定义。
- 模块日志同时进 logcat（tag `HyperGesture`）与 `/data/adb/lspd/log/modules_*.log`。logcat 默认缓冲小，必要时
  `adb shell 'logcat -G 16M; logcat -c'`。`HLog.v` 在 LSPosed 模块日志里默认被过滤。
- LSPosed 数据库：`/data/adb/lspd/config/modules_config.db`，表 `modules` / `modules_state` / `scope`；
  本机没有 `sqlite3`，也没有可见的 `org.lsposed.manager` 包（管理器为寄生形式）。
- 设备上仍装着旧项目 HyperMotion 与 KSU 模块 `hypermotion_sf`（旧 HyperMotion 在 LSPosed 里已停用；
  重启前 `system_server` 可能残留旧进程日志）。
- 真机现象排查顺序：先看 `配置已读取` 的 `enabled/preset/profile`，再看 `弹簧重调/模糊重调/变形拉伸` 是否出现、
  `拦截体异常` 是否为 0；最后才怀疑 hook 目标变化。

## 版本与发布

- `apk/version.properties`：`version=1.0.0-beta.3`。`-beta.N`（N=1..8）→ versionCode = base+N；
  正式版 `x.y.z` → base+9（`tools/version.py`）。同版本 beta 永远小于正式版，可直接覆盖安装。
- 发布步骤：改 `version.properties` → 在 `CHANGELOG.md` 顶部加 `## [x.y.z] - YYYY-MM-DD` 小节 → 提交并
  `git push origin main`。CI 自动读取版本号：GitHub 上还没有 `v<version>` 的 Release 时自动补打标签并发布
  （`-beta.N` → pre-Release；`x.y.z` → 正式 Release）；同一版本重复推送只重建 artifact、不覆盖已有 Release。
  也可手动推 `v<version>` 标签（须与 `version.properties` 一致）触发发布。
- CI 签名：默认用仓库固定的调试密钥；仓库 Secrets 配置 `RELEASE_KEYSTORE_BASE64`（Base64 的 PKCS12/JKS）、
  `RELEASE_KEYSTORE_PASSWORD`、可选 `RELEASE_KEY_ALIAS` 时改用 `--release` 签名（`signing/release.jks` 临时写入，不入库）。

## 代码风格

- 纯 Java 11（`--release 11`），不引 AndroidX / Kotlin / 第三方依赖；只用 `android.jar` + 编译期 `libxposed-api-102.jar`。
- 注释与用户文案用中文，技术标识（类名、键名、AnimType）保留原文；不要提交 `out/`、`.workbuddy/`、`*.idsig`。
