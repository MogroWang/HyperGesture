# HyperGesture

面向 **HyperOS 3（Android 16）** 的 LSPosed 模块（**libxposed API 102**），用来调整系统手势动画：
弹簧手感、窗口/图标的液态变形拉伸、手势期间背景模糊倍率。所有参数都能在自带设置页里开关和调节，
写入后在桌面进程后台线程里约 0.7 秒刷新一次，下一次手势动画立即生效。

运行环境：HyperOS 3（`com.miui.home` RELEASE-7.50.06.2581，Android 16 / API 36），
KernelSU / Sukisu 或 Magisk，LSPosed（或 Vector）支持 libxposed API 102。
本仓库在小米 14（`houji`，OS3.0.302.0，Sukisu + LSPosed 2.2.2）上部署与验证。

---

## 它改了什么（三组 hook）

HyperOS 3 的上滑回桌面动画由系统桌面 `com.miui.home` 驱动：`RectFSpringAnim` 用一组弹簧
逐帧求值窗口的 `centerX / centerY / Width / Height / Ratio / Radius / RadiusRatio / Alpha`，
`LocalWindowAnimImplementor` 把它写进窗口事务，`RecentBlurViewElement` 驱动背景模糊，
`FloatingIconView2` 画图标与窗口之间的变形。模块只对准这些参数入口，不改 UI 结构、不反射私有字段：

| 组 | 目标（`com.miui.home`） | 改写内容 | 对应设置 |
|---|---|---|---|
| 弹簧参数 | `SpringParamsProvider$Companion#generateSpringBundlesByAnimType(AnimType, RectF, RectF)`，返回 `SpringParam[]` | 对每个属性按 `response × 响应倍率`、`damping × 阻尼倍率`（或阻尼覆盖值）重建 `SpringParam`，`impulse` 保持 0 | 响应倍率、阻尼倍率、阻尼覆盖、风格预设、生效范围 |
| 手势背景模糊 | `RecentBlurParams$Companion` 各状态方法（`getAppStateParams` / `getAppMoveStateParams` / `getHomeStateParams` / `getRecentStateParams` 等 8 个） | 返回的 `RecentBlurParams` 里 `blurRadius × 模糊倍率`（钳到 0–360 px） | 背景模糊 |
| 图标变形拉伸 | `FloatingIconView2#update(RectF, RectF, float, float, float, boolean×4, float)`（10 参重载） | 飞行进度 `p` 中段按钟形曲线 `4p(1-p)` 放大变形：沿长边拉长 `×(1+0.38s)`、短边收窄 `×(1−0.20s)`，圆角放大 `×(1+0.80s)` 并封顶在短边一半；位置中心不变，落位自动回到原位 | 变形拉伸 |

说明：

- `SpringParamsProvider` 同时被本地弹簧路径 `RectFSpringAnim` 与合成器弹簧路径 `SfWindowAnimImplementor`
  使用，所以支持 SF 动画的机型同样能吃到弹簧调校（本机 `SfAnim is enabled: false`，走本地路径）。
- 所有改写只在 **总开关打开** + **对应参数不是原厂值** + **动画类型在「生效范围」内** 时发生；
  任何异常都退回 `chain.proceed()` 的原厂结果。拦截体自身的异常计数与最后结果走 LSPosed 模块日志。
- 返回数组必须是 `SpringParam[]`（不是 `Object[]`）：libxposed 会校验 hook 回调返回值的声明类型，
  类型不符会抛 `ClassCastException: Return value's type from hook callback does not match the hooked method`。
  代码用 `Array.newInstance(paramClass, len)` 构建，避免把桌面带崩。

## 配置怎么传到桌面进程

libxposed 的 `getRemotePreferences(group)` 在本机 LSPosed 2.2.2 上读到的始终是默认值（实测 hook 命中时
`preset` 仍为 0，设置页写入的参数到不了桌面），所以模块改用自己 APK 里的**只读 ContentProvider**：

```
设置页（com.mws.hypergesture 进程，SharedPreferences "hypergesture")
        │ 同一进程、同一份 SharedPreferences
        ▼
ConfigProvider  content://com.mws.hypergesture.config  call("get") → Bundle（只读，无写入口）
        │ 桌面进程内 ConfigStore 后台线程每 0.7 s 读一次
        ▼
不可变 Prefs 快照（volatile）── hook 只做一次 volatile 读，不在动画热路径上跨进程调用
```

- 总开关关闭时 hook 照常挂着但只读不改，效果与原厂一致，**切换即时生效，无需重启**。
- 设置页「重启桌面进程」在 SharedPreferences 里写 `restart_request` 时间戳；桌面进程的 `ConfigStore`
  轮询线程看到比本进程装入时刻新的请求就 `killProcess(myPid())`，系统把桌面拉回来并重新装入模块。
  修改 APK 或 LSPosed 作用域之后用它让新版本生效。

## 设置页（Material 3 Expressive / m3e）

纯 Android View 手写的一套 M3E 小组件（`ui/M3.java`）：Monet 动态取色 + 深浅色、32dp 大圆角卡片、
药丸分段按钮、弹簧驱动的药丸开关（拇指用与本项目相同的 `core/Spring` 闭式弹簧方程）、粗轨道滑块 +
读数药丸、药丸按钮。

- **总开关**：启用手势调校。
- **变形预览**：一个可按住上下拖的 Canvas 预览（`ui/MorphPreviewView.java`）。位置、尺寸、圆角各用一根
  闭式求值弹簧，参数经 `core/Tuning` 换算（与 hook 同一公式），飞行中段同样套用 `Tuning.stretch` 的
  拉伸公式；松手后按速度决定回桌面/展开，闲置 2.6 秒后自动循环演示。
- **风格预设**（`Prefs.PRESET_VALUES`）：

  | 预设 | 响应倍率 | 阻尼倍率 | 阻尼覆盖 | 变形拉伸 | 模糊倍率 | 说明 |
  |---|---|---|---|---|---|---|
  | 原厂 | 1.00 | 1.00 | 0（不覆盖） | 0% | 1.00 | 全部透传，用作对照 |
  | 跟手 | 0.72 | 1.05 | 0 | 0% | 1.00 | 弹簧更快收敛、略增阻尼，落位干脆 |
  | 弹性 | 0.85 | 1.00 | 0.72 | 30% | 1.10 | 欠阻尼，位置/尺寸/圆角落位过冲回弹 + 30% 液态拉伸 |
  | 柔和 | 1.25 | 1.00 | 0 | 15% | 1.20 | 响应放慢，过渡更缓 |
  | 自定义 | — | — | — | — | — | 动任何滑块自动切到此档 |

- **弹簧手感**：响应倍率 0.40–1.80×、阻尼倍率 0.50–1.60×、阻尼覆盖 0.00–1.20（0 = 不覆盖；&lt;1 过冲）。
- **变形与模糊**：变形拉伸 0–100%、背景模糊 0–2.00×（0 关闭手势模糊）。
- **生效范围**：回到桌面 / 打开应用 / 拖拽与打断（按 `RectFSpringAnim.AnimType` 名称分组）。
- **操作**：重启桌面进程、恢复原厂参数。
- **关于与诊断**：版本、作用域、日志标签、配置通道说明。

## 目录

```
HyperGesture/
├── apk/
│   ├── build.sh                     aapt2 / javac / d8 / zipalign / apksigner 一键构建
│   ├── version.properties           version=1.0.0-beta.1
│   ├── keys/                        固定调试签名（指纹 1e3a6df5…dba6）
│   ├── libs/libxposed-api-102.jar   编译期 API 102
│   └── src/
│       ├── AndroidManifest.xml      Activity + 只读 ConfigProvider
│       ├── res/                     strings / styles / ic_launcher
│       ├── resources/META-INF/xposed/
│       │   ├── module.prop          minApiVersion=102 targetApiVersion=102 staticScope=true
│       │   ├── java_init.list       com.mws.hypergesture.xposed.Module
│       │   └── scope.list           com.miui.home
│       └── java/com/mws/hypergesture/
│           ├── core/Spring.java     闭式求值阻尼弹簧（临界/欠/过阻尼）
│           ├── core/Tuning.java     设置 → 实际动画参数的换算公式（hook 与预览共用）
│           ├── rt/Prefs.java        键名、默认值、预设、派生判断、诊断描述
│           ├── rt/ConfigProvider.java / MemoryPrefs.java / ConfigStore.java  只读配置通道与快照
│           ├── rt/HLog.java         同时写 logcat 与 LSPosed 模块日志（标签 HyperGesture）
│           ├── xposed/Module.java   API 102 入口：只注入 com.miui.home（含 :recents）
│           ├── xposed/Hooks.java    装 hook 的统一包装（失败只记一笔不抛）
│           ├── xposed/LauncherHooks.java  三组 hook
│           └── ui/M3.java / MorphPreviewView.java / SettingsActivity.java
├── tools/version.py                 版本号 → versionCode
├── out/HyperGesture.apk             构建产物
└── docs/VERIFICATION.md             本机部署与验证记录
```

## 构建

只依赖 Android SDK（build-tools 36 的 `aapt2`、`d8`、`zipalign`、`apksigner`）与 JDK 11+，不需要 Gradle：

```bash
./apk/build.sh                 # 调试签名（固定密钥，可覆盖安装）
./apk/build.sh --release       # 需要 signing/release.jks
adb install -r out/HyperGesture.apk
```

## 安装与启用

1. `adb install -r out/HyperGesture.apk`（或直接把 APK 拷到手机安装）。
2. LSPosed / Vector 管理器里启用 **HyperGesture**，作用域只勾选 **系统桌面（`com.miui.home`）**。
   安装后 LSPosed 会弹「Xposed 模块尚未激活」通知，点其中的「激活模块」即可登记并勾选作用域。
3. 重启桌面进程：点设置页「重启桌面进程」或 `su -c 'am force-stop com.miui.home'` 后按 Home 键。
4. 打开 HyperGesture，选一个预设（例如「弹性」），直接回到桌面做一次上滑手势即可看到效果。
   改动 0.7 秒内被桌面进程读到，不需要重启。

## 验证（本机实测摘要）

完整记录见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。

- 模块装入：`com.miui.home：hook 成功 10，跳过 0，拦截体异常 0，生效 hook 组 3`（1 个弹簧 + 8 个模糊 + 1 个变形）。
- 预设「弹性」下日志：
  - `弹簧重调[com.miui.home] OPEN_FROM_HOME：centerX ζ 1.100→0.720 r 0.300→0.255; …`
  - `弹簧重调[com.miui.home] CLOSE_TO_DRAG：… ζ 0.860→0.720 r 0.150→0.128; …`
  - `模糊重调[com.miui.home] getAppStateParams：120.000 → 132.000`、`getAppMoveStateParams：114.458 → 125.904`
  - `变形拉伸[com.miui.home] 进度 0.03 强度 0.04 高度 959.115→972.566 圆角 59.046→60.790`
- 预设「跟手」只改弹簧（`ζ 0.860→0.903 r 0.150→0.108`），模糊与变形显示 `未改写`。
- 总开关关闭后写入 `enabled=false`，桌面进程 0.7 秒内读到，三组 hook 全部 `未改写`。
- 拖动「变形拉伸」滑块到 70%：`morph_stretch=0.7`、预设自动变「自定义」，日志 `配置已读取 … stretch=0.7`。
- 整个调试过程中桌面进程 pid 稳定，无新的 `FATAL EXCEPTION`。

## 排查

- 看日志：`adb logcat -s HyperGesture:*`，或 LSPosed 管理器里的模块日志（标签 `HyperGesture`）。
- 没有出现 `模块已装入进程 com.miui.home`：模块未启用、作用域未勾选 `com.miui.home`，或桌面进程还没重启。
- 有 `已挂 …` 但没有 `弹簧重调` / `变形拉伸`：检查总开关、预设是否为「原厂」、对应参数是否为原厂值、
  动画类型是否被「生效范围」过滤；verbose 级别日志会写 `未改写` 及当时读到的全部参数。
- 出现 `ClassCastException: Return value's type from hook callback does not match the hooked method`：
  hook 返回数组类型与声明不符（见上文 `SpringParam[]` 说明），换回本仓库的 `Array.newInstance` 写法。
- 手势没变化且日志里连 `未改写` 都没有：桌面进程没加载模块（`hook 成功 0` 或 `已挂` 全缺），
  确认 LSPosed 版本支持 API 102 并重启桌面进程。

## 限制

- 只适配 HyperOS 3 的桌面进程实现（`com.miui.home` RELEASE-7.50.x 实测）；其它固件类名/方法签名若有变化，
  缺少的 hook 会被跳过并记日志（`跳过 …：成员不存在`），不影响系统稳定性。
- 变形拉伸只改 `FloatingIconView2` 在本地弹簧路径上的飞行图标矩形与圆角，不修改合成器着色器；
  若后续机型走 SF 动画路径，弹簧与模糊调校仍生效，拉伸 hook 可能不再被调用。
- 配置通道 `ConfigProvider` 导出但只读，返回的是非敏感调校参数。
