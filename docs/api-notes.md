# API 和版本的核实笔记

核实日期：2026-12-23。这里只放写代码需要的事实。

## 版本（来自 Maven metadata 和官方下载页）

| 项目 | 版本 |
|---|---|
| Android Gradle Plugin / Gradle | 9.5.3 / 9.9.4（和 KSP、Hilt、Room 一起 build 通过，不需要退到 9.8.1） |
| Kotlin / KSP | 2.5.0 / 2.3.16 |
| JDK | Temurin 21.0.13.1（只在 `.toolchain/`） |
| compileSdk / targetSdk / minSdk | 37.2 / 37 / 34 |
| Compose BOM / Material 3 | 2026.12.00 / 1.5.0 |
| Navigation 3 | 1.2.2 |
| WorkManager / DataStore | 2.12.0 / 1.3.0 |
| Room | 3.0.3（Room 2 只做维护） |
| Lifecycle / Activity | 2.11.1 / 1.13.1 |
| Hilt / androidx.hilt | 2.61 / 1.4.0。Hilt 2.61 自带的 `kotlin-metadata-jvm` 只支持到 Kotlin 2.4，所以在 `app/build.gradle.kts` 里强制用 2.5.0 |
| OkHttp | 5.5.1 |
| kotlinx.serialization / coroutines | 1.13.0 / 1.11.0 |
| Kotest property / JUnit / Robolectric | 6.3.0 / 6.1.3（仅 JVM；instrumented 用 JUnit 4） / 4.18.1 |
| Benchmark、Baseline Profile | 1.5.0 |

- AGP 9 自带 Kotlin 支持，不要 apply `org.jetbrains.kotlin.android`。
- 用系统的 `LocaleManager` 切换语言，不需要 AppCompat。
- Android 只把 APP 的新语言告诉正在运行的进程的窗口（Android 13 和 17 实测）。系统在后台结束了 APP，然后用户在系统设置里换了语言：APP 的窗口回来时还是旧的语言。
  `dumpsys activity activities` 里这个窗口的 `RequestedOverrideConfiguration` 也还是旧的。APP 再设置一次相同的语言，系统就会告诉这个窗口，窗口不会重新打开。见 `core/WindowLanguage.kt`。
- **换语言之后，`Resources` 还是同一个对象**，只有里面的内容变了（APP 自己处理语言，Activity 不重新创建）。所以 Compose 里用 `remember(resources)` 保存的文字，和在 `semantics { }` 里用 `resources.getString` 取的文字，都留在旧的语言。要在 composition 里用 `stringResource` 取文字，或者把语言也作为 key。测试里用 `ui/LanguageChange.kt` 的 `assertFollowsLanguage` 检查一个页面。

## Open-Meteo（实测，坐标用埃菲尔铁塔）

| 用途 | Endpoint | 结果 |
|---|---|---|
| 预报 | `https://api.open-meteo.com/v1/forecast` | 约 20 KB，0.4 秒 |
| Widget 刷新 | 同上，`forecast_hours=24`，`forecast_days=7`，`past_days=1`（日落可以在午夜之后），`forecast_minutely_15=36` | 约 2.9 KB |
| 历史 | `https://archive-api.open-meteo.com/v1/archive` | 一整年 232 KB（含每小时积雪），0.6–4.9 秒 |
| 历史预报 | `https://historical-forecast-api.open-meteo.com/v1/forecast` | 一整年 147 秒，不用 |
| 季节预报 | `https://seasonal-api.open-meteo.com/v1/seasonal` | `weekly=temperature_2m_anomaly,precipitation_anomaly`，前 6 周有值 |
| 地点搜索 | `https://geocoding-api.open-meteo.com/v1/search` | `language=zh` 返回中文名、国家和省 |

- `current`：`temperature_2m, apparent_temperature, weather_code, is_day, wind_speed_10m, wind_direction_10m, wind_gusts_10m, relative_humidity_2m, precipitation, pressure_msl`。
- `hourly`：`temperature_2m, precipitation_probability, precipitation, weather_code, visibility`。`minutely_15`：`precipitation`。
- `daily`：`temperature_2m_max, temperature_2m_min, weather_code, precipitation_probability_max, precipitation_sum, sunrise, sunset, uv_index_max`。第 16 天有时除了日出日落都是 null，有时完整（2026-12-23 同一天两种都见过）。
- `past_days=1`：`hourly` 和 `daily` 从昨天开始，`minutely_15` 仍然从现在开始。用来和昨天比较。
- 历史 `daily`：`temperature_2m_max, temperature_2m_min, temperature_2m_mean, precipitation_sum, snowfall_sum, wind_gusts_10m_max, sunshine_duration, daylight_duration`。积雪：`hourly=snow_depth`，自己取每日最大值。
- 用 `timeformat=unixtime`：所有时间是 UTC 秒。`daily.time` 是当地的午夜，按 `utc_offset_seconds`（整个响应只有一个值）换算成日期。
- 极夜（实测，Longyearbyen）：`sunrise` 等于 `sunset`，都是午夜。极昼：两者相差整整 24 小时。
- 季节预报（ECMWF EC46，实测）：`weekly.time` 是星期一，从本周开始，共 27 个，只有前 6 个有值。降水的差值是整周的毫米数。来源每天计算一次，网格 36 公里，没有做 bias correction。
- **季节预报的一周是 UTC 的星期一 00:00 到下一个星期一 00:00**（2026-12-24 实测，文档没有写）。证据一：`timezone=GMT` 和 `timezone=auto` 的数字完全相同，只有日期不同（旧金山是 12-21 和 12-20）。证据二：11 个地点、22 周，每周的温度和每日温度的平均值比较，从星期一开始数时差 0.18 度，早一天差 0.70 度，晚一天差 0.39 度。UTC 以西的地方，来源写的日期是前一天的星期日。APP 把它改成星期一。
- `fixtures/openmeteo/seasonal.json` 是 2026-12-23 的真实回答，坐标是埃菲尔铁塔，参数和 APP 的请求相同。
- Open-Meteo 要求在显示数据的地方旁边放一个链接：`Weather data by Open-Meteo.com`（`https://open-meteo.com/en/licence`）。
- 降水量和降水概率都属于**前一段时间**（官方文档：preceding hour，preceding 15 minutes）：`14:00` 的值是 13:00 到 14:00 的雨。APP 在解析时改成"从这一刻开始的一小时"，所以 APP 里 13:00 的柱子等于 API 里 14:00 的值。温度和天气代码是那一刻的值，不移动。
- 并发的请求返回 429，正文是 "Too many concurrent requests"。

## 历史数据（实测，出行气候用）

- 一个地点的一整年，8 个每日变量加每小时积雪，`timeformat=unixtime`：162 KB。数据源按天数和变量数计数，一整年约等于 26 次请求。两周以内只算 1 次。
- 不指定 model 时，数据源自己选：2017 年以后主要是 ECMWF IFS（9 km），缺少的变量来自 ERA5 和 ERA5-Land。
- archive API 可能还没有最近几天的值。预报 API 加 `past_days` 有，结构完全相同。
- 每日的降雪单位是 cm，每小时的积雪单位是 m。冰川上的积雪值没有意义（几十米）。
- **日期和夏令时**：一个响应只有一个 `utc_offset_seconds`。它是**请求那一刻**的时差，不是那一天的时差。两天之间总是 86,400 秒，夏令时开始和结束的那天也一样。
  - 正确的日期：`floor((time + utc_offset_seconds) / 86400)`。
  - 不能用地点的时区换算：夏天请求时，冬天的每一天都会变成前一天。
  - 核对方法：同一个请求再发一次，让数据源自己写日期（ISO 格式），然后比较每一天的日期和值。
  - 埃菲尔铁塔，2025 年全年，冬天请求：365 天全部相同，两次时钟改变都在里面。
  - Longyearbyen，2024-02-28 到 04-01，冬天请求：34 天全部相同，包括 2 月 29 日和夏令时开始的那天（fixture `history_spring.json`）。
  - 奥克兰，2025-04-01 到 04-10，夏天请求：10 天全部相同，夏令时在 4 月 6 日结束（fixture `history_autumn.json`）。
- `history_recent.json`：预报 API 的真实响应，雷克雅未克，`past_days=5`。
- 许可：Copernicus 的许可（<https://apps.ecmwf.int/datasets/licences/copernicus/>，5.1.2 和 5.1.3）对改动过的数据要求写 "Contains modified Copernicus Climate Change Service information [Year]"，并且声明 European Commission 和 ECMWF 不负责。APP 显示的是算出来的统计，所以用这一句。完整的文字在 `NOTICE`，"关于"页也必须显示。

### 一个月的统计，手工计算

- 雷克雅未克，1 月，2023 到 2025 年。选它的原因：有雨、雪、大风和很短的白昼，每个数字都能检查。
- 原始数据：3 个真实响应，保存为 `history_january_2023.json`、`…_2024.json`、`…_2025.json`。
- 用一段单独的 Python（NumPy）计算，没有用 APP 的代码：
  1. 按上面的公式得到日期。3 年一共 93 天。
  2. 温度：93 个值，`numpy.quantile` 取 0.1、0.5、0.9（线性插值）。
  3. 天数：每年数一次，再取 3 年的平均。降水 ≥ 1 mm，降雪 > 0，阵风 ≥ 50 和 ≥ 75 km/h。
  4. 降水量：每年的总和，再取平均。
  5. 积雪：每天取 24 个小时的最大值，再取 93 天的中位数和最大值。
  6. 白昼：1 日和 31 日，3 年的平均。日照：93 天的平均。

| 项目 | 手工计算的结果 |
|---|---|
| 最高温 P10、中位数、P90 | −4.8°、1.8°、6.98° |
| 最低温 P10、中位数、P90 | −11.54°、−3.4°、2.7° |
| 降水 ≥ 1 mm 的天数 | 14、21、18，平均 17.67 |
| 降水量 | 141.3、145.0、209.2 mm，平均 165.2 mm |
| 降雪的天数 | 19、17、17，平均 17.67 |
| 积雪中位数和最大值 | 13 cm、32 cm |
| 阵风 ≥ 50 km/h 的天数 | 15、17、12，平均 14.67 |
| 阵风 ≥ 75 km/h 的天数 | 6、3、4，平均 4.33 |
| 白昼，1 日和 31 日 | 15,952 秒（4 小时 26 分）、25,232 秒（7 小时 1 分） |
| 日照 | 每天 3,284 秒（55 分） |
| 每年的平均温度 | −2.44°、−0.12°、−1.07° |

`RealMonthTest` 用同样的 3 个响应比较 APP 的计算和这些数字。

在 emulator 上也看过一次：APP 从真实服务下载雷克雅未克，打开 1 月。屏幕上的数字是上面的数字四舍五入的结果：

- 白天 −5° 到 7°，中位数 2°。夜间 −12° 到 3°，中位数 −3°。
- 31 天里 18 天有雨或雪，整月 165 mm。18 天下雪，积雪 13 cm，最深 32 cm。
- 阵风达到 50 km/h 的 15 天，达到 75 km/h 的 4 天。
- 白昼 4 小时 26 分和 7 小时 1 分，日照 55 分。
- 最暖的是 2024 年（−0.1°），最冷的是 2023 年（−2.4°）。

## Météo-France

Base：`https://public-api.meteofrance.fr/public`。请求头 `apikey`。没有 key 时实测 401，不存在的路径 404。

| 用途 | 路径 | 限额 |
|---|---|---|
| 预警地图 | `/DPVigilance/v1/cartevigilance/encours` | 60 次/分钟 |
| 预警文字 | `/DPVigilance/v1/textesvigilance/encours`（没有公报时 404 是正常的） | 同上 |
| 站点列表 | `/DPObs/v2/liste-stations`（CSV） | 100 次/分钟 |
| 6 分钟观测 | `/DPObs/v2/station/infrahoraire-6m?id_station=…&format=geojson` | 同上 |
| 每小时观测 | `/DPObs/v2/station/horaire?…` | 同上 |
| 不需要 key 的预警存档 | `https://files.data.gouv.fr/meteofrance/data/vigilance/metropole/YYYY/MM/DD/HHMMSS/CDP_CARTE_EXTERNE.json`（UTC 目录，302 跳转） | 没有实时保证 |

Vigilance：

- 颜色 1 绿、2 黄、3 橙、4 红。现象 1 风、2 雨、3 雷暴、4 洪水、5 雪和冰、6 高温、7 低温、8 雪崩、9 海浪。
- 区域：省代码，沿海区域是省代码加 `10`。现象 9 只在沿海区域里。不支持按坐标查询。
- 洪水的 `timelaps_items` 总是空的。`global_max_color_id` 是字符串，其他颜色是整数。
- 边界数据（Licence Ouverte 2.0）：省 `https://www.data.gouv.fr/api/1/datasets/r/28f88146-bf36-41f3-a70c-e1871a96ebee`，沿海 `https://www.data.gouv.fr/api/1/datasets/r/306ed3be-382a-467b-8d7d-e405c01ab902`。打包前要简化。

Vigilance 的存档（不需要 key，实测）：

- 文件放在一个公开的 object store 里：`https://meteofrance.s3.sbg.io.cloud.ovh.net/data/vigilance/metropole/…`。`https://files.data.gouv.fr/meteofrance/…` 只是跳转到它。
- 每次发布有一个新目录，名字是 UTC 时间。`?list-type=2&delimiter=/&prefix=data/vigilance/metropole/YYYY/MM/DD/` 返回当天的目录列表，不到 2 KB。
- 新公报几秒之内就在 store 的列表里。在 data.gouv.fr 的网页上最多晚 10 分钟，而且开始几分钟时有时无。所以 APP 先问 store，它没有回答时才问网页。
- 有的目录只有文字，没有地图。没有的文件返回 404。没有橙色或红色预警时，文字文件里几乎没有内容。
- 地图文件大约 200 KB，服务器不压缩它。文件不会改变，所以没有新目录时只需要列表那一个请求。
- 06:00 和 16:00 的公报：一半在 10 秒之内，99% 在 9 分钟之内发布（2026 年全年的文件时间）。APP 等 60 分钟之后才认为存档太旧。
- 省的页面是 `https://vigilance.meteofrance.fr/fr/` 加省名，没有重音和空格。96 个都试过，只有两个例外：`terr-de-belfort` 和 `seine-st-denis`。

Vigilance 的 fixture（`fixtures/vigilance/`）：

- `map_…` 和 `texts_…` 是真实的公报，2026-10-20 连续的三份（UTC 14:01、17:08、20:01）。只删掉了大部分的省，没有改任何值。
- 洪水、红色、缺少一个省、停止发布这些情况，由测试在代码里修改真实的公报得到。它们不是真实的。

观测 v2：

- 单位：温度 K，风 m/s，气压 Pa，降水 mm，积雪 m。6 分钟的字段：`t, u, dd, ff, raf10, ddraf10, rr_per, pmer, vv`。
- 只用 `validity_time` 作为观测时间。站点编号是 8 位文本，保留开头的 0。
- 站点列表不说明每个站测什么。要试最近的几个站，并缓存结果。
- 文档里的 GeoJSON 是数组，不是 FeatureCollection。两种都能解析。
- 两份观测的 fixture，来源不同：
  - `observation_v1_real.json` 是真实的响应（Arbent 站，2024-05-06）。Météo-France 把它发表在官方文档里：<https://confluence-meteofrance.atlassian.net/wiki/spaces/OpenDataMeteoFrance/pages/853934243>。它是 v1 的，阵风叫 `fxi10`。v2 把它改名为 `raf10`，解析器两个名字都接受。
  - `observation_v2_from_documentation.json` 是按 v2 文档的字段手写的，不是真实响应。真实的 v2 响应需要 key。有了 key 之后换成真实的（见 `docs/device-checklist.md`）。
- `stations.csv` 的前 6 行是真实数据，来自 data.gouv.fr 上不需要 key 的站点列表（2025-07-08，<https://www.data.gouv.fr/api/1/datasets/r/4250e317-1176-425d-880c-ebe9205efc89>）。最后 2 行是故意写坏的。API 的 `/liste-stations` 有相同的列名（文档），真实响应要等 key。
- 粗略定位的限制（实测，emulator）：上次定位之后的 10 分钟内，Android 不给更新的位置。手机不动时，不同 provider 给出的粗略位置可以相差 2 km 以上。

认证：

- 一个 key 对所有已订阅的 API 有效，但是只包括生成之前订阅的。最长 3 年。订阅 24 个月。
- 401 / 900902 没有 key；401 / 900901 key 无效（实测）；403 / 900908 没有订阅（推断）；429 超过限额。
- key 是很长的三段文本，用点分开。过期时间在里面，APP 可以提前提醒。
- 门户目录里的名字（公开的目录，实测）：预警是 `DonneesPubliquesVigilance` v1，路径 `/public/DPVigilance`。观测是 `DonneesPubliquesObservation` v2，路径 `/public/DPObs`。


## 其他预警

- KDE：`https://alerts.kde.org/alert/area?min_lat=&max_lat=&min_lon=&max_lon=` 返回 id 列表，`/alert/{id}` 跳转到 CAP XML。发送放大到 0.5° 的范围，再在手机上精确匹配。
- 要丢掉没有过期时间的旧预警。`msgType=Cancel` 是取消，不是新预警。CAP 用 `identifier` 加 `references` 去重。

KDE 的预警服务器（实测，并读了它的源代码）：

- 一个范围的列表是 UUID 的 JSON 数组。这些 id 是服务器自己的，不是发布机构的 `identifier`。一条消息不会改变，所以 APP 只下载一次。
- 它的来源不再列出某条消息时，服务器就删除它。一次下载失败也会让一条消息消失一轮。来源整个失败时什么都不删除。
- 所以 APP 让消失的消息再有效 30 分钟。
- `expires` 已经过去的消息不会出现。
- 一个国家有没有来源：`/sources/area_status?country_codes=ch&country_codes=re`，参数可以重复。留尼汪没有来源。
- 法国的消息：`senderName` 是 METEO-FRANCE。今天和明天是两条消息，时间总是整天。区域只有省的名字，没有代码，有时没有连字符（"Hautes Alpes"）。
- 法国的沿海预警也只写省的名字，所以 APP 把它对应到这个省的沿海区域。
- 法国的消息大约在公报发布 7 分钟之后到达。洪水、雪崩和大浪的唯一键和公报里的相同，已用同一分钟的真实数据核实。
- 整天的时间可能是错的：2026-12-24 的公报里，Finistère 的大浪只有 6:00 到 7:00（法国时间），KDE 写的是到午夜。
- 类型 13（rain-flood）还没有见过真实的消息。
- 预警什么时候结束，每个机构写在不同的地方（2026-12-23 和 12-24 的真实消息）：
  - 美国：参数 `eventEndingTime`。`expires` 只是这条消息的有效期，可能更早，也可能更晚。"直到另行通知"的洪水没有这个参数，所以结束时间未知。
  - 加拿大：参数 `Event_End_Time`。`expires` 只是这条消息的有效期。名字在 `Alert_Name` 里。
  - 中国：没有结束时间。`expires` 正好是发布之后 24、60 或 72 小时，和文字说的不同。有的机构（北京、东莞）不写 `expires`。
  - 中国的区县（见过的：北京密云）：区域的名字和边界都是整个直辖市，只有代码（`110228000000`）是区县的。所以北京市中心也会看到密云的预警。消息里没有更准的边界，APP 不去猜。
  - 挪威：`eventEndingTime` 和 `expires` 相同。
  - 其他所有见过的机构：`expires` 就是预警的结束。欧洲的 Meteoalarm 成员、德国、俄罗斯、巴西、阿根廷、台湾、澳大利亚、哈萨克斯坦都是这样。
- 美国常常有两条同一类的消息。例如纽约市的 Wind Advisory 到 19:00，港口的 Gale Warning 到 22:00。参数 `VTEC` 里有官方的编号（例如 `KOKX.WI.Y.0007`），后续的消息用同一个编号。APP 用它区分两条预警。
- 俄罗斯和哈萨克斯坦：每种语言是一条单独的消息。编号只有最后的语言不同（`….00.EN` 和 `….00.RU`），其他内容相同。英文消息里的说明有时还是俄文。
- 没有英文、也没有欧洲编号的机构（见过的）：巴西（葡萄牙文），阿根廷、智利、巴拉圭（西班牙文），有时是俄罗斯和哈萨克斯坦（俄文）。
- 预警的种类（2026-12-24，全世界 2,008 条真实消息，每个 10° × 20° 的格子最多 45 条，澳大利亚全部）：
  - 澳大利亚：几种危险在一起时，`event` 只是 `Weather`，名称在标题里，危险只在正文里。区域有 "Snowy Mountains" 和 "Storm Bay" 这样的名字。
  - 澳大利亚取消一部分区域的预警时，只在标题里说（"Cancellation of Wind Warning for Port Phillip"），其他字段和有效的预警一样。APP 不显示它们。
  - 欧洲的编号 7（coastalevent）是海边的任何事件。挪威的船只结冰也是 7，所以先看名称。
  - 英格兰的 Environment Agency 只发洪水的消息，`event` 是 `Issue` 或 `Update`，没有标题。
  - 中国的"气象风险"里有"风"字，但是和风无关。标题以发布机构的地名开头，所以不看它。
  - 美国的县也发测试（`Required Weekly Test`）和事故的消息，`category` 不是 `Met`。所以这些消息的标题不算。
- 没有种类的名称（2026-12-26，全世界 962 条真实消息）：约 180 条的名称 APP 以前不认识。
  - 最多的是美国的 `Small Craft Advisory`（59 条）和俄罗斯、哈萨克斯坦的 `Other dangers`（54 条，一半是俄文）。其他的只有一两条：`Special Weather Statement`、`Low Water Advisory`、`Sheep Grazier Warning`、芬兰的 `Traffic weather warning`、巴西的 `Baixa Umidade`、俄罗斯的 `Маловодье`、火山的消息。中文名在 `OtherDanger.kt`。
  - 只有当地语言的机构，除了上面写的，还有印度尼西亚（BMKG）、沙特、约旦、利比亚和布隆迪。斯里兰卡的僧伽罗文和泰米尔文 APP 不认识，标题里是原文。
  - 韩国把两个词写在一起：`HeavySnow`。
- 德国：`EXCLUDE_POLYGON` 是要去掉的部分，文件最大 2.2 MB。西班牙：每个时间段一条消息。意大利：代码是 `EMMA_ID`。
- 高度：标准规定用英尺，德国照做（3280.8399 是 1000 m）。瑞士写 2000，意思是米：那条消息说的山谷，谷底就超过 1400 m。所以 APP 看哪个单位得到整数。
- 中国：`sender` 里有下划线，它是发布机构；`senderName` 是一个人。蓝色预警低于黄色。

CAP 的 fixture（`fixtures/cap/` 和 `fixtures/vigilance/map_2026-12-23_1500.json`）：

- 是 2026-12-23 15:00 UTC 的真实公报，和 KDE 上同一份公报的真实消息。只删掉了大部分的省、联系方式和边界的细节，发送者换成了一个名字。
- `australia_*.xml`、`norway_icing.xml` 和 `england_high_tides.xml` 是 2026-12-24 的真实消息。删掉了联系方式、行动建议（里面有电话）、旧消息的编号和边界的细节。澳大利亚和挪威的发送者换成了一个名字。
- 其他的消息由测试在代码里写出来。它们的结构和字段来自真实的消息，文字是编的。

## 预警的区域（法国，实测）

来源（2026-12-25 核实，都不需要账号）：

| 内容 | 来源 | 许可 |
|---|---|---|
| 省界 | IGN 的 ADMIN EXPRESS COG CARTO，从 `data.geopf.fr` 的 WFS 下载，图层 `ADMINEXPRESS-COG-CARTO.LATEST:departement`，20 MB | Licence Ouverte 2.0（IGN 的 metadata 写明） |
| 省的名称、海岸线、沿海区域 | Météo-France 在 data.gouv.fr 上的两个文件 | Licence Ouverte 2.0 |

- **Météo-France 的省界太粗**：大约每 1.4 km 一个点。即使用没有取整的坐标，也有 16 个市镇的市政厅落在错误的省。所以省界改用 IGN 的。
- data.gouv.fr 上的 "Contours administratifs" 更容易下载，但是它的许可是 ODbL，所以没有用。
- **海岸线仍然用 Météo-France 的**。原因：IGN 的线沿着大河一直到潮水能到的地方，那里不需要海浪预警。
- 沿海文件的 25 个区域是海上的条带，离海边的城市 3 到 20 km。所以不能判断"点在不在条带里"。APP 看的是到海岸线的距离。
- `tools/zones/build.py` 自己下载这三个文件，生成 `app/src/main/assets/alert-zones-france.txt`。它有 606 KB，在 APK 里约 220 KB（以前是 113 KB 和 38 KB）。坐标精确到 10 m。
- 省界最多简化 30 m，海边最多 200 m。相邻的省共用一条线，所以没有缝隙，也没有重叠。
- 小于约 1 km 的小岛和礁石不在文件里。国家已知是法国时，它们属于 30 km 以内最近的省。
- 第一次查找要先读文件，在电脑上约 10 到 200 ms。之后每次不到 1 ms。手机上没有测过。

检查的结果（APP 自己的代码，`geo.api.gouv.fr` 的全部 34,746 个本土市镇，用市政厅的坐标）：

| 文件和坐标 | 省错误 |
|---|---|
| 旧文件，取整到 1 km（以前的做法） | 99 |
| 旧文件，没有取整 | 16 |
| 新文件，取整到 1 km（没有保存区域时） | 105 |
| **新文件，没有取整（现在添加地点时）** | **0** |

- 取整时，149 个市镇的区域和准确的不同（省或沿海区域）。例如 Gentilly（94）取整后算作巴黎（75）。
- **不要用这个 API 的"中心"（`centre`）来判断对错**：几何中心在市镇外面时，它把中心放在市镇的边界上。34,746 个中心里有 16 个因此算到邻省，它们离省界都只有 0 到 7 m，例如 Tarnos 和 Montmagny。它们的市政厅都正确。
- 重新检查：下载 `https://geo.api.gouv.fr/communes?fields=nom,code,codeDepartement,mairie&format=json`，放进 `.toolchain/tmp`。然后把文件的绝对路径写进环境变量 `VAW_TOWN_HALLS`，运行 `scripts/test-quick.sh domain.alerts`。没有这个变量时，这个测试不运行。

## ECMWF open data（实测）

- `Client(source="ecmwf", model="ifs", resol="0p25")`，`type="fc"`，`step=0..48/3`，`param=["2t","tp"]`。约 12 MB 一次。
- 网格 721 × 1440，从 90°N、180° 开始。`2t` 单位 K，`tp` 单位 m（从运行开始累积）。
- 依赖：`ecmwf-opendata` 0.3.35、`eccodes` 2.51.0、`numpy` 2.5.5、`pillow` 13.0.0。
- 这个包默认重试 500 次，每次等 120 秒，而且请求没有超时。`build.py` 改成 3 次、10 秒和 60 秒的超时。
- `tp` 的精度取决于全球的最大值。有热带气旋时，它的一级是 0.24 mm（2026-12-23 00 UTC 的运行，从第 18 小时开始）。
- 三个地方有相同的文件：`ecmwf`、`google`、`aws`。`build.py` 按这个顺序试，一个有问题就试下一个。
- 一个来源最新的运行超过 24 小时：它停住了，也算有问题。准时的时候，最新的运行最多 14 小时。三个来源都有问题时，脚本停止，旧的图片不变。
- Linux 的 `eccodeslib` wheel（cp313，manylinux_2_28）自带解码需要的全部库，不需要 `apt install`（检查了 wheel 的内容，没有在 Linux 上运行过）。

### APP 直接读 ECMWF 的文件（实测，2026-12-29 和 30）

代码在 `data/remote/ecmwf/`。地址以 `https://data.ecmwf.int/forecasts/` 开头，然后是 `<yyyyMMdd>/<HH>z/ifs/0p25/oper/<yyyyMMddHH>0000-<小时>h-oper-fc`，结尾是 `.index` 或 `.grib2`。

- `.index`：约 41 KB，一行一个 JSON，`param`、`_offset` 和 `_length` 说明一个数据场在 `.grib2` 的哪里。服务器不压缩它。
- `.grib2`：约 100 MB。支持 HTTP Range，回答 206。所以只取需要的一段：气温约 313 KB，降水 0.3 到 0.5 MB，约 0.8 秒。
- 一次预报的全部时间步同时出现。最近 14 次的 `Last-Modified` 都一样准：00 和 12 UTC 的在 7 小时 34 分之后，06 和 18 UTC 的在 6 小时 27 分之后。还没有公布时回答 404。
- 格式是 GRIB2（WMO 的 FM 92）。用到的部分：section 1（开始的时间）、3（网格，template 3.0）、5（template 5.42：reference、二进制和十进制的指数、9 或 12 bit、CCSDS 的参数）、7（数据）。压缩是 CCSDS 121.0-B，没有损失：flags 14，block 32，参考间隔 128。
- 第 0 小时的 `tp` 是 224 字节，到处是 0，所以 APP 不下载它。
- 0.1° 的文件（从 2026-10-20 开始免费公开，2026-12-31 实测）：地址里的 `0p25` 换成 `0p1`，文件名的结尾是 `oper-fc-sfc`，不是 `oper-fc`。格式相同，网格是 3600 × 1801，`2t` 约 1.4 MB，`tp` 1.4 到 1.8 MB。点的数量不是 32 的倍数，所以最后一个 block 的后面有多余的数字。
- 0.1° 的文件比 0.25° 的晚 2 小时：00 UTC 的在 09:34 UTC 之后。06 和 18 UTC 的也有。时间步 0 到 144 小时都有，每 3 小时一个。
- 和真实文件的对比：`tools/globe/direct.py` 下载最新的预报，用 `eccodes` 和 `pixels.py` 算出图片，然后 `RealGribTest` 检查 APP 的每个像素都一样。命令写在这个文件的开头。仓库不收二进制文件，所以 `GribTest` 自己生成数据。
- ECMWF 对所有人一共限制 500 个同时的连接。APP 对每个来源同时最多发 5 个请求，每分钟最多 400 个，每天最多 2000 个。预取一次预报约需要 50 个，全部 12 天约 320 个，之后每次新的预报约 150 个。遇到问题只重试一次，然后用备用的图片。
- 全部 12 天有多大（2026-12-31 实测）：193 张图片，73 MB。未来 41 MB（列表 2.0，气温 15.6，降水 23.1），过去 32 MB（列表 3.0，气温 15.1，降水 14.3）。所以第一次以后，每次新的预报约 41 MB。保存成图片以后约 46 MB。
- 同时发几个最快（2026-12-31，每个数据场平均用的时间）：一个接一个 0.25 秒，4 个 0.08 秒，6 个 0.07 秒。Google 4 个同时 0.15 秒。所以 APP 同时做 4 张。在 emulator 里，全部 193 张约 30 秒。
- 时间步（2026-12-31 实测）：00 和 12 UTC 的到 360 小时，144 小时以后每 6 小时一个。06 和 18 UTC 的到 144 小时，每 3 小时一个。后面几天的数据场一样大：`2t` 约 0.32 MB，`tp` 约 0.5 MB。
- 旧的预报：ECMWF 自己的网站只留最近约 4 天（那天最旧的是 12-28 00 UTC 的）。Google 的副本 `https://storage.googleapis.com/ecmwf-open-data` 和 AWS 的副本 `https://ecmwf-forecasts.s3.eu-central-1.amazonaws.com` 有更早的：最近 8 天的每一次都在，抽查的 2024-03、2025-01、2026-01 和 2026-10 也在。路径相同，也支持 Range。Google 的副本晚 2 到 4 分钟，一个时间步接一个时间步地出现，第 144 小时比第 48 小时晚约 1 分钟。所以 APP 用第 144 小时的 `.index` 判断一次预报是不是完整。Google 的 `2t` 和 `tp` 和 ECMWF 的逐字节相同（查了一次预报的第 6 小时）。Azure 的副本不能直接读。
- 哪个稳定（2026-12-31，同时对每个来源发 40 个 0.3 MB 的请求，每 1.5 秒一个）：ECMWF 40 个都成功，一半在 0.31 秒内；Google 40 个都成功，一半在 0.61 秒内；AWS 有 27 个回答 503（`SlowDown`）。这只是一台电脑上的一次测量。

## 地球贴图的格式（shader 依赖这一节）

代码在 `tools/globe/pixels.py` 和 APP 的 `GlobePixels`，和 shader 三边必须一致。

**一个像素在哪里：**

- 图片是 1440 × 720，普通的 equirectangular。放大以后的细图是 3600 × 1800，一度是 10 个像素，其他的规则完全相同，只有手机会做它。图片的四条**边**是 180°W、180°E、90°N、90°S。一度是 4 个像素。
- 经纬度到图片的位置：`x = (经度 + 180) × 4`，`y = (90 − 纬度) × 4`。x 和 y 从左上角的边开始量，就是 `eval` 需要的坐标。
- 第一个像素的中心是 x = 0.5、y = 0.5，也就是 179.875°W、89.875°N。最后一个像素的中心是 179.875°E、89.875°S。
- 图片的左边和右边是地球上的同一条线。所以横向用 `REPEAT`，纵向用 `CLAMP`。
- ECMWF 的值属于**点**，不属于格子。点在 180°W 到 179.75°E，90°N 到 90°S，包括两极，共 721 行。这些点是像素的**角**，不是中心。
- 一个像素是它四个角的平均值。最后一列的右边两个角就是网格的第一列。所以 721 行变成 720 行，没有半个像素的偏移。

**一个像素是多少：** PNG 是 8-bit 灰度，没有颜色配置，数字就是数值。`p = 像素 / 255`。

| 图层 | 像素 → 数值 | 数值 → 像素 | 一级 |
|---|---|---|---|
| 温度 | `°C = −80 + 135 × p` | `255 × (°C + 80) / 135`，四舍五入 | 0.53°C |
| 降水 | `mm = 51^p − 1` | `255 × ln(1 + mm) / ln(51)`，四舍五入 | （mm + 1）的 1.6% |

- 图例上数值 v 的位置：温度是 `(v + 80) / 135`，降水是 `ln(1 + v) / ln(51)`。
- 超出范围的值取最近的一端。0 是 −80°C 或更冷，255 是 55°C 或更热、50 mm 或更多。
- 降水是相邻两帧的差。小于 0.2 mm（包括负数）算作没有降水，像素是 0。
- 小于 −1 mm 的差说明两帧不属于同一次运行。这时脚本停止，不输出任何图片。

**Manifest：**

- 温度有 17 帧（+0 到 +48 小时），降水有 16 帧（+0 到 +45 小时）。
- 降水的 `valid` 是那 3 小时的**开始**。`12:00` 的图是 12:00 到 15:00 的降水。
- `file` 相对于 manifest 的地址。文件名里有运行的时间，例如 `t2m_2026122212_003.png`。同一个名字永远是同一张图，所以缓存可以直接用名字做 key。
- 网站上还保留上一次运行的图片。旧的 manifest 在 6 小时之内仍然能用。某一张图是 404 时，重新下载 manifest。
- 测试用的 `fixtures/globe/manifest.json` 是 `build.py` 在 2026-12-23 从真实的预报生成的，没有改动。里面没有请求头。

**海岸线和国界的图片：**

代码在 `tools/globe/lines.py`。图片在 `app/src/main/assets/globe/`，共 308 KB。来源是 Natural Earth 110m v5.1.2。

- 每张 2880 × 1440，8-bit 灰度，一度是 8 个像素。四条边和上面的图片一样。
- 像素存的不是线，是**到最近一条线的距离**，单位是地面上的度，最远 0.5 度。所以 shader 在每个缩放和每个纬度都能画出一样细、一样清楚的线。如果直接存线，放大到 8 倍时一个像素有 9 个屏幕像素宽。
- `coast.png`：`距离 = (像素 / 127.5 − 1) × 0.5`。陆地是正的，海是负的，0 就是海岸线。用线性过滤读一次就够。
- `borders.png`：`距离 = (像素 // 4) / 63 × 0.5`。最低的一位是 1：有一条国界穿过这个像素和右边像素之间。第二位是 1：穿过这个像素和下面像素之间。
- 国界没有"里面"和"外面"，所以要读周围的 4 个像素，再用这两位决定每个像素在哪一边。不能用线性过滤。
- 有争议的国界在图片里已经是虚线：0.6 度线，0.45 度空。
- 比一个像素（0.125 度，14 公里）更窄的水，在这张图片里存不下：有的像素在水上，有的不在。直接保存时，放大之后是一排点和白色的斑块（格陵兰北部、麦哲伦海峡、苏伊士湾、长岛）。所以脚本让一个半径 0.09 度（10 公里）的圆在水里滚动。圆进不去的地方变成陆地，因此很窄的峡湾和海湾短一点，末端是圆的。被切断的小湖也变成陆地。
- 两个岛之间的窄海峡不能消失，所以那里相反：把水加宽到圆能通过。检查过：麦哲伦海峡、Bosporus 和加拿大北部的海峡是通的，Panama 没有断，原文件的每一个岛都在图片里。
- 半径试过 0.07、0.08 和 0.09 度。更小的时候还有斑块。
- 很窄的陆地没有这样处理，否则最小的岛会消失。所以几个很尖的半岛（例如委内瑞拉的 Paria）在最大的放大下，尖端还有一点模糊。

**Shader（AGSL，`RuntimeShader`，从 Android 13 开始有）：**

- 图片里是数字，不是颜色。所以用 `setInputBuffer`，不用 `setInputShader`：后者会转换颜色空间。色带是颜色，用 `setInputShader`。
- 灰度 PNG 用 `ImageDecoder` 和 `isDecodeAsAlphaMaskEnabled = true` 打开：每个像素 1 byte（`ALPHA_8`），在 shader 里读 `.a`。一张温度图占 1 MB，海岸线占 4 MB。
- 位置必须用 `float`。`half` 不够表示 2880 列。
- `atan` 的精度没有保证，所以 shader 里有自己的公式，误差是百万分之二。
- Shader 决定一个像素画哪个地方，Kotlin（`GlobeView`）决定手指下是哪个地方。两边是两份代码，所以有测试比较它们：`GlobeDrawing`。它在电脑上（`GlobeShaderTest`）和手机上（`GlobeOnPhoneTest`）都能运行，因为每一种显卡的计算不完全一样。
- Robolectric 默认不能画 `RuntimeShader`。设置 `robolectric.pixelCopyRenderMode=hardware` 之后可以，而且像素是对的。
- Compose 的 `lerp(Color, Color)` 在 Oklab 里混合：眼睛看起来均匀，但是数字不均匀。黑和白的 20% 是 0.086，不是 0.2。

**和 Open-Meteo 的比较（实测）：** `python tools/globe/compare.py <文件夹>`。它取离现在最近的一帧，像 shader 一样读出 3 个地点，再依次问 Open-Meteo 同一个小时的温度。

| 地点 | 2026-12-23 12:00 UTC：贴图 / Open-Meteo | 2026-12-23 15:00 UTC：贴图 / Open-Meteo |
|---|---|---|
| Manaus（赤道附近，3°S） | 25.9 / 26.2，差 0.3°C | 28.2 / 28.0，差 0.2°C |
| Vostok 站（南极，78°S） | −24.8 / −24.7，差 0.1°C | −25.3 / −25.4，差 0.1°C |
| 巴黎（49°N） | 7.9 / 9.1，差 1.2°C | 9.1 / 10.1，差 1.0°C |

- 第一列是 00 UTC 的运行，第二列是 06 UTC 的运行。允许的差是 3°C。
- 脚本同时算出图片转了 180° 或上下颠倒时的差。那时最大的差是 12 到 20°C，所以这个比较能发现方向错误。半个像素的错误由 `tools/tests/test_globe_pixels.py` 检查。
- 又用 48 小时的全部 17 帧比较了 12 个地点。平坦的地方平均差 0.1 到 1.3°C。例外是 Tromsø：最大差 7.5°C。它在山和海之间，一个像素是最大 28 × 28 km 的平均值，不能代表城里的一个点。检查时要选平坦的地方。

## 工具

- gitleaks 8.30.1、actionlint 1.7.12，下载地址和 SHA-256 在 `scripts/setup-toolchain.sh`。
- 官方的 Android CLI 安装脚本会改 `~/.zshrc`，所以不用它。`sdkmanager` 由 Android 官方的 cmdline-tools 提供。

## Widget 和 WorkManager（实测，Android 13 和 17 的 emulator）

- Launcher 报告的 4×3 尺寸：368×343 dp（4 列）和 283×393 dp（5 列）。一格的高度是 114 到 131 dp。
- `setIcon(id, "setImageIcon", light, dark)` 和 `setColorInt(…, light, dark)`：系统切换主题时 widget 立即变色，APP 的进程不需要运行。
- 每小时的任务用 `setNextScheduleTimeOverride` 对齐整点。在 worker 里用 `ExistingPeriodicWorkPolicy.UPDATE` 设置下一次，不会取消正在运行的自己。
- 一个 one-time work 不能用 `REPLACE` 安排自己的下一次，否则会取消自己。用 `APPEND_OR_REPLACE`。
- 中文字会让 `TextView` 的行变高（fallback font）。`fallbackLineSpacing=false` 关掉它，每种语言的行高才相同。
- 水平的 `LinearLayout` 把子 view 垂直居中时，`marginTop` 会整个加上去，不是一半。
- WorkManager 的 `nextScheduleTimeOverride` 是一个绝对的时间。手机的时钟往回调之后，它不会跟着变，所以收到 `TIME_SET` 和 `TIMEZONE_CHANGED` 时要重新设置。
- 添加 widget 后，系统在几秒内发来几次 `APPWIDGET_UPDATE`，因为 WorkManager 打开自己的组件时，系统认为 APP 改变了。
- `cmd jobscheduler run -f` 不能提前运行周期任务：WorkManager 发现时间没到就跳过。要等到时间，或者用 work-testing 的 `TestDriver`。
- 每个 APP 的语言也会改变进程里的 `Resources.getSystem()`。系统的语言要用 `LocaleManager.getSystemLocales()`。
- `setWidgetPreview`（Android 15+）有次数限制，所以只在 APP 更新后或语言改变时调用一次。每次覆盖安装之后系统会忘记预览图，即使版本号相同。更早的系统用 `previewImage`。
- `setWidgetPreview` 的限制（Android 17 实测）：一小时里前 2 次成功，之后都被拒绝。APP 只在全部成功后才记下来，所以下次打开时会再试。用 `device_config put systemui generated_preview_api_max_calls_per_interval 100` 可以在 emulator 上放宽。
- Launcher 按自己格子的大小画预览图，常常比设计窄。所以预览图也要给几种宽度（`RemoteViews(Map<SizeF, RemoteViews>)`），系统选最合适的。

## 主题和关于页（官方文档和源码）

- `UiModeManager.setApplicationNightMode`（API 31）由系统保存，启动画面也用它。对单个 APP，`MODE_NIGHT_AUTO` 的意思是取消覆盖，也就是跟随手机（AOSP 13 和 16 的 `UiModeManagerService`）。
- ECMWF 规定了服务里要写的英文原文，包括来源、CC BY 4.0 和免责声明（`https://apps.ecmwf.int/datasets/licences/general/`）。原文在 `strings_about.xml` 的 `source_ecmwf_words`。
- Licence Ouverte 2.0 的旧地址（etalab.gouv.fr）现在只跳转到主页。全文在 `https://www.data.gouv.fr/pages/legal/licences/etalab-2-0`。
- release 里的库几乎都是 Apache-2.0。例外：DataStore 里的 protobuf（BSD-3-Clause）和 OkHttp 里的 Public Suffix List（MPL 2.0）。

## 语言（2026-12-24 在 APK 和 emulator 里查看）

- AndroidX 的库自带文字，例如日期选择、对话框、下拉刷新，和 TalkBack 读出的"拖动手柄"。简体中文在 `values-zh-rCN`，没有一个库有 `values-zh`。所以 `localeFilters` 里要写 `en`、`zh` 和 `zh-rCN`。只写 `zh` 时，这些文字全部是英文。
- APP 自己的中文在 `values-zh`。系统的语言列表由 AGP 从 APP 自己的 `values-*` 文件夹生成（`generateLocaleConfig`），不看库，所以仍然只有英文和中文。两件事都由 `LibraryLanguagesTest` 检查。
- 在 Android 的设置里改 APP 的语言时，打开的页面不重新创建。`LocalResources.current` 还是同一个对象，只是里面的文字变了。所以 `remember(resources)` 会留下旧的文字，还要加上 `LocalConfiguration.current`。

## GitHub Releases（2026-12-23 查文档，并用真实的请求确认）

- 列表：`GET /repos/{owner}/{repo}/releases?per_page=100&page=1`，不需要认证。草稿只有仓库的主人能看到。没有 release 的仓库返回 `[]`，不存在的仓库返回 404。
- `releases/latest` 不包括 pre-release。
- 没有认证时，每个 IP 地址每小时 60 次请求。超过时返回 403 或 429。继续请求可能被封禁，所以 APP 暂停 15 分钟。
- API 的版本：现在是 `2026-03-10`，旧的 `2022-11-28` 支持到 2028 年 3 月。请求一个不再支持的版本会得到 410。不写版本时，GitHub 用它支持的最老的版本。两个版本里 release 的字段相同。所以 APP 不写版本：几年前的 APP 也能更新自己。
- 文件的 `state` 是 `uploaded` 时才完整。
- 下载地址 `browser_download_url` 跳转到 `release-assets.githubusercontent.com`。支持 `Range`（206）。`If-Range` 被忽略：错误的 etag 也得到 206。所以 APP 用哈希给没下载完的文件命名，最后再校验一次。
- Fixture `github/releases_real.json` 是 Organic Maps 和 StreetComplete 的真实 release（2026-12-23）。只保留 APP 读取的字段，没有任何人的名字。说明里的哈希也删掉了。
- 官方的 `gh release create` 带文件时，先建草稿，上传完再公开。所以 APP 不会看到没有文件的 release。

## 安装 APK（2026-12-23 查文档）

- `PackageInstaller.Session.commit` 的结果用 broadcast 返回。`STATUS_PENDING_USER_ACTION` 带着一个 `Intent`，它打开系统的问题。只有看得见的 APP 能打开它。
- `setRequireUserAction(USER_ACTION_REQUIRED)`：系统一定会问用户。APP 没有申请 `UPDATE_PACKAGES_WITHOUT_USER_ACTION`。
- "允许安装未知应用"：`canRequestPackageInstalls()` 查询，`Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` 加 `package:<包名>` 打开这个 APP 的设置页。
- Android 17（emulator 实测，AOSP）：没有这个权限时，系统自己先问"Allow … to install apps?"，可以选"Only this time"、"Always allow"或"Don't allow"，然后马上问是否更新。设置页也变成了"Always allow"和"Ask every time"，默认是后者。所以从 Android 17 起 APP 直接把文件交给系统，不再要求用户先去设置。更早的版本仍然先去设置。
- 允许之后 APP 继续运行。用户收回这个权限时，Android 结束 APP 的进程。
- 更新成功之后，Android 17 自己重新打开 APP，从第一页开始。Android 13 回到桌面，用户自己打开。
- Android 13（emulator 实测）：设置页的开关叫"Allow from this source"。打开它不结束 APP。返回之后，系统马上问是否更新。
- 后台的 APP 被更新后，Android 13 和 17 都不把以前保存的状态交给新版本（`dumpsys activity`：`mHaveState=false`）。
- 开发者验证（Android 16 QPR2，API 36.1 起）：失败时状态是 `STATUS_FAILURE_ABORTED`，和用户点"取消"相同。区别是多了 `EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON`，可能还有一个系统说明页面的 `Intent`。
- 开发者验证的规则（<https://developer.android.com/developer-verification>，FAQ 更新于 2026-11）：2026-09-30 起只在四个国家的指定商店生效，侧载不受影响。2027 年起全球生效。没有注册的 APP 只能用"高级流程"或 ADB 安装和更新。免费的"有限分发"最多 50 台设备。

## GitHub Actions（2026-12-23 查文档）

- `ubuntu-24.04` 是标准的 runner，public 仓库免费。它带有 JDK 21、Android SDK 平台 37.2、build-tools 37.0.0、`gh` 和 Python 3.12。
- `ubuntu-26.04` 也有这些，但是 actionlint 1.7.12 还不认识它的名字。
- 固定的 commit 都属于官方的 `actions/*`，版本写在同一行的注释里。
## 预警的通知和检查（实测，Android 17 的 emulator）

- 升级的预警用同一个 tag 和 id 更新，但是换到更高的 channel。它会再次响铃和振动。`logcat -b events` 的 `notification_alert` 写出每条通知有没有声音。
- 降级的预警用 `GROUP_ALERT_SUMMARY`，所以它没有声音。`notification_alert` 显示它被静音。
- 几条预警同时到达时，只有第一条有声音。Android 自己把其他的静音：同一个 APP 的两次声音之间至少要有 1 秒（`AlertRateLimiter`，`mute_reason` 是 4096，`MUTE_REASON_RATE_LIMIT`，Android 13 到 17 都有）。APP 先发最严重的那一条，所以听到的是它。
- **短时间内的第二次提醒更轻，或者没有声音**：这是 Android 自己的 notification cooldown。`notification_alert` 的倒数第四个数字是 `politeness`，倒数第三个是 `mute_reason`。32768 是 `1 << 15`，`MUTE_REASON_COOLDOWN`，来自 `NotificationAttentionHelper`（Android 15 到 17 的源码里都有）。规则按整个 APP 计算，不按 channel：
  - 离上一次声音不到 60 秒：声音和振动只有 30%（`politeness` 是 1）。
  - 已经是这个状态，并且离上一次声音不到 10 秒：静音（`politeness` 是 2，`mute_reason` 是 32768）。超过 10 秒，回到 30%。
  - 从 30% 回到正常，要等超过 60 秒，或者用户点了一条通知。
  - 手机启动之后和飞行模式关闭之后的 2 分钟内，所有 APP 的普通通知也会静音。
  - 用户可以在系统设置里关闭它（`notification_cooldown_enabled`，默认打开）。只有 alarm 和汽车警告的 category（Android 16 起），以及有紧急广播权限的 APP 不受影响。
  - 实测（Android 17）：42 秒之后是 1，再过 20 秒是 1，再过 4 秒是 2 和 32768，再过 14 秒又是 1。
- 所以同一次检查里的两条预警会互相影响。法国的预警先发出，外国的预警要等另一个服务器，会晚几秒到几十秒。不到 60 秒时，外国的那一条只有 30% 的声音，即使它更严重。真正的检查相隔 15 分钟，所以两次检查不会互相影响。
- Android 会自己加一条汇总（`Aggregate_AlertingSection`）。所以数通知时，只数自己的 tag。
- `when` 是 20 天前的新通知，Android 不显示。Log 里写着 `Ignored enqueue for old … notification`。所以 APP 把 `when` 限制在最近 7 天。
- `setTimeoutAfter`：Android 用自己的精确 alarm 移除通知，APP 不需要运行（Android 13 到 17 的源码，`TimeToLiveHelper`）。每次更新通知都重新计时。没有写它的通知，从 Android 15 起在 3 天后消失。时间用 `elapsedRealtime` 计算，所以改变时钟之后要重新显示通知。两条通知的时间在同一毫秒时，Android 会忘记第二条，那时由 APP 的任务移除它。Android 17 的 emulator 实测：测试预警在它的结束时间之后 0.03 秒内消失（`notification_canceled`，原因 19），拨快时钟之后也是。
- 在电池优化白名单里，`setExactAndAllowWhileIdle` 不需要权限。`dumpsys alarm` 显示 `window=0 exactAllowReason=allow-listed`。
- 深度 Doze 里（`deviceidle force-idle`，屏幕关闭，不充电）固定时间的检查准时运行：10:05:00。
- 重启之后，APP 收到 `BOOT_COMPLETED`，然后重新排 alarm。不需要打开 APP。
- 强行停止和重启会清空通知栏。APP 不会再提醒。
- 屏幕关闭并且不充电时，Android 会推迟不能唤醒手机的定时器，WorkManager 的周期任务也在内。`dumpsys alarm` 的 `Max wakeup delay` 先是 15 分钟，半小时之后是 1 小时。白名单不改变这一点。屏幕一亮，迟到的检查在 2 秒内运行。
- 屏幕亮着，但是手机很安静时，WorkManager 的任务也会迟到。原因在 AOSP 的源码里：所有任务共用一个不精确的 alarm（`*job.delay*`），它最多可以晚 75%。精确的 alarm（例如每分钟的时钟）不会带上它。实测：15 分钟的检查在 25 分 15 秒之后才运行，和 `dumpsys alarm` 的 `maxWhenElapsed` 相同。
- WorkManager 不允许周期任务的两次运行少于 15 分钟，`setNextScheduleTimeOverride` 也不行。
- 测量检查的间隔时，不要运行 `dumpsys jobscheduler`。它会让迟到的任务停住：为了写 `Ready:`，它调用 `isReadyToBeExecutedLocked`。这个函数把已经到时间的任务标为"时间已到"，并且从定时器的列表里拿走，但是不启动它。之后只有另一个任务的事件才会启动它。Android 14 到 17 的源码相同。只在最后读 APP 自己的记录。
- Android 也会等 5 个任务一起运行，最多等 31 分钟。但是在 Android 13 到 17 的源码里，电池优化白名单里的 APP（`EXEMPTED`）都不用等。
- 在主线程上关闭一个 HTTP 响应，会抛出 `NetworkOnMainThreadException`：关闭时要读完剩下的内容。单元测试看不到这个问题。所以 `LimitedHttp` 在 IO 线程上处理整个响应。
- `am start -n` 不带 launcher 的 action 时，会打开第二个 activity。测试返回键时，要像 launcher 那样启动。

## 返回手势（2026-12-26，读了库的源码，在 emulator 上实测）

- `NavDisplay`（Navigation 3 1.2.2）的 `predictivePopTransitionSpec` 默认是淡入加 `scaleOut(targetScale = 0.7f)`。`popTransitionSpec` 不影响返回手势。
- `BackEvent.progress` 是 Android 用弹簧处理过的，比手指晚约 50 ms。`touchX` 是手指真正的位置。
- Android 13 没有 `OnBackAnimationCallback`（API 34 才有）。`PredictiveBackHandler` 在那里只在松手之后收到"返回"，没有手指的位置。APP 收到触摸的开始：`ACTION_DOWN`、几个 `ACTION_MOVE`，然后是 `ACTION_CANCEL`（126 次里有 124 次。很快的手势有时是 `ACTION_UP`）。取消的手势没有任何消息。
- 从第一页返回时，Android 17 的桌面把整个窗口缩小成一张圆角的卡片，然后让它消失。`overrideActivityTransition` 和 `ActivityOptions.makeCustomAnimation` 对这一步没有作用。
- `Activity.setTranslucent(true)`（API 30）让下面的 activity 重新画。桌面画好之前那里是黑的：在 emulator 上平时 20 到 90 ms，很忙时超过 1 秒。没有公开的回调（`onTranslucentConversionComplete` 是隐藏的）。
- Android 14 起，窗口的改变（transition）一个接一个地收集。`Activity.requestFullscreenMode(FULLSCREEN_MODE_REQUEST_EXIT, …)`（API 34）要排队，等到前面的改变里所有的窗口都画好。APP 本来就是全屏，所以它总是得到 `onError`（"The window is not launched in freeform by default."）。APP 用这个回答知道桌面画好了。在 Android 14 到 17 的 emulator 上量过 800 多次：回答每次都来，和桌面的 transition 开始的时间一般只差几毫秒。手机很忙时，回答可以早 0.1 秒以上，所以 APP 之后再等 50 ms。回答在另一个线程里来。
- `ActivityManager.getRunningTasks` 只给出自己的 task，没有桌面的。所以不能用它知道桌面是不是可见。
- 窗口有 `FLAG_SHOW_WALLPAPER` 时，Android 在它后面显示壁纸。这个改变要等到下一次有窗口变化时才处理，所以要再设置一次 `window.attributes`。
  - Android 13：壁纸马上出现，不等桌面。
  - Android 14 起：壁纸和桌面在同一个 transition 里，所以一起出现，都等桌面画好。
  - Android 16：桌面的 transition（`TO_FRONT`）开始时，系统把壁纸的 alpha 设为 0，约 250 ms 的动画结束之后才是 1（`com.android.wm.shell.transition.Transitions`，用 `dumpsys SurfaceFlinger` 看到）。14、15 和 17 的画面里壁纸从第一帧就在。先设置 flag，再 `setTranslucent(true)`：transition 是空的，壁纸马上出现，桌面不出现。但是之后 `moveTaskToBack` 时，桌面才出现，Pixel launcher 就播放"APP 缩小到图标里"的动画。所以 APP 不用这个办法，它等动画结束（250 ms 乘以 `Settings.Global.TRANSITION_ANIMATION_SCALE`）。`overridePendingTransition` 对壁纸没有作用。
  - 有这个 flag 的窗口算是盖住了一切（`ActivityRecord.occludesParent()` 是 `mOccludesParent || showWallpaper()`，在 Android 17 的 `services.jar` 里看到）。Android 下一次计算哪些窗口可见时，下面的桌面就不可见。先有 flag 再 `setTranslucent(true)`，桌面就不出现。桌面还没有画好时再调用一次，transition 不再等它，壁纸马上出现。
- `windowManager.currentWindowMetrics` 要问 system server，并且要等它的锁。平时不到 1 ms，它在忙窗口的事时更久。所以它的时间说明手机忙不忙。
- 窗口的背景要同时变成透明的（`alpha = 0`）。换掉整个 `Drawable` 会改变窗口的格式。
- 没有自己的处理时，Android 只把从桌面图标打开的 APP 退到后台，其他方式打开的 APP 会 `finish`。用 `am start` 打开的也算其他方式。
- `moveTaskToBack` 之后，`onStop` 要晚 0.6 到 1 秒才来。
- "最近的 APP"的图在 APP 离开时才拍。`TaskDescription.setBackgroundColor`（API 33）决定空的图是什么颜色。

## Baseline Profile 和 Startup Profile（2026-12-24 查文档和插件的源代码）

- 现在的做法：一个 `com.android.test` 模块（`:baselineprofile`）加 Gradle 插件 `androidx.baselineprofile` 1.5.0。`:app` 也 apply 这个插件，并写 `baselineProfile(project(":baselineprofile"))`。
- 插件的 task `generateReleaseBaselineProfile` 不能用：它运行一个 `connected…` task，那个 task 不看 `ANDROID_ADB_SERVER_PORT`，会问电脑上默认的 adb server（5037），并且没有运行测试也报告成功（2026-12-24 实测）。所以 `scripts/make-profiles.sh` 自己安装两个 APK，用 `am instrument` 运行，再合并结果。
- 结果是两个文本文件：`app/src/release/generated/baselineProfiles/` 里的 `baseline-prof.txt` 和 `startup-prof.txt`。它们进 git，所以 build release 时不需要 emulator。
- API 33 起不需要 root。生成时用没有混淆的 build（`nonMinifiedRelease`）。R8 在 build release 时把名字换成混淆后的名字。
- Baseline Profile 在 APK 里是 `assets/dexopt/baseline.prof` 和 `baseline.profm`。从 GitHub 安装时，Android 不在安装时使用它。`profileinstaller` 在第一次打开之后把它交给 ART，之后 ART 在后台（空闲并充电时）编译。
- 实测（2026-12-24，Android 17 的 emulator，签名的 release build）：安装后 `dumpsys package dexopt` 是 `status=verify`。`profileinstaller` 的 broadcast 返回 1（成功）。`cmd package compile -r bg-dexopt` 之后是 `status=speed-profile`。冷启动各 8 次，中位数是 201 ms（刚安装）、214 ms（编译后）、221 ms（重置后）：在 emulator 上看不出差别。真机上没有测过。
- Startup Profile 不在 APK 里。R8 用它决定 `classes.dex` 里代码的顺序。
- 插件跳过名字以 `benchmark` 开头的 build type。所以 `app/build.gradle.kts` 里明确地给我们自己的 `benchmark` 加上同一个文件夹。

## Emulator 上的帧数据（2026-12-23 实测，Android 17，60 Hz）

- `dumpsys gfxinfo <package> framestats` 里，每一帧从交出画面到"完成"要等约 14 毫秒，就是等到下一次屏幕刷新之后。所以每一帧的总时间约 17 毫秒，和 APP 做了多少工作无关。
- 停顿之后的第一帧，期限只有 16.7 毫秒，所以几乎总是算"迟到"。连续的帧期限是 33.3 毫秒，几乎从不迟到。Android 自带的设置 APP 也一样。
- 看 APP 自己的工作量：`SwapBuffers` 减 `IntendedVsync`。主页是 2 到 4 毫秒。
- `adb shell input swipe` 按下手指到第一次移动之间有一帧不动。它不是真实手指的样子。

### 转动的地球仪（2026-12-24 实测）

和 release 一样优化过的 `benchmark` 版本，真实的温度图片，每组快速滑 10 次，包括惯性。电脑当时很忙，所以同时用同样的动作测量了 Android 自带的设置 APP。

| | 地球仪，左右转 | 地球仪，上下转 | 设置 APP，上下滚动 |
|---|---|---|---|
| 帧数 | 1553 | 1695 | 408 |
| APP 的工作（`SwapBuffers` 减 `IntendedVsync`），中位数 / 90% | 5.0 / 13.0 ms | 4.1 / 8.5 ms | 8.9 / 25.8 ms |
| 其中主线程（动画、布局、绘制），中位数 / 90% / 99% | 0.5 / 1.2 / 3.9 ms | 0.4 / 0.9 / 2.6 ms | 0.4 / 1.2 / 5.3 ms |
| 转动时丢失的帧 | 5.8% | 5.6% | 7.6% |

- 设置 APP 在同一时间丢的帧更多。所以丢帧来自很忙的电脑，不能说明地球仪本身。在真机上要再看一次（`docs/device-checklist.md`）。
- 主线程每一帧只用半毫秒，因为转动时没有 recomposition 和 layout，只重新画。
- 不动的地球在 20 秒里画了 0 帧。

**放大到 8 倍（2026-12-24，`debug` 版本）：** 那时地球盖住整个屏幕，像素是 1 倍时的 3.4 倍。第一次测量时 8 倍丢失的帧更多（5.7% 和 5.3%，1 倍时约 2%）。重新检查的结果：

- 单独测量 shader，画满 1080 × 2160 个像素：海岸线 0.3 ms，加上温度 0.4 ms，两张图片混合再加国界 0.5 到 0.6 ms。没有任何内容的 shader 是 0.0 ms。1 倍时是 0.1 到 0.3 ms。这是电脑的显卡，手机的显卡要在真机上看。
- 去掉 shader 的任何一部分（自己的 `atan` 公式、4 次读取的平滑、海岸线），差别都小于测量的误差（约 0.1 ms）。所以没有一个部分值得简化。
- 1 倍和 8 倍轮流测量，各 3 次，电脑很忙。丢失的帧：1 倍是 13.4、11.8 和 13.0%，8 倍是 12.4、7.3 和 9.2%。主线程（中位数约 1 ms）和 render thread（约 1.5 ms）也一样。
- 结论：没有找到 8 倍更慢的原因，所以没有改 shader。电脑很忙时，小的差别可能看不出来，所以第一次的差别也没有被否定。真机上要在 8 倍再看一次（`docs/device-checklist.md`）。

## 地点搜索（2026-12-23 核实）

- `name` 只有 2 个字符时，名称必须完全相同。3 个字符以上时，比较名称的开头。不区分大小写和重音符号。
- `language=en` 找不到任何中文名。`language=zh` 能找到中文名，也能找到拉丁字母的名称。所以输入里有汉字时，不管 APP 是什么语言，都用 `language=zh`。
- 中文名有很多缺口。搜纽约、首尔、台北、大阪、温哥华、伊斯坦布尔：没有结果。搜东京、伦敦、罗马、米兰、开罗：只有别处的小地方。原因是 GeoNames 里只有繁体的名称。
- `/v1/get?id=…&language=…` 用编号查同一个地点，返回另一种语言的名称、省和国家。编号就是 GeoNames 的编号。
- 省和小地方的中文名常常是繁体（"千葉縣"）。Android 自带的 `android.icu.text.Transliterator`（`Traditional-Simplified`，API 29 起）能转成简体，不需要另外的库。
- 数据来自 GeoNames（CC BY 4.0），要署名。
- Natural Earth 的城市表（`ne_10m_populated_places`，版本 5.1.2）有很多错误：英文名或中文名属于同名的另一个地方，有的城市出现两次，有的中文名是繁体。`tools/cities/build.py` 改正它们。
- 它的 GeoNames 编号也有很多错误：布拉格、惠灵顿、蒙得维的亚等 20 多个首都的编号属于另一个大洲的同名小镇。有的城市的位置差 30 到 80 公里，有的国家是错的。所以编号、国家和位置都从 GeoNames 的 `cities500` 取：同一个国家、同一个名称、距离最近。
- 当地的名称来自 GeoNames 的 `alternateNamesV2.zip`（205 MB，只在生成列表时需要）。每个名称有语言，并标明是不是旧的或口语的。`countryInfo.txt` 按重要性列出每个国家的语言，但是也包括少数人的语言，例如美国有西班牙语。
- **Open-Meteo 只认一种写法**（2026-12-24 用真实请求核实）：`成田国际机场` 有结果，`成田國際機場` 没有。`浅草` 有，`淺草` 没有。
- **Android 的 `Traditional-Simplified`（ICU）也会改简体名称里有的字**：阪→坂，氹→凼，乾→干，於→于。所以大阪变成大坂，乾县变成干县。用 GB2312 的全部汉字试过，还会改 15 个字，它们在地名里几乎不出现。转换器的 id 前面可以加一个过滤器，例如 `[^阪氹乾於] Traditional-Simplified`，这些字就不变。

## 手机自己的地名服务（`android.location.Geocoder`）

- Android 只有一个入口。后面是谁，由手机决定：有 Google 服务的手机是 Google，GrapheneOS 是它自己的服务，AOSP 的模拟器没有。`Geocoder.isPresent()` 说有没有。所以 APP 不看手机的品牌，也不看系统的名称。
- 在有 Google 的模拟器上实测（2026-12-30）：手机刚启动时，第一次的回答是 `onError`，过一会儿再问就有正确的回答。所以 APP 停 1 秒后再问一次。准备好以后，一次回答不到 0.1 秒。
- GrapheneOS 从 2025 年 8 月的版本开始有自己的服务，它把请求转给 OpenStreetMap 的 Nominatim（[发布说明](https://discuss.grapheneos.org/d/24736-grapheneos-version-2025080600-released)）。论坛上有人说它默认是关闭的，要在系统设置里打开（[讨论](https://discuss.grapheneos.org/d/32906-geocoder-setting-grapheneos-server-or-openstreetmaps)）。**没有在真的 GrapheneOS 上核实**，见 `docs/device-checklist.md`。
- 没有服务，或者服务没有回答时，APP 用自己的城镇列表（`assets/towns.tsv`，来自 GeoNames 的 `cities500`，1000 人以上，139,747 个），写"某某附近"。文件的第一行是每一度纬度的开始位置，所以只读需要的部分：在模拟器上约 0.04 秒，读完整个文件要约 1.9 秒。第 4 列是行政区的编号，只有可能属于某个大城市的 9,312 个城镇才有。第 5 列是国家或地区的代码。只有 5 列的行不是城镇，只用来判断边界（`docs/03-data-sources.md`）。

## Android 13 不能连接 ECMWF

2026 年 12 月在 API 33 的模拟器上发现：`data.ecmwf.int` 的证书来自 HARICA TLS ECC Root CA 2021，那个系统的证书列表里没有它，所以每次都用 GitHub 的备用图片。Android 14 到 17 的模拟器都有它。真实的 Android 13 手机没有验证。因为这个原因，从 0.1.2 起不支持 Android 13。

## Widget 的图片太大

- 一次更新里所有图片加起来不能超过 1.5 个屏幕（宽 × 高 × 6 字节），否则 `updateAppWidget` 抛出 `IllegalArgumentException`，内容是 `RemoteViews for widget update exceeds maximum bitmap memory usage`。
- Android 用**手机启动时**的屏幕计算这个上限。在 Android 17 的模拟器上实测：把分辨率从 1080×2424 改成 1440×3232，上限仍然是 15,707,520 字节，APP 按新的屏幕画了 17,642,960 字节，所以被拒绝。
- APP 不能问上限是多少。所以被拒绝时，它把图片的内存减半再试，最多 4 次。最后还是不行时，widget 保持原来的样子，APP 继续运行。

## ECMWF 接受连接但是不回答

在模拟器上用一个本地的代理实测（2026-12-30）：代理接受 `data.ecmwf.int` 的连接，然后一直不说话。

- 以前：等 8 秒，停 1 秒，再等 8 秒，然后用 GitHub 的备用图片。从点"地球"到有颜色：20.7 秒。
- 现在：等 8 秒，马上用备用图片。从点"地球"到有颜色：11.4 秒。连接断开或者服务器报错时，仍然再试一次。
