# 02 架构

## 技术栈

具体的版本在 `gradle/libs.versions.toml`。

- 语言：Kotlin，coroutines，Flow。
- UI：Jetpack Compose，Material 3（如果 Material 3 Expressive 已稳定，就使用它的 motion 和组件）。
- 导航：Navigation 3。页面自己的滑动见 `05-design.md`。
- Widget：纯 `RemoteViews`，不用 Glance（实测：准备一次 4×3 的 widget，Glance 要 217–576 ms，RemoteViews 要 3 ms）。时间和日期用 `TextClock`。
- 后台任务：WorkManager。唯一的例外是预警在固定时间的检查，见 `06-notifications.md`。
- 本地数据库：Room。
- 设置存储：DataStore。
- 网络：OkHttp + kotlinx.serialization。不用 Retrofit（每个请求都经过限流器，并且要保存原始的 JSON，它帮不上忙）。
- 依赖注入：Hilt。
- 图表：自己用 Compose `Canvas` 画（APP 内）和 `android.graphics.Canvas` 画成 Bitmap（widget）。两处共用同一套数据模型和几何计算代码。
- 地球仪：AGSL `RuntimeShader`。

## 模块结构

开始时用单一的 `app` module，按 package 分层。不要过早拆 module。

```
app/src/main/java/<package>/
  core/        通用工具、单位换算、时间、Result 类型
  data/
    remote/    每个数据源一个 package（openmeteo、vigilance、globe…）
    local/     Room entities、DAO、DataStore
    repo/      Repository：UI 和 worker 唯一的数据入口
  domain/      纯 Kotlin 的模型和计算（气候统计、降雨句子、预警去重）
  work/        WorkManager workers 和调度
  widget/      RemoteViews widgets、天空和小时的图
  notify/      notification channels 和发送逻辑
  ui/
    theme/     颜色、字体、形状、motion（颜色的数值只在 res/values/theme_tokens.xml，Compose 和 widget 共用）
    components/ 通用组件（图表、卡片、skeleton）
    weather/   主界面
    places/    地点管理和搜索
    climate/   出行气候
    globe/     地球仪
    settings/  设置
tools/globe/   生成地球贴图的 Python 脚本
.github/workflows/  release workflow（贴图 workflow 见 08-globe.md 的"托管"）
```

## 数据流（最重要的规则）

**UI 和 widget 只读本地数据库。它们从不直接等待网络。**

```
数据源 API → remote → Repository → Room → Flow → UI / Widget
                         ↑
                    WorkManager / 用户下拉刷新
```

- 打开 APP 时：立即显示数据库里的旧数据，同时在后台刷新。这叫 stale-while-revalidate。
- 刷新成功：写入数据库，Flow 自动更新界面。
- 刷新失败：保留旧数据，界面显示"更新于 13:05"，不显示错误弹窗。只有完全没有数据时才显示错误页。
- 断网时 APP 和 widget 仍然可用。

## 当前实况的来源

"现在的温度"有两种来源，Repository 按顺序选择：

1. 真实气象站的观测（只在法国，来自 Météo-France 的观测 API，见 `03-data-sources.md` 的 2.2）。条件：用户填了 API key，并且最近的气象站在 15 km 以内，并且观测不超过 30 分钟。
2. Open-Meteo 的 `current`（模型值）。任何地点都可用。这是默认和 fallback。

界面上要标明来源：用气象站时显示气象站的名称和距离。Widget 用同一个值，但是不显示来源。

## 缓存设计

每类数据有自己的表和有效期。

| 数据 | 表 | 有效期 | 说明 |
|---|---|---|---|
| 预报（current、hourly、daily、15 分钟） | `forecast` | 1 小时 | 每个地点一行原始 JSON 加解析后的列。超过有效期仍然可以显示。 |
| 历史日数据 | `history_daily` | 永久 | 主键：地点网格 ID + 日期。历史不会变，只下载一次。 |
| 气候统计结果 | `climate_stats` | 永久 | 从 `history_daily` 计算，主键：地点 + 月份 + 年数。 |
| 季节预报 | `seasonal` | 24 小时 | |
| 气象站观测 | `observations` | 10 分钟 | 只保留每个地点最近的一条。气象站的列表缓存 7 天。 |
| 预警 | `alerts` | 按源的过期时间 | 见 `06-notifications.md`。 |
| 推送日志 | `alert_log`、`alert_detections` | 保留 90 天 | 用于测量推送延迟，和"历史预警"页。结束的预警（`alerts`）也保留 90 天，所以列表里的都能打开。 |
| 地球贴图 | 文件缓存 + `globe_manifest` | 到可能有下一次预报时，见 `08-globe.md` | PNG 存在 cache 目录，总量上限 100 MB，按最近使用清理。有新的预报时，删掉时间条上不再用到的图片。 |
| 地点搜索结果 | `geocode_cache` | 30 天 | |
| 地点 | `places` | 永久 | 当前位置是一个特殊的 place。 |

规则：

- 地点网格 ID：把坐标四舍五入到 2 位小数。相近的坐标共用缓存。
- 历史数据按年分块请求。已经有的年份不重复请求。
- 所有时间存 UTC 的 epoch 秒，另存该地点的时区 ID。显示时再转换。
- Room schema 要导出，并写 migration。不允许用破坏性迁移。
- 每个 Repository 方法都返回 `Flow<T>`（读）或 `suspend`（刷新）。

## 请求限额保护

- 所有对 Open-Meteo 的请求经过同一个限流器：**一次只发一个请求**（同时发多个会得到 429），每分钟最多 30 次，每天最多 2,000 次。这远低于官方限额，目的是保证永远不会被封。
- 地球仪的来源是给大量下载用的，所以每个来源同时最多 5 个请求，见 `api-notes.md`。同一张图片同时有两处要时，只请求一次（`core/OnlyOnce.kt`）。
- 同一个 URL 在 1 分钟内不重复请求。
- 失败后用指数退避重试，最多 3 次。HTTP 429 时停止 15 分钟。

## 定位

- 权限：`ACCESS_COARSE_LOCATION`。后台刷新另需 `ACCESS_BACKGROUND_LOCATION`。按官方流程分两步申请，并先显示说明页。
- APP 不能依赖 Google Play Services。它必须在标准 Android 和 GrapheneOS 上都能定位。
- 定位用一个接口 `LocationSource`，只有一个实现：系统的 `LocationManager`。不打包 Google 的定位库，所以没有 Google Play Services 时也一样能用。
- 按这个顺序取位置：fused → network → gps（粗略）→ 上次的位置 → 收藏的地点。每一步都有超时，没有的 provider 直接跳过。
- 后台刷新时先取 last known location。只有当它超过 2 小时，才请求一次新定位。
- 新位置和旧位置的距离小于 2 km 时，不改变"当前位置"，继续用旧的缓存。
- 用户拒绝后台定位时：widget 用 APP 上次在前台取得的位置。功能不能坏。
- 只申请粗略定位。gps provider 只在 fused 和 network 都没有结果时使用（GrapheneOS 的默认设置就是这样）。天气网格最小是 1.5 km，高精度没有意义。

## 国际化

- 所有界面文字在 `values/strings.xml`（英文，默认）和 `values-zh/strings.xml`（中文）。
- 用 per-app language API 实现 APP 内切换语言。
- 日期、数字、单位用 locale 感知的格式化。不要手写"月"和"日"的拼接。
- Widget 的日期格式也要跟随语言。

## 性能要求

- 冷启动到显示缓存数据：目标小于 500 ms。
- 列表滚动和页面切换不掉帧。用 `adb shell dumpsys gfxinfo` 验证，见 `09-testing.md`。
- 生成 Baseline Profile。
- Compose 里的数据类要稳定（immutable）。`LazyColumn` 的 item 要有 key。
