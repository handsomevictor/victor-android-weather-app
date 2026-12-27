# Changelog

Versions follow [Semantic Versioning](https://semver.org/). Everything before 1.0.0 is a beta.

Every change is there twice: once in Chinese and once in English, in the same order. The app shows the part in its own language, so
the headings must stay as they are. `scripts/release_info.py` checks this before a release.

## 0.1.1 (2026-12-27)

### 中文

- 手机为了节省内存关掉过桌面时，离开 APP 也会正常滑出去：旁边没有黑色，APP 也不会缩小。桌面几秒之前才被关掉时，APP 可能要等几秒才滑出去。
- 地点列表和搜索结果里，地区和国家的名称不会在词的中间换行，例如 Auvergne-Rhône-Alpes。一个词放不下时，字会小一点。
- 已知问题：如果 Android 正好在你离开 APP 的那一刻关掉桌面，或者刚刚关掉桌面而且手机非常忙，APP 旁边仍然可能是黑色或白色，APP 也可能又回到屏幕上。

### English

- Leaving the app also slides it out when the phone had closed the home screen to save memory: nothing black beside it, and the app
  does not get smaller. If that happened only a few seconds ago, it can take a few seconds until the app slides out.
- In the list of places and in the search, the names of regions and countries are not broken inside of a word any more, such as
  Auvergne-Rhône-Alpes. When a word is too wide, the letters get a little smaller.
- Known problem: if Android closes the home screen in the very moment in which you leave the app, or has just closed it and the phone is
  very busy, it can still be black or white beside the app, and the app may come back.

## 0.1.0 (2026-12-27)

### 中文

- 四个页面：天气、出行气候、地球和设置。中文和英文，可以在 APP 里切换。
- 主题：跟随手机、浅色或深色。桌面 widget 总是跟随手机。
- 字体大小：小、标准、大或特大，叠加在手机的字体大小上。桌面 widget 只跟随手机。
- 单位：摄氏度或华氏度，km/h、m/s 或 mph，毫米或英寸。所有页面和 widget 马上改变。
- 返回时，页面跟着手指向左或向右滑出去。离开 APP 时也一样。在 Android 13 上，松手之后才滑出去。
- 天气预报来自 Open-Meteo。保存过的天气立即显示，没有网络时也能看。
- 定位由 Android 自己完成，不需要 Google Play Services。位置只精确到约 1 km。
- 天气页面：现在的天气，一句话说明什么时候下雨，可以滚动到 48 小时的图表，16 天预报，还有风、湿度、日出日落、紫外线、气压和能见度。下拉可以刷新。
- 图表下面写真实的时间，例如“14时”，图例说明哪条是温度、哪个是降水概率。预报的每一天写日期，不写星期几，降水概率有自己的一列。
- 天气页面的背景是会动的天空，和外面的天气一样：小雨下得小，大雨下得大，还有雪、云、雾、太阳、星星和闪电。手机省电时它不动，设置里可以关掉它。
- 天气页面还有第 3 到第 6 周的趋势（比往年暖、冷、湿还是干），以及去年今天的气温。
- 每个地点有自己的一页，左右滑动切换。每个地点有自己的时间、自己的刷新和自己的错误提示。
- 地点页面：最多添加 20 个地点，可以排序，删除之后可以撤销。
- 用中文和英文搜索地点。7,000 多个城市不需要网络就能找到，更小的地方需要网络。
- 三个桌面 widget。背景是现在的天空，有天气图标、最高和最低温、什么时候下雨、体感和风，每小时有图标和降水概率。越大内容越多，最大的还有后面几天。点它就打开它显示的那个地点。也可以使用系统的颜色。
- Widget 每 30 分钟刷新一次，也可以改成每小时或每两小时。快要下雨时更频繁，网络恢复时也会刷新。数据超过 3 小时变灰，超过 12 小时消失。设置里可以看到最近十次后台刷新。
- 法国的官方天气预警直接来自 Météo-France，不需要 key。这个来源不可用时，APP 自动使用另一个来源。海边的地点还有海浪和海水淹没的预警。
- 很多其他国家的官方预警来自 KDE 的公共预警服务器，标为“尽力而为”。
- 预警的通知，每个级别有一个 channel。新的预警和变严重的预警会响，同一个预警不会响两次。APP 每 15、30 或 60 分钟查看一次，并在 Météo-France 固定的发布时间之后马上查看。
- 一个地点的预警在它的页面最上面，天气没有加载成功时也会显示。每个预警有自己的一页，显示官方的原文。另一页显示预警是不是及时到达。
- 可选的 Météo-France key：可以添加、测试和删除，在手机上加密保存。有了它，还会显示最近的法国气象站的实测数据。
- 出行气候：一个地方在任何一个月通常是什么天气，来自最近三个完整的年份。气温、雨、雪、风和白天的长度，每一年的每一天，最好和最差的年份。
- 两个或三个地点可以并排比较，图表跟着手指显示数值。每个地点只下载一次，之后不需要网络。
- 地球仪：用手指转动，最多放大 8 倍，看未来 48 小时的气温或降水。时间平滑地变化。某个时间的图片正在加载或者不在手机上时，会用文字说明。保存的地点显示在上面。点一个地方，就能看到那里的天气，也可以添加它。
- 海岸线在 APP 里，所以地球仪立即出现，不需要网络。地球仪的图片在手机上最多占 50 MB。使用移动网络时，只下载屏幕上的那一张。国界可以在设置里打开。
- 检查更新：APP 每天最多一次查看 GitHub 上有没有新版本，可以关掉。它可以下载新版本、检查签名，并交给 Android 安装。安装之前总是会问你。
- APK 里有一份列表，写着打开 APP 和主要页面需要哪些代码。手机空闲并充电时，Android 提前编译它们。
- 关于页面：版本、隐私、全部数据来源和它们的许可，以及用到的开源库。
- 可以用读屏软件使用：每个按钮有名字，图表、地球和 widget 用句子说出来。
- 已知问题：手机内存不够时，Android 可能会关闭桌面。这之后离开 APP，APP 旁边可能有大约一秒是黑色的，或者 APP 会缩小，而不是滑出去。

### English

- Four pages: weather, trip climate, globe and settings. In Chinese and English, with a switch in the app.
- Theme: like the phone, light or dark. The widgets always follow the phone.
- Font size: small, standard, large or very large, on top of the one of the phone. The widgets only follow the phone.
- Units: Celsius or Fahrenheit, km/h, m/s or mph, millimetres or inches. All pages and the widgets change at once.
- Going back: the page slides out to the side with the finger, and so does the whole app when you leave it. On
  Android 13 it slides out after you let go.
- Forecasts from Open-Meteo. Saved weather is there at once, also without a connection.
- The position comes from Android itself, without Google Play Services, and is rounded to about 1 km.
- Weather page: the weather now, one sentence about when it will rain, a chart that scrolls to 48 hours, 16 days, and wind,
  humidity, sun, UV, pressure and visibility. Pull down to refresh.
- The chart shows real times, such as 14:00, and a legend says what is temperature and what is chance of rain. Every day of the forecast
  has its date instead of the day of the week, and the chance of rain has its own column.
- Behind the weather page is a moving sky, like the weather outside: light rain is light and heavy rain is heavy, and there are snow,
  clouds, fog, sun, stars and lightning. It stands still while the phone saves power, and the settings can switch it off.
- The weather page also has the trend for the weeks 3 to 6 (warmer, colder, wetter or drier than usual) and the temperature of
  this day last year.
- One page for every place, swipe to the side to change it. Every place has its own time, its own refresh and its own errors.
- Places page: add up to 20 places, put them in order, delete them with an undo.
- Place search in Chinese and English. More than 7,000 cities are found without a connection, smaller places with one.
- Three home screen widgets. Behind them is the sky of the current weather, and they have weather icons, high and low, when it will rain,
  feels like and wind, and an icon and the chance of rain for every hour. The larger they are, the more they show, up to the next days.
  A tap opens the place that they show. They can also use the system colours.
- The widgets refresh every 30 minutes, or every hour or two hours if you like, more often before rain, and when the network is back.
  Old data turns grey after 3 hours and disappears after 12. The settings show the last ten refreshes in the background.
- Official weather alerts for France, directly from Météo-France and without a key. When this source does not work, the app uses
  another one by itself. Places near the coast also get the alerts for waves and flooding from the sea.
- Official alerts for many other countries, from the public alert server of KDE. They are marked as best effort.
- Notifications for alerts, one channel for each level. An alert makes a sound when it is new or gets worse, and never twice. The
  app looks for alerts every 15, 30 or 60 minutes and shortly after the times at which Météo-France publishes.
- The alerts of a place are at the top of its page, also when the weather could not be loaded. Each alert has a page with the
  official text. Another page shows whether the alerts arrive in time.
- An optional key of Météo-France can be added, tested and deleted. It is encrypted on the phone. With it, the app also shows
  measurements of the nearest French weather station.
- Trip climate: what any month is usually like at any place, from the last three full years. Temperature, rain, snow, wind and
  daylight, every single day of each year, and the best and the worst year.
- Two or three places can stand side by side, in charts that follow the finger. Every place is downloaded once and then works
  without a connection.
- Globe: turn it with a finger, zoom in up to 8 times, and see the temperature or the precipitation of the next 48 hours. The time
  runs smoothly, and a text says when the picture for a time is still loading or not on the phone. The saved places are on it. A tap
  on any place shows the weather there and can add it.
- The coast lines are part of the app, so the globe is there at once and without a connection. Its pictures take at most 50 MB on
  the phone, and mobile data is only used for the one on the screen. Borders can be switched on in the settings.
- Updates: once a day at most, the app looks for a new version on GitHub. You can switch that off. It can load the new version,
  check its signature and hand it to Android. You are always asked before anything is installed.
- The APK lists the code that the start and the main pages need. Android compiles it in advance while the phone is idle and charging.
- About page: version, privacy, the sources of all data with their licences, and the open-source libraries.
- Works with a screen reader: every button has a name, and the charts, the globe and the widgets are read as sentences.
- Known problem: when the phone runs out of memory, Android may close the home screen. If you leave the app after that, it can be black
  beside the app for about a second, or the app gets smaller instead of sliding out.
