---
name: Weather
type: app
status: beta
repository: https://github.com/handsomevictor/victor-android-weather-app
---

# Weather

[English](OVERVIEW.en.md)

开源的 Android 天气 APP，没有广告。

不用登录 · 没有服务器 · 数据只在手机里 · 免费

```mermaid
flowchart LR
    A["Open-Meteo<br/>天气"] --> P
    B["Météo-France、KDE<br/>预警"] --> P
    C["ECMWF<br/>全球气温和降水"] --> P
    P[("保存在<br/>手机里")] --> O["页面<br/>widget<br/>通知"]
```

| 功能 | 数据来源 | 来源断了怎么办 |
|---|---|---|
| 天气和 widget | Open-Meteo | 显示上次保存的 |
| 预警 | 法国 Météo-France，其他国家 KDE | 法国有备用来源 |
| 出行气候 | Open-Meteo 的历史数据 | 下载过的仍然能看 |
| 地球仪 | ECMWF | 换成 Google 上的副本，再换成 GitHub 上的备用图 |
| APP 更新 | GitHub | 下次再查 |

技术：Kotlin、Jetpack Compose。

## 特色

- **不经过别人的服务器**：手机直接问天气机构，也不依赖 Google 服务。
- **官方预警**：同一条只提醒一次，变严重时才再提醒。
- **出行气候**：回答"3 月去冰岛怎么样"，还能比较两三个地方。
- **地球仪**：转动、放大，看全球过去 6 天到未来 5 天多的气温和降水。可以一次下载全部，拖动时不用等。
- **没有网络也能打开**：页面和 widget 先读手机里保存的数据。

## 难点

| 难点 | 怎么解决 |
|---|---|
| 没有服务器，就没有人能把预警推给手机 | 手机自己定时查：平时每 30 分钟，有橙色或红色预警时每 15 分钟。所以可能晚一些 |
| 全球的数据很大，地球仪又要转得顺 | 平时用粗的图，放大后才下载正在看的那张细图。画面由显卡计算 |
| 要及时，又要省电 | 后台只做很小的请求，时间由系统安排。动画只在打开 APP 时运行 |
| 没有 Google 服务时，手机可能查不到地名 | 换成 APP 自带的城镇列表 |

更多：[`docs/`](docs/)
