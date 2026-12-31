# Victor 天气 / Victor Weather

[中文](#中文) · [English](#english)

## 中文

一个开源的 Android 天气 APP。桌面 widget 优先。没有广告，没有账号，没有统计，不需要任何 key。

**状态：0.x，beta。** 还没有在很多手机上用过。每个版本的变化见 [`CHANGELOG.md`](CHANGELOG.md)。

功能：

- 三个桌面 widget，从 2×1 到 4×4。背景是现在的天空，越大内容越多：每小时的温度曲线和降水概率、体感、风、日落、后面几天。
- 多个地点。每个地点有现在的天气、未来 8 小时（可以滑到 48 小时）、16 天预报、什么时候下雨，以及第 3 到第 6 周的趋势。
- 天气页的背景是会动的天空：小雨、大雨、雪、云、雾、太阳、星星和闪电，和外面的天气一样。可以关掉。
- 官方天气预警的通知。法国使用 Météo-France 的数据，其他地区尽力而为。
- 出行气候：一个地方在某个月通常是什么天气，来自最近三个完整年份的数据。可以并排比较两个或三个地点。
- 可以转动和放大的地球仪，显示全球过去 6 天到未来约 5 天半的气温和降水，每 3 小时一张，可以一次下载全部，并标出你的地点和 12 个有名的城市。
- 中文和英文。深色和浅色。四种字体大小。公制和英制单位。
- 在 APP 里检查和安装新版本。

不依赖 Google Play Services，所以可以在 GrapheneOS 上使用。

它怎么工作、数据从哪里来，见 [`OVERVIEW.md`](OVERVIEW.md)，只有一页。

### 截图

| 天气，浅色 | 天气，深色 | 出行气候，两个地点 | 地球仪，气温 | 地球仪，放大看降水 | 桌面 widget |
| --- | --- | --- | --- | --- | --- |
| ![天气页面，浅色主题，背景是下着小雨的夜空：罗马，14°，小雨](docs/images/weather-light-zh.webp) | ![天气页面，深色主题，背景是多云的夜空：伦敦，6°，阴](docs/images/weather-dark-zh.webp) | ![出行气候：伦敦和东京全年的气温和降水](docs/images/climate-zh.webp) | ![地球仪：气温和主要城市](docs/images/globe-zh.webp) | ![放大的地球仪：欧洲的降水，标出保存的伦敦和罗马](docs/images/globe-close-zh.webp) | ![桌面上的三个 widget，背景是现在的天空：伦敦，6°，毛毛雨](docs/images/widgets-zh.webp) |

2026 年 12 月在 Android 17 的 emulator 里截图，都是当时的真实天气。状态栏是 Android 的演示模式。

### 安装

需要 Android 14（API 34）或更高版本。

1. 在手机的浏览器里打开 [Releases](https://github.com/handsomevictor/victor-android-weather-app/releases)，下载最新的 `weather-v….apk`。
2. 打开它。Android 会问一次，是否允许浏览器安装应用。

以后的新版本可以在 APP 的设置里检查和安装。

### 隐私

APP 不收集任何数据，没有自己的服务器。你的位置先降低到大约 1 公里的精度。它只发给天气数据源，以及手机自带的地名服务。

APP 每天最多一次在 GitHub 上查看有没有新版本。可以在设置里关掉。

### 自己构建

需要一台 Apple 芯片的 Mac。所有工具都下载到这个文件夹的 `.toolchain/` 里，不改动电脑上的其他东西。

```bash
scripts/setup-toolchain.sh base
scripts/setup-toolchain.sh sdk
source scripts/env.sh
./gradlew assembleDebug
```

APK 在 `app/build/outputs/apk/debug/`。用其他系统时，安装 JDK 21 和 Android SDK，再直接运行 `./gradlew assembleDebug`。

`./gradlew assembleRelease` 得到一个没有签名的 APK。怎么签名和发布，见 [`docs/release-setup.md`](docs/release-setup.md)。`scripts/make-profiles.sh` 在 emulator 里使用 APP，并重新生成 Baseline Profile。

测试：`scripts/test-quick.sh` 是快速测试。`scripts/test-extensive.sh` 是全部测试，它需要 emulator，先运行 `scripts/setup-toolchain.sh images` 和 `scripts/setup-toolchain.sh avds`。

`tools/` 里的 Python 工具和它们的测试需要 Python 3.13 和 `scripts/setup-toolchain.sh python`。地球仪的图片怎么生成和发布，fork 之后要改什么，见 [`docs/globe-setup.md`](docs/globe-setup.md)。

想参与开发，先读 [`CONTRIBUTING.md`](CONTRIBUTING.md)。

### 数据来源和许可

代码使用 [Apache-2.0](LICENSE) 许可。天气数据来自 [Open-Meteo](https://open-meteo.com/)（CC BY 4.0），它的免费 API 只允许**非商业用途**。如果你想把这个 APP 用于商业，需要自己向 Open-Meteo 购买服务。全部数据来源见 [`NOTICE`](NOTICE)。

## English

An open-source weather app for Android. Home screen widgets come first. No ads, no account, no analytics, and no key needed.

**Status: 0.x, beta.** Not many phones have run it yet. See [`CHANGELOG.md`](CHANGELOG.md) for what each version changes.

Features:

- Three home screen widgets, from 2×1 to 4×4, on the sky of the weather now. The larger, the more they show: a curve of the temperature and the chance of rain by the hour, feels like, wind, sunset, and the next days.
- Several places. Each has the weather now, the next 8 hours (scroll to 48), a 16 day forecast, when it will rain, and the trend for the weeks 3 to 6.
- A moving sky behind the weather, like the one outside: light and heavy rain, snow, clouds, fog, sun, stars and lightning. It can be switched off.
- Notifications for official weather alerts. France uses data from Météo-France, other regions are best effort.
- Trip climate: what the weather in a place is usually like in a given month, from the last three full years. Two or three places can stand side by side.
- A globe that you can turn and zoom, with the temperature and the precipitation all over the world, from the past 6 days to about 5 and a half days ahead, every 3 hours. One tap downloads everything. It shows your own places and 12 famous cities.
- English and Chinese. Dark and light. Four font sizes. Metric and imperial units.
- New versions can be found and installed in the app.

It does not depend on Google Play Services, so it also works on GrapheneOS.

[`OVERVIEW.en.md`](OVERVIEW.en.md) shows on one page how it works and where the data comes from.

### Screenshots

| Weather, light | Weather, dark | Trip climate, two places | Globe, temperature | Globe, precipitation, zoomed in | Home screen widgets |
| --- | --- | --- | --- | --- | --- |
| ![Weather page in the light theme, on a night sky with light rain: Rome, 14°, light rain](docs/images/weather-light-en.webp) | ![Weather page in the dark theme, on a cloudy night sky: London, 6°, overcast](docs/images/weather-dark-en.webp) | ![Trip climate: temperature and rain of a whole year in London and Tokyo](docs/images/climate-en.webp) | ![Globe: temperature and the large cities](docs/images/globe-en.webp) | ![The globe zoomed in: precipitation in Europe, with the saved places London and Rome](docs/images/globe-close-en.webp) | ![The three widgets on the home screen, on the sky of the weather now: London, 6°, drizzle](docs/images/widgets-en.webp) |

Taken in December 2026 in an emulator with Android 17, with the real weather at that time.
The status bar is in the demo mode of Android.

### Install

You need Android 14 (API 34) or later.

1. Open [Releases](https://github.com/handsomevictor/victor-android-weather-app/releases) in the browser of the phone and download the newest `weather-v….apk`.
2. Open it. Android asks once whether the browser may install apps.

After that, the settings of the app can find and install new versions.

### Privacy

The app collects nothing and has no server of its own. Your position is rounded to about 1 km. It is only sent to the weather services, and to the service of your phone that knows the names of places.

Once a day at most, the app looks for a new version on GitHub. You can switch this off in the settings.

### Build it yourself

You need a Mac with Apple silicon. All tools are downloaded into `.toolchain/` in this folder, and nothing else on your computer changes.

```bash
scripts/setup-toolchain.sh base
scripts/setup-toolchain.sh sdk
source scripts/env.sh
./gradlew assembleDebug
```

The APK is in `app/build/outputs/apk/debug/`. On another system, install JDK 21 and the Android SDK, and run `./gradlew assembleDebug` directly.

`./gradlew assembleRelease` makes an APK without a signature. [`docs/release-setup.md`](docs/release-setup.md) (in Chinese) says how it is signed and published. `scripts/make-profiles.sh` uses the app on an emulator and makes the Baseline Profile again.

Tests: `scripts/test-quick.sh` runs the quick tests. `scripts/test-extensive.sh` runs everything. It needs an emulator, so run `scripts/setup-toolchain.sh images` and `scripts/setup-toolchain.sh avds` first.

The Python tools in `tools/` and their tests need Python 3.13 and `scripts/setup-toolchain.sh python`. [`docs/globe-setup.md`](docs/globe-setup.md) (in Chinese) explains how the pictures of the globe are made and published, and what to change in a fork.

To contribute, please read [`CONTRIBUTING.md`](CONTRIBUTING.md) first.

### Data sources and licence

The code is licensed under [Apache-2.0](LICENSE). Weather data comes from [Open-Meteo](https://open-meteo.com/) (CC BY 4.0). Its free API is for **non-commercial use only**. For commercial use you need your own Open-Meteo subscription. All data sources are listed in [`NOTICE`](NOTICE).
