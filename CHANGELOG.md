# Changelog

Versions follow [Semantic Versioning](https://semver.org/). Everything before 1.0.0 is a beta.

Every change is there twice: once in Chinese and once in English, in the same order. The app shows the part in its own language, so
the headings must stay as they are. `scripts/release_info.py` checks this before a release.

## 0.1.6 (2026-12-31)

### 中文

- 主页的温度和降水概率分成上下两个图，靠在一起。
- 折线的高低按屏幕上的几个小时算，温差更清楚。
- 地球仪可以一次下载全部 12 天，以后拖动时不用等。
- 按钮上写着大小，过去的图片不会重复下载。
- 设置里可以改成每次自动下载，默认关闭。

### English

- The home page has one chart for the temperature and one for the chance of rain.
- The line fits the hours on the screen, so differences are easier to see.
- One tap downloads all 12 days of the globe, so dragging never waits.
- The button shows the size, and past pictures are never loaded twice.
- A switch in the settings does it every time; it is off at first.

## 0.1.5 (2026-12-31)

### 中文

- 地球仪的时间条更长：过去 6 天到未来约 5 天半，每 3 小时一张。
- 时间条写明过去、现在和预报。
- ECMWF 连不上时，先用 Google 上完全相同的副本。
- 没有现在的图片时，显示手机里最近的一张，并写明时间。
- 主页的温度折线有以前的 4 倍高，温差看得更清楚。
- 图标改成深蓝色。

### English

- The globe goes from the past 6 days to about 5 and a half days ahead.
- Its slider says what is past, now and forecast.
- When ECMWF is down, an exact copy at Google is used first.
- Without a picture for now, you see the nearest one and its time.
- The temperature line on the home page is four times as high.
- The icon is dark blue now.

## 0.1.4 (2026-12-31)

### 中文

- 地球仪只标 12 个最有名的城市，放大也不增加。
- 你的地点在地球仪上写出名称，并有彩色的框。
- 降水图层也写出每个城市的降水量。

### English

- The globe shows only 12 famous cities, also when you zoom in.
- Your own places have their names on the globe, in a coloured frame.
- The precipitation layer shows the amount for each city, too.

## 0.1.3 (2026-12-31)

### 中文

- 放大地球仪，能看到更细的气温和降水。
- 地球仪标出国界、世界主要城市和那里的气温。
- 设置里有"历史预警"，显示最近 10 条。
- 天气页面的风、湿度等改成一张清楚的表。
- 标题更大，说明更短，出行气候先显示全年。
- 新的图标：太阳、云、雨和雪。

### English

- Zoom into the globe to see finer temperature and precipitation.
- The globe shows borders, and the large cities with their temperatures.
- "Past alerts" in the settings lists the last 10.
- Wind, humidity and the others are now one clear table.
- Larger titles, shorter notes, and trip climate opens with the whole year.
- A new icon: sun, cloud, rain and snow.

## 0.1.2 (2026-12-31)

### 中文

- 从这个版本开始，需要 Android 14 或更新的系统。Android 13 不能安装它，因为在测试里它连不上地球仪的数据来源。
- 天气页面的云动得快多了，看一眼就能看出来：风很小时约 35 秒飘过一个屏幕，风很大时约 10 秒。以前要 1 到 4 分钟。雾也快了一些。刷新后风变了，云也不会突然跳动。
- Widget 上写着这是哪里的天气，例如"巴黎 · 小雨"。只写城市，不写街道。名称太长、放不下时，写它的开头，例如"Boulogne-Bill…"。很小的 widget 没有名称。没有定位权限时，widget 显示第一个保存的地点。
- 当前位置在每一种手机上都有名称。手机自己不知道时（例如没有 Google 服务，或者没有网络），写最近的城镇或它所在的大城市，例如"巴黎附近"。在国界旁边，它可能写成对面的城镇。APP 自带全世界约 14 万个城镇的列表，所以不需要网络，也不会发送你的位置。安装包因此大了约 2 MB。
- 改正了一个错误：手机换了城市以后，当前位置有时一直写着以前那个城市的名称。更新以后，APP 会重新查一次它的名称。
- 改正了一个崩溃：桌面上有大的 widget 时，把屏幕的分辨率调高，然后打开 APP，它会崩溃。现在这时 widget 的图片稍微不清楚一点，但是不会崩溃。
- Widget 没有天气可显示、正在加载时，有一个转动的圆圈和"正在加载…"。很小的 widget 可能只有圆圈。没有拿到天气时，变回"点击刷新"。
- 地球仪直接从欧洲中期天气预报中心（ECMWF）取数据，在手机上做成图片，所以总是最新的预报。以前要等 GitHub 做好图片，经常晚几个小时。ECMWF 连不上时，仍然用 GitHub 上的图片。
- 点地球页面最下面的说明，可以看到数据从哪里来，怎么到手机，以及连不上时会怎样。
- 设置里可以关掉地球仪的自动更新。关掉以后，它显示上次保存的预报，你可以在地球页面上点"更新"。
- 每张卡片和每个小区块的标题大了一点。
- 地球页面写明数据从哪里来、每天更新几次，以及这次的预报从什么时候开始，用手机的时间。每个时间都有日期，例如"12月30日 13:00"，不写"今天"。没有拿到新的预报时，它写明原因，例如没有网络，或者连不上数据来源。
- 字体很大、屏幕很窄时，地球页面的说明、日期和点开的坐标不会在词或数字的中间换行。
- 桌面图标下面的名称改成"天气"，英文是 Weather，这样写得下。APP 的全名没有变。

### English

- This version needs Android 14 or later. It cannot be installed on Android 13, which could not connect to the source of the
  globe in our tests.
- The clouds on the weather page move much faster, so you can see it at a glance: about 35 seconds for the whole width with little wind,
  and about 10 in a storm. It was 1 to 4 minutes before. Fog is a bit faster too. When a refresh brings another wind, the clouds do not jump.
- The widgets say where their weather is, such as "Paris · Light rain". Only the town, never the street. A long name without
  room is shortened to its beginning, such as "Boulogne-Bill…". Very small widgets have no name. Without the permission for the location, the
  widgets show the first saved place.
- The current location has a name on every phone. When the phone does not know it, for example without Google services or without a connection,
  it says the nearest town or the large city around it, such as "Near Paris". Beside a border it can be a town on the other side. The app has its own list of about 140,000 towns, so this needs no connection and your position
  is not sent. The app is about 2 MB larger for it.
- Fixed: after the phone had moved to another town, the current location sometimes kept the name of the town before. After the update, the app
  looks for this name once more.
- Fixed: with a large widget on the home screen, the app crashed after you had chosen a higher resolution for the screen. Now the pictures of the
  widget get a little less sharp instead.
- A widget without weather shows a turning circle and "Loading…" while it is looking for some. Very small ones may only have the circle. When
  there is no answer, it says "Tap to refresh" again.
- The globe gets its data directly from the European weather centre (ECMWF) and makes its pictures on the phone, so it always has the newest
  forecast. Before, it had to wait for pictures from GitHub, which often came hours later. They are still there for when ECMWF does not answer.
- Tap the lines at the bottom of the globe page to read where the data comes from, how it gets to your phone, and what happens without a
  connection to the source.
- You can switch off the automatic updates of the globe in the settings. Then it shows the last saved forecast, and you can tap "Update" on the
  globe page.
- The titles of all cards and sections are a little larger.
- The globe page says where its data comes from, how often it is updated in a day, and when this forecast begins, in the time of the phone.
  Every time has its date, such as "Dec 30 13:00", and not "Today". When there is no new forecast, it says why, for example that there is no
  connection, or that the source cannot be reached.
- With very large letters on a narrow screen, the notes on the globe page, the dates and the coordinates of a tapped place are not broken inside of a
  word or a number any more.
- The name below the icon on the home screen is now Weather, or 天气 in Chinese, so there is room for it. The full name of the app is the same.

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
