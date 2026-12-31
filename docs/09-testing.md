# 09 测试和验证

规则：没有验证过的东西，不要说它完成了。

日常的测试必须快和轻量。重的测试只在公开发布之前做。

## 三个层次

| | 快速测试 | 按标准检查 | Extensive 测试 |
|---|---|---|---|
| 什么时候 | 每一次 commit 之前 | 一个较大的功能完成时 | 公开发布一个 release 之前 |
| 谁来做 | 实现者 | 没有写这些代码的人 | 实现者 |
| 命令 | `scripts/test-quick.sh [范围]` | 没有，按每一条验收标准检查 | `scripts/test-extensive.sh` |
| 内容 | 这次改动涉及的单元测试和 property test，加上核心测试 | 快速测试，加上规格里的验收标准、emulator 里的检查和截图 | 全部的单元测试、高迭代次数的 property test、instrumented 测试、lint、Python 工具的测试 |
| 时间目标 | 1 分钟以内。超过了就要精简。 | 尽量短 | 没有限制 |

### 快速测试的规则

- 只有 JVM 测试。不启动 emulator。不访问网络。
- `scripts/test-quick.sh` 接受一个可选的参数：这次改动的 package 或测试类。它运行这个范围的测试，加上核心测试。没有参数时只运行核心测试。
- 核心测试用一个 tag 标记（例如 `@Tag("core")`）。数量要少（目标：30 个以内）。它们覆盖：预报解析、图表几何、预警状态机、缓存有效期、版本比较。
- Property test 在快速测试里用很少的迭代次数（例如每个 property 50 次）。迭代次数从一个环境变量读取。
- 用 Gradle 的增量构建和缓存。只运行受影响的测试任务。
- 每个新功能都要有它自己的测试。但是测试要小：一个测试只验证一件事。不要为了数量写重复的测试。
- 如果快速测试超过 1 分钟：找出最慢的测试，把它移到 extensive 测试里，并在 commit message 里说明。

### Extensive 测试的规则

- 运行所有的测试，包括被移出快速测试的慢测试。
- Property test 用高的迭代次数（例如每个 property 1,000 次）。
- 包括 instrumented 测试（在 emulator 里）、lint、`tools/` 里 Python 脚本的测试。
- Instrumented 测试用 `scripts/test-instrumented.sh` 运行，不用 Gradle 的 `connected…` 任务。原因：那个任务不理会 `ANDROID_ADB_SERVER_PORT`，会去连电脑上默认的 adb server，并且一个测试都没运行也报告成功。脚本会核对运行的数量等于代码里 `@Test` 的数量。
- 包括一次用 secret 扫描工具对全部历史的扫描。
- 地名在两种 emulator 上都测：`vaw_aosp` 没有地名服务，`vaw_google` 有 Google 的（`PlaceNamesOnAndroidTest`，需要网络）。所有的情况（没有服务、关着、没网、太慢、回答是空的或错的）在 `SystemPlaceNamesTest` 和 `PlaceNamesTest` 里。快速测试只在改到地名时运行它们：`scripts/test-quick.sh location data.repo.PlaceNames data.local.Towns`。

### Property test

对纯函数用 property-based testing（例如 Kotest property）。至少包括：

- 图表几何：对任意的温度和概率输入，所有的坐标都在画布范围内；温度更高的点不会画得更低。小时标签之间总有空隙。
- 单位换算：换算过去再换算回来，得到原来的值（在浮点误差内）。
- 预警状态机：对任意的事件序列，同一条预警的"新提醒"最多只有一次，除非等级升高；把同一份数据连续输入两次，第二次没有任何动作。
- 气候统计：P10 ≤ 中位数 ≤ P90；结果和输入的顺序无关。
- 限流器：在任意的请求时间序列下，任何一分钟窗口内放行的请求数都不超过上限。
- 版本比较：满足全序关系（反对称、传递）。

## 环境

- 用官方 cmdline-tools 的 `sdkmanager` 和 `avdmanager` 管理 SDK 和 AVD。用 `scripts/start-emulator.sh` 启动 emulator，它会选空闲的端口。不用 Android CLI，因为它的安装脚本会修改 `~/.zshrc`。
- SDK、system image、AVD、Gradle 缓存都在项目文件夹的 `.toolchain/` 里。每个命令之前先 `source scripts/env.sh`。
- 需要 3 个 AVD：
  1. 最新稳定版 Android，带 Google APIs，屏幕尺寸接近现代的大屏手机。日常使用。
  2. 最新稳定版 Android，**不带** Google APIs（纯 AOSP image）。用来验证没有 Google Play Services 时 APP 正常工作。它近似 GrapheneOS 的情况。
  3. API 34（`vaw_api34`），用来验证 `minSdk`，并检查返回手势和离开 APP。Android 14 和 15 要用 manifest 里的一个开关才会告诉 APP 手指在哪里。
- 只启动和停止你自己创建的 AVD。不要碰这台电脑上其他的 emulator 和进程。
- 所有命令都在当前项目文件夹里运行。

## 看界面的方法

1. 安装并启动 APP：`./gradlew assembleDebug`，然后 `adb -s emulator-<端口> install -r app/build/outputs/apk/debug/app-debug.apk` 和 `adb -s emulator-<端口> shell am start`。`install…` 开头的 Gradle 任务被禁止，因为它们会装到所有连接的设备上。
2. 截图：`adb exec-out screencap -p > screenshots/<name>.png`。然后打开这张图片检查。
3. 截图保存在 `screenshots/` 目录里（这个目录在 `.gitignore` 里）。
4. 切换深色和浅色：`adb shell cmd uimode night yes|no`。
5. 切换语言：用 APP 里的设置，或 per-app locale 的 adb 命令。
6. 字体缩放：`adb shell settings put system font_scale 1.3`。测完改回 1.0。
7. 飞行模式和断网：用 adb 或 emulator 的控制命令。
8. 模拟位置：`adb emu geo fix <经度> <纬度>`。用著名的公共地点的坐标。

如果有多个 emulator 在运行，每个 adb 命令都用 `-s <serial>` 指定你自己的那一个。

## Widget 的验证

在 launcher 上添加 widget 很难用命令行自动完成。所以用这些方法：

1. **Widget Gallery（debug 版专用的页面）**：它把每个 widget 的每个款式、深色和浅色，都渲染出来显示。实现方法：把 widget 的 `RemoteViews` 直接 apply 到 APP 内的一个 View 里。上面可以选天气。对这个页面截图，和 `04-widgets.md` 比较。
2. **在电脑上画出真实的 widget**：Robolectric 的 native graphics 用真实的字体和 Canvas。`WidgetViewsTest` 检查截断和碰撞，`WidgetContrastTest` 检查真实像素的对比度，`WidgetPreviewImages` 存成图片。
3. 至少一次在 emulator 的 launcher 上真实地添加 4×3 的 widget（用 `requestPinAppWidget` 弹出系统的添加窗口，再用 adb 点击），确认真实环境里的样子，并截图。如果做不到，把它加进 `docs/device-checklist.md`。

## 必须有的测试

单元测试（纯 JVM）：

- 每个数据源的解析器：用保存的真实响应（fixture，去掉了请求头和 token 样子的字段）。包括空数据、缺字段、异常值。
- 图表的几何函数，APP 和 widget 各一个（见 `04-widgets.md`）。
- 降雨句子的生成：覆盖现在正在下、马上要下、断断续续、不下。中文和英文。
- 气候统计函数（见 `07-climate.md`）。
- 预警状态机和地点匹配（见 `06-notifications.md`）。
- 单位换算。缓存的有效期逻辑。限流器。版本比较。

Instrumented 测试（在 emulator 里，只属于 extensive 测试）：

- Room 的 DAO 和 migration。
- Worker：用 WorkManager 的测试工具，验证刷新 worker 和预警 worker 的完整流程（网络用 mock server）。
- 主界面的一个 Compose UI 测试：有缓存时启动，能看到温度和图表。

长时间运行的验证（widget 刷新、预警检查的间隔）：不要真的等很多个小时。在 debug build 里提供一个开关，把周期缩短，或者用 WorkManager 的测试驱动器推进时间。

## 性能和手感

- 滚动主界面的同时收集帧数据：`adb shell dumpsys gfxinfo <package> reset`，操作，然后 `adb shell dumpsys gfxinfo <package>`。记录 jank 的比例。
  - `scripts/measure-scrolling.sh` 做这件事。它前后各测一次 Android 自己的设置 APP 作为对照。对照也超过限制时，没有结论。
  - 它只算连续的帧。天气页的天空在没有人碰屏幕时也每秒画约 30 次，emulator 把这些单独的帧都叫作"迟到"，但是没有人看得出来。每次滑动最开始的 6 帧也不算迟到，因为 emulator 自己画一帧就要 13 ms 以上。这两条对设置 APP 也一样。
  - 两条限制：迟到的帧少于 5%；90% 的帧里，APP 自己的工作少于 8.3 ms（120 Hz 的屏幕上一帧的时间）。
- Emulator 的性能数字只是参考。真机上要测的项目写进 `docs/device-checklist.md`。
- 生成 Baseline Profile，并确认它被打包进 release build。

## CI

- 仓库是 public 的，所以标准 runner 上的 GitHub Actions 是免费的。
- `ci.yml`：在 push 和 pull request 时运行 lint 和全部的 JVM 测试。库下载失败时，它等一下再试，最多 3 次；测试失败时不重试。只在一个版本准备好时才 push，所以它运行的次数很少。
- `release.yml`：见 `11-release-update.md`。
- 不在 CI 里运行 emulator 测试。

## `docs/device-checklist.md`（在真机上检查）

这个文件至少包括：

- 在手机厂商自己的 launcher 上添加每个款式的 widget，看尺寸和圆角是否正确。
- 把 APP 加入电池优化白名单之前和之后，各观察一段时间："最近 10 次 widget 刷新"和"推送诊断"里的间隔是否正常。
- 锁屏一个晚上之后，早上的 widget 数据是否是新的。
- 一天的耗电：在系统的电池页面里，这个 APP 的占比。
- 点击"发送测试预警"，确认声音、振动、锁屏显示、点击跳转。
- 用真实的 Météo-France API key 测试"测试连接"和一次真实的预警检查。这一步是可选的，没有 key 时预警也能用。
- 主界面滚动、切换地点、地球仪旋转是否流畅。
- 拒绝后台定位权限时，widget 是否仍然正常。
- 在 GrapheneOS 上：定位、widget 刷新、notification、APP 内更新是否都正常。
