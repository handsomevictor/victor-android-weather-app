# 03 数据源

所有 endpoint 和参数名都以官方文档为准。核实的结果在 `docs/api-notes.md`，真实的响应样本在 `app/src/test/resources/fixtures/`。

## 1. Open-Meteo（主数据源）

- 文档：<https://open-meteo.com/en/docs>
- 不需要 API key。
- 免费额度（非商业用途）：每天 10,000 次，每小时 5,000 次，每分钟 600 次。
- 注意：一次请求如果变量多于 10 个，或时间跨度长于约 1 到 2 周，会按多次计算。
- 许可：数据 CC BY 4.0，必须署名。免费 API 只允许非商业用途。`README.md` 里要说明这一点。

### 1.1 预报

`GET https://api.open-meteo.com/v1/forecast`

需要的数据：

- `current`：温度、体感温度、天气代码、是否白天、风速、风向、阵风、湿度、降水、气压。
- `hourly`：温度、降水概率、降水量、天气代码。至少 48 小时。
- `minutely_15`：降水量。用于"几点开始下雨"。在法国它来自 AROME 模型。
- `daily`：最高温、最低温、天气代码、最大降水概率、降水量、日出、日落、紫外线指数最大值。
- 参数：`forecast_days=16`，`timezone=auto`。
- 模型选择用默认的 best match。它会自动为每个地点选最高分辨率的模型（法国是 Météo-France AROME）。

把一个地点的预报合并成**一次请求**。Widget 刷新时只请求 widget 需要的字段（current，24 小时 hourly，9 小时的每 15 分钟雨量，7 天 daily），这样请求更小（约 3 KB，完整的约 20 KB）。多要的小时和天数让 widget 在没有网络的 12 小时里仍然是满的。

### 1.2 历史数据

- 再分析数据（ERA5 等，1940 年至今）：`GET https://archive-api.open-meteo.com/v1/archive`
- 历史预报（2022 年至今，高分辨率模型）：`GET https://historical-forecast-api.open-meteo.com/v1/forecast`

规则：出行气候功能需要过去 3 年的日数据。用 archive API（实测一整年不到 5 秒）。不用历史预报 API：它一整年要 147 秒，不适合手机。

日变量：最高温、最低温、平均温、降水量、降雪量、最大阵风、日照时长、白昼时长。积雪深度用 hourly 变量取每日最大值。

archive 最近几天的数据如果是空值，从预报 API 的 `past_days` 取。

### 1.3 季节预报

- 文档：<https://open-meteo.com/en/docs/seasonal-forecast-api>
- 基于 ECMWF EC46 和 SEAS5，分辨率约 36 km。
- 只用它显示"未来第 3 到 6 周，温度和降水相对常年的偏差"。
- 如果不可用，就不显示这一块。

### 1.4 地点搜索

`GET https://geocoding-api.open-meteo.com/v1/search?name=…&count=10&language=zh`

- `language` 跟随 APP 的语言。
- 保存：名称、国家、一级行政区、纬度、经度、时区。
- 反向地理编码（坐标 → 城镇名）：Open-Meteo 没有。按这个顺序：
  1. Android 的标准接口 `Geocoder`。它后面是手机上装的服务：有 Google 时是 Google，GrapheneOS 是它自己的服务（用户要先打开它）。APP 不检查手机的牌子和系统的名称，只问"有没有这个服务"。最多等 5 秒。
  2. 没有服务、没有打开、没有网络、太慢、回答不对时：自带的城镇列表（`assets/towns.tsv`），写"巴黎附近"。它有全世界 1000 人以上的约 14 万个城镇，来自 GeoNames，由 `tools/cities/towns.py` 生成。不需要网络，也没有人知道你的位置。
  3. 50 公里内没有城镇时（例如海上）：显示"当前位置"。
  - 哪些回答不对：没有字母的名称，离这个位置超过 50 公里的地址。
  - 选城镇时看它的大小：在巴黎的中间，旁边一个小城镇的中心可能更近，但是人们说"巴黎"。距离除以城镇的半径（由人口算出），最小的是答案。如果它是一个大城市的一部分，并且位置在大城市的里面（小于半径的一半），就写大城市："上海"，不写"浦东"。
  - "一部分"的意思是两个地方在同一个行政区里（GeoNames 的 admin1 和 admin2，列表的第 4 列）。所以布拉柴维尔不会写成河对面的金沙萨，佛山不会写成广州。用 3043 个较大城镇的中心算过：135 个写成大城市，都在同一个国家，大多数是它的区。少数是紧挨着的独立城市，例如圣保罗旁边的 Guarulhos。
  - 国界和地区的边界：列表不知道边界在哪里，但是每一行有国家或地区的代码（香港和澳门有自己的）。边界两边 30 公里内，它还有 8,794 个没有名称的点，例如市区和很小的村子，只用来判断这里属于谁。如果另一个国家或地区最近的点，比这个国家最近的点近得多（不到 0.4 倍的距离），就只在那边选。所以香港机场是"香港附近"，不是深圳。
  - 这个规则用 GeoNames 的全部 24 万个地点算过，每次都不看这个地点自己。边界旁边有 40,419 个：529 个改对，49 个改错，其他不变。仍然写成对面城镇的有 2,593 个，例如罗湖口岸写深圳。要更准确，就需要真正的边界线。
  - 一个名称只属于查它时的那个位置。查名称要几秒，手机在这期间换了地方时，这个名称不保存。
  - "巴黎附近"不写是哪个国家。原因：最近的城镇可能在国界的另一边，而预警按国家来找。
  - 省电：只在还没有名称、移动超过约 2 公里、换了语言时问一次。"巴黎附近"不算有名称，所以每次刷新都再问一次手机的服务。准确的名称不会被"附近"代替。

### 1.5 天气代码

Open-Meteo 用 WMO weather code。写一个映射表：code → 图标 + 中文名 + 英文名。图标自己画（简单的线条图标，和设计稿一致）。白天和夜晚用不同的图标。

## 2. Météo-France（法国的官方数据）

- 门户：<https://portail-api.meteofrance.fr>
- 免费。需要注册账号，订阅要用的 API，生成 API key。请求头是 `apikey: <key>`。
- 门户有 6 个类别：Vigilance、Avertissement（Warning）、Climatologie、Observation、Données Publiques（Open data）、Prévision（Forecast）。
- **免费的 API 在"Données Publiques（Open data）"类别里。** 它们的 endpoint 都以 `/public/DP…` 开头（例如 `DPVigilance`、`DPObs`）。其他 5 个类别里可能有收费的或只给机构用的 API。这个 APP 必须完全免费，所以只使用确认免费的 API。
- 这个 APP 用其中两个：Vigilance（2.1）和观测（2.2）。其他的 API 和不用它们的原因见 2.3。
- 所有对 Météo-France 的请求都经过限流器。
- 认证：门户提供两种凭证。APP 使用 **API key** 类型（请求头 `apikey`）。不使用 OAuth2 token，因为它最多只有 1 小时有效，需要用应用凭证不断刷新。
- 一个 key 对生成它之前订阅的所有 API 有效。所以设置页只有**一个** key 输入框，和一个"测试连接"按钮。测试的结果显示在同一个页面，Vigilance 和观测分开列出。
- Key 可能会过期，订阅本身也有有效期。收到错误时停止对这个 API 的自动请求，不要无限重试，并在设置页说明原因：
  - 401：key 无效或已过期，请重新生成。
  - 403：这个 key 没有订阅这个 API。先订阅，再重新生成 key。
- Key 失效时，预警继续从不需要 key 的来源得到。所以不需要发 notification。

### 2.1 Vigilance（官方预警）

来源的顺序（原则：安装后不需要 key 就能用）：

1. **默认**：Météo-France 在 data.gouv.fr 上的公开存档。不需要 key。内容和 API 是同一份公报。没有实时保证。
2. 存档不可用或太旧时：有 key 用下面的 API，没有 key 用 KDE 的服务器（见第 3 节）。

同一时间只用一个来源。换来源时不能重复提醒。"推送诊断"页写明当前用的是哪一个。


- 已知的 endpoint：
  `GET https://public-api.meteofrance.fr/public/DPVigilance/v1/cartevigilance/encours`
- 返回当前的 Vigilance 地图数据：每个区域、每种现象（风、雨、雷暴、雪和冰、洪水、高温、低温、雪崩、海浪）的颜色等级（绿、黄、橙、红），以及时间段。
- 区域粒度：96 个省，加 25 个沿海区域。2026 年 9 月起的"省以下"细化没有进入公开数据，只画在网站、APP 和 PDF 上。沿海的地点要同时查省和沿海区域。
- 官方地图每天至少在 06:00 和 16:00（法国时间）更新两次，有情况时随时更新。有用户报告：API 上的数据可能比网站晚几分钟。见 `06-notifications.md` 的处理方法。
- 许可：Licence Ouverte / Open Licence 2.0。署名在 `NOTICE` 和"关于"页。

API key 是可选的。用户想用时，在设置页输入自己的 key。"测试连接"按钮用这个 key 发一次真实的请求，并显示成功或失败的原因。没有 key 时，只有气象站观测功能关闭（当前温度改用模型值），设置页有说明和注册链接。法国的预警和其他功能不受影响。

### 2.2 观测数据（真实气象站，只在法国）

- 用途：让"现在的温度、风、降水"来自真实的测量，而不是模型的估计。法国有 2,000 多个气象站，每 6 分钟更新一次。
- Endpoint 必须带 `v2`（不带版本号的路径是已宣布停用的 v1）：
  - 气象站列表：`GET https://public-api.meteofrance.fr/public/DPObs/v2/liste-stations`
  - 一个气象站的 6 分钟观测：`GET …/public/DPObs/v2/station/infrahoraire-6m?id_station=<8 位编号>&format=geojson`
  - 一个气象站的每小时观测：`GET …/public/DPObs/v2/station/horaire?…`
- 数据只保留最近 24 小时。它不能用来做历史统计。
- 做法：下载并缓存气象站的列表（7 天）。对每个法国的地点，找最近的、有温度观测的气象站。规则见 `02-architecture.md` 的"当前实况的来源"。
- 6 分钟的降水观测可以回答"现在是不是正在下雨"。把它用在主界面的降雨句子里：气象站测到降水时，句子以"正在下雨"开头。
- 不是每个气象站都测所有的变量。缺少某个变量时，这个变量用 Open-Meteo 的值。
- 耗电：每次 widget 刷新只多一个小的请求。

### 2.3 门户上的其他 API（现在不用）

| 类别 | 是什么 | 判断 |
|---|---|---|
| 预报模型（AROME、ARPEGE、AROME 即时预报） | 模型的原始网格数据（GRIB2 等格式） | 不用。Open-Meteo 已经把同样的模型数据转换成了按地点查询的 JSON。在手机上直接解析网格文件又重又耗电。 |
| 雷达 | 降水雷达的拼图，每 5 分钟一次 | 现在不用。文件大，格式复杂，不适合在手机上直接处理。可以作为地球仪降水层以后的选项。 |
| 气候数据（Climatologie） | 气象站的历史观测 | 现在不用。出行气候功能用 Open-Meteo 的历史数据，因为它全球统一。以后可以用它提高法国境内的准确度。它可能是先下订单、再取文件的异步方式。 |
| Avertissement（Warning） | 雪崩和森林火险的警告 | 不用。它不是 APIC（按市镇发布的实时强降水警告）。APIC 不在门户上，也不对个人开放。 |
| 其他（例如海浪、专门的预报产品） | | 不用。 |

## 3. 其他地区的预警

评估过两个来源。只实现条款允许的方案，结果见 `docs/api-notes.md`。

1. **MeteoAlarm**（EUMETNET，欧洲各国官方预警的汇总）。每个国家有 Atom/CAP feed，例如 `https://feeds.meteoalarm.org/feeds/meteoalarm-legacy-atom-france`。
2. **FOSS Public Alert Server**（<https://alerts.kde.org>）。它汇总了全球 200 多个官方 CAP 预警源，并且支持通过 UnifiedPush 做真正的推送。APP 用它，细节见 `docs/api-notes.md`。

预警模块用统一的接口：

```kotlin
interface AlertSource {
    val id: String
    fun covers(place: Place): Boolean
    suspend fun fetch(place: Place): List<Alert>
}
```

法国的地点用 Vigilance。其他地点用 KDE 的 FOSS Public Alert Server，界面上标明"尽力而为"。没有源覆盖的地点，界面上写明"此地区没有官方预警数据"。

## 4. 地球贴图

- 来源：ECMWF open data（IFS，0.25°，放大后 0.1°，CC-BY-4.0）。
- APP 直接向 `data.ecmwf.int` 请求需要的部分，在手机上做成图片。请求里没有位置。
- 第二个来源：Google Cloud 上完全相同的副本（ECMWF 自己的开放数据项目的一部分，不需要账号）。ECMWF 有问题时用它，超过约 4 天的旧数据也从它取。
- 备用：本仓库的 GitHub Actions 用同样的数据生成同样的 PNG，发布到 GitHub Pages。
- 详见 `08-globe.md`。

## 5. RainViewer（可选，实时雷达层）

- 文档：<https://www.rainviewer.com/api.html>
- 免费，不需要 key，只允许个人和教育用途。
- 2026 年 1 月起的限制：只有过去的雷达图，最大 zoom 7，每 IP 每分钟 100 次请求。
- 只在地球仪的后续步骤里考虑。见 `08-globe.md`。

## 6. 底图数据

- 海岸线和国界：Natural Earth（public domain）。用 110m 精度。国界默认显示，设置里可以关掉。

## 署名（"关于"页和 `NOTICE` 文件必须有）

- Weather data by Open-Meteo.com（CC BY 4.0），并列出它使用的模型来源（Météo-France、ECMWF、DWD、NOAA 等）。
- Vigilance data: Météo-France。
- Globe data: ECMWF open data（CC-BY-4.0）。用 ECMWF 要求的完整署名，见 `08-globe.md`。
- 其他实际使用了的源。
