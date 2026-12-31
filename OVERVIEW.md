---
name: Victor Weather
type: app
platform: Android 14+
status: beta
login: none
server: none
database: on the phone
cost: free
licence: Apache-2.0
repository: https://github.com/handsomevictor/victor-android-weather-app
---

# Victor 天气：一页看懂 / Victor Weather at a glance

[中文](#中文) · [English](#english)

## 中文

一个开源的 Android 天气 APP，桌面 widget 优先。给想要干净、准确、没有广告的天气的人用。

### 信息卡

| 问题 | 答案 |
|---|---|
| 在哪里运行 | Android 14 或更高的手机。不需要 Google 服务，所以 GrapheneOS 也可以 |
| 要登录吗 | 不用。没有账号 |
| 有服务器吗 | 没有。手机直接向天气机构要数据 |
| 用户的数据在哪里 | 只在手机上。没有云备份，删除 APP 后就没有了 |
| 数据源有备份吗 | 预警和地球仪有第二个来源。其他的显示上次保存的数据 |
| 需要 key 吗 | 不用。可以选择填一个免费的 Météo-France key，用法国真实气象站的温度 |
| 花钱吗 | 不花钱。所有数据和服务都用免费的 |
| 收集数据吗 | 不收集。位置先降低到大约 1 公里的精度，再发给天气数据源 |
| 怎么更新 | APP 自己在 GitHub 上找新版本，用户点一下才安装 |
| 代码许可 | Apache-2.0。天气数据只能用于非商业用途 |

### 整体的样子

```mermaid
flowchart LR
    subgraph sources["数据来源（都免费）"]
        OM["Open-Meteo<br/>预报、历史、搜索地点"]
        MF["Météo-France<br/>法国的预警"]
        KDE["KDE 预警服务器<br/>其他国家的预警"]
        EC["ECMWF<br/>全球的气温和降水"]
    end
    subgraph github["GitHub（免费）"]
        PAGES["做好的地球图片<br/>只是备用"]
        REL["新版本的 APP"]
    end
    subgraph phone["手机"]
        APP["Weather APP"]
        DB[("手机里的数据库")]
        OUT["页面、widget、通知"]
    end
    OM --> APP
    MF --> APP
    KDE --> APP
    EC --> APP
    EC -.->|"定时"| PAGES
    PAGES -.->|"ECMWF 不回答时"| APP
    REL -->|"每天最多查一次"| APP
    APP --> DB --> OUT
```

虚线是备用的路。

### APP 里面

最重要的一条规则：**页面和 widget 只读手机里的数据库，从不等网络。** 所以打开 APP 时马上有内容，没有网络时也能用。

```mermaid
flowchart TB
    USER["打开 APP、下拉刷新"] --> REPO
    WORK["定时任务<br/>WorkManager"] --> REPO
    REPO["数据的唯一入口<br/>决定从哪里下载"]
    REPO <-->|"限制请求的次数"| NET["网络<br/>OkHttp"]
    REPO --> DB[("数据库<br/>Room")]
    DB --> UI["页面<br/>Jetpack Compose"]
    DB --> WID["桌面 widget<br/>RemoteViews"]
    DB --> NOTE["预警通知"]
```

| 部分 | 用什么 | 为什么 |
|---|---|---|
| 语言 | Kotlin | Android 的标准语言 |
| 页面 | Jetpack Compose、Material 3 | 动画流畅，深色和浅色容易做 |
| Widget | 系统自带的 RemoteViews | 准备一个 widget 只要几毫秒，省电 |
| 保存数据 | Room（天气、地点）、DataStore（设置） | 都是官方的库，都在手机里 |
| 定时任务 | WorkManager | 系统决定什么时候运行，省电 |
| 地球仪 | 显卡程序（AGSL） | 转动和放大时不卡 |
| 图表和天空 | 自己画 | 不用额外的库，APP 更小 |

### 每个功能怎么实现

| 功能 | 怎么实现 | 数据从哪里来 | 来源断了怎么办 |
|---|---|---|---|
| 天气页 | 一次请求拿到一个地点的全部预报，存好再显示 | Open-Meteo | 显示上次的数据和时间 |
| 桌面 widget | 默认每 30 分钟刷新一次。时间由系统显示，总是准的 | Open-Meteo | 保存的预报最多再用 12 小时 |
| 官方预警 | 手机定时检查，和上次比较，有新的或更严重的才通知 | 法国：Météo-France；其他：KDE | 法国换成备用来源。已有的通知不会消失 |
| 出行气候 | 下载最近 3 年每天的天气，在手机上算出平常的样子。每个地点只下载一次 | Open-Meteo 的历史数据 | 下载过的地点不需要网络 |
| 地球仪 | 手机把 ECMWF 的数据变成图，贴在一个球上。放大后下载更细的图 | ECMWF | 换成 GitHub 上做好的图 |
| 搜索地点 | APP 自带约 7,000 个大城市，其他的上网找 | 自带的列表、Open-Meteo | 大城市仍然能找到 |
| 当前位置的名称 | 先问手机自带的地名服务 | 手机、自带的城镇列表 | 显示"巴黎附近" |
| APP 更新 | 下载后检查文件和签名，不对就删除 | GitHub Releases | 下次再查 |

### 一次预警检查

手机没有收到"推送"，是它自己定时去问。所以预警可能晚一些，默认每 30 分钟问一次，严重的时候每 15 分钟。

```mermaid
flowchart TB
    T["到时间了"] --> Q["取最新的官方预警"]
    Q --> OK{"来源回答了吗？"}
    OK -->|"没有"| B["试备用来源<br/>都不行就不变"]
    OK -->|"有"| C{"和上次比较"}
    B -->|"备用来源回答了"| C
    C -->|"新的，或更严重"| N["发通知"]
    C -->|"没有变化"| Z["什么都不做"]
    C -->|"结束了"| X["取消通知"]
```

### 怎么保证质量

- 每次公开发布之前，全部测试自动运行：1,700 多个测试，加上在模拟器里的测试。不通过就不能发布。
- 新版本由 GitHub Actions 从公开的代码做出来，并且签名。手机只接受同一个签名的更新。

想了解更多：[架构](docs/02-architecture.md)、[数据来源](docs/03-data-sources.md)、[预警](docs/06-notifications.md)、[地球仪](docs/08-globe.md)。

## English

An open-source weather app for Android. Home screen widgets come first. For people who want the weather clean, accurate and without ads.

### Fact sheet

| Question | Answer |
|---|---|
| Where does it run? | Phones with Android 14 or later. No Google services needed, so GrapheneOS works too |
| Is there a login? | No. There are no accounts |
| Is there a server? | No. The phone asks the weather services directly |
| Where is the user's data? | Only on the phone. There is no cloud backup, and it is gone when the app is removed |
| Is there a second source? | For the alerts and the globe. Everything else shows what was saved last |
| Is a key needed? | No. A free key of Météo-France is optional, for the temperature of real weather stations in France |
| What does it cost? | Nothing. All data and services are free |
| Does it collect data? | No. The position is rounded to about 1 km before it goes to the weather services |
| How is it updated? | The app looks for new versions on GitHub, and installs one only when the user taps |
| Licence of the code | Apache-2.0. The weather data is for non-commercial use only |

### The whole picture

```mermaid
flowchart LR
    subgraph sources["Data sources (all free)"]
        OM["Open-Meteo<br/>forecast, past weather, search"]
        MF["Météo-France<br/>alerts in France"]
        KDE["KDE alert server<br/>alerts elsewhere"]
        EC["ECMWF<br/>temperature and rain of the world"]
    end
    subgraph github["GitHub (free)"]
        PAGES["Finished globe pictures<br/>only a spare"]
        REL["New versions of the app"]
    end
    subgraph phone["Phone"]
        APP["Weather app"]
        DB[("Database on the phone")]
        OUT["Pages, widgets, notifications"]
    end
    OM --> APP
    MF --> APP
    KDE --> APP
    EC --> APP
    EC -.->|"on a schedule"| PAGES
    PAGES -.->|"when ECMWF is silent"| APP
    REL -->|"once a day at most"| APP
    APP --> DB --> OUT
```

Dotted lines are the spare way.

### Inside the app

The most important rule: **pages and widgets only read the database on the phone. They never wait for the network.** So the app shows something at once, and it also works offline.

```mermaid
flowchart TB
    USER["Opening the app, pulling down"] --> REPO
    WORK["Scheduled work<br/>WorkManager"] --> REPO
    REPO["The only way to the data<br/>decides where to ask"]
    REPO <-->|"limited number of requests"| NET["Network<br/>OkHttp"]
    REPO --> DB[("Database<br/>Room")]
    DB --> UI["Pages<br/>Jetpack Compose"]
    DB --> WID["Home screen widgets<br/>RemoteViews"]
    DB --> NOTE["Alert notifications"]
```

| Part | Made with | Why |
|---|---|---|
| Language | Kotlin | The standard for Android |
| Pages | Jetpack Compose, Material 3 | Smooth motion, and easy dark and light themes |
| Widgets | RemoteViews of Android itself | A widget is ready in a few milliseconds, which saves battery |
| Saved data | Room (weather, places), DataStore (settings) | Official libraries, everything stays on the phone |
| Scheduled work | WorkManager | Android chooses the moment, which saves battery |
| Globe | A program for the graphics chip (AGSL) | Turning and zooming stay smooth |
| Charts and sky | Drawn by the app | No extra library, a smaller app |

### How each feature works

| Feature | How it works | Where the data comes from | When the source is down |
|---|---|---|---|
| Weather page | One request brings the whole forecast of a place. It is saved, then shown | Open-Meteo | Shows the last data and its time |
| Widgets | New data every 30 minutes by default. Android shows the clock, so it is always right | Open-Meteo | The saved forecast lasts for 12 more hours |
| Official alerts | The phone checks regularly, compares with the last time, and only tells what is new or worse | France: Météo-France. Elsewhere: KDE | France has a spare source. Notifications stay |
| Trip climate | Downloads each day of the last 3 years and works out on the phone what is usual. Once for each place | Past weather of Open-Meteo | Places that were downloaded need no network |
| Globe | The phone turns the data of ECMWF into pictures and puts them on a ball. Zooming in loads finer ones | ECMWF | Uses the finished pictures on GitHub |
| Search | The app knows about 7,000 large cities. It looks for the others online | Its own list, Open-Meteo | Large cities are still found |
| Name of the current place | Asks the service of the phone first | The phone, the app's own list of towns | Says "Near Paris" |
| Updates | Checks the file and its signature after the download, and deletes it when something is wrong | GitHub Releases | Looks again later |

### One check for alerts

Nothing is pushed to the phone. It asks by itself. So an alert can be a little late: the phone asks every 30 minutes by default, and every 15 when it is serious.

```mermaid
flowchart TB
    T["It is time"] --> Q["Get the newest official alerts"]
    Q --> OK{"Did the source answer?"}
    OK -->|"no"| B["Try the spare source<br/>or change nothing"]
    OK -->|"yes"| C{"Compare with the last time"}
    B -->|"the spare one answered"| C
    C -->|"new, or worse"| N["Notify"]
    C -->|"the same"| Z["Do nothing"]
    C -->|"over"| X["Remove the notification"]
```

### How the quality is kept

- All tests run by themselves before every public release: more than 1,700, and more in an emulator. When one fails, nothing is released.
- GitHub Actions builds new versions from the public code and signs them. A phone only accepts updates with the same signature.

More, in Chinese: [architecture](docs/02-architecture.md), [data sources](docs/03-data-sources.md), [alerts](docs/06-notifications.md), [globe](docs/08-globe.md).
