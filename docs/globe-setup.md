# 开启地球仪的贴图

地球仪的颜色来自图片。从 0.1.2 开始，APP 先直接向 ECMWF 请求数据，自己做这些图片。GitHub 也自动生成同样的图片，并放到 GitHub Pages 上，作为备用。下面是备用图片的说明。

- 下面的 3 步只需要做一次。
- 全部免费。不需要新的账号，不需要 key，不需要设置任何 secret。
- 在做完之前，地球仪没有备用的图片。ECMWF 和 Google 上的副本都连不上时，它显示上次保存的图片，或者只有海岸线。APP 的其他部分不受影响。

## 第 1 步：打开 GitHub Pages

最好在 push 之前做。否则第一次自动运行会失败，GitHub 会给你发一封邮件。

1. 打开 <https://github.com/handsomevictor/victor-android-weather-app/settings/pages>。从仓库的页面走：**Settings**，再点左边的 **Pages**。
2. 找到 "Build and deployment"。把 "Source" 改成 **GitHub Actions**。
3. GitHub 会推荐几个模板。不用选。需要的文件已经在仓库里。

## 第 2 步：把代码放到 `main`

- 这一步就是 push。
- 需要的文件是 `.github/workflows/globe-textures.yml`。
- 它必须在默认分支（`main`）上。GitHub 只运行默认分支上的定时任务。"Run workflow" 按钮也只在这时出现。

## 第 3 步：手动运行一次

1. 打开 <https://github.com/handsomevictor/victor-android-weather-app/actions/workflows/globe-textures.yml>。从仓库的页面走：**Actions**，再点左边的 **Globe textures**。
2. 点 **Run workflow**。Branch 保持 `main`。再点一次绿色的 **Run workflow**。
3. 等到 `build` 和 `publish` 都有绿色的勾。
4. 打开 <https://handsomevictor.github.io/victor-android-weather-app/globe/manifest.json>。看到一页以 `"schema"` 开头的文字，就成功了。
5. 打开 APP 的地球仪。球面上出现颜色。

## 以后

你不需要做任何事。

- 它每天自动运行 4 次：00:47、07:47、12:47、19:47 UTC。这是 ECMWF 发布新的预报之后 13 到 20 分钟。
- GitHub 很忙的时候，运行会晚一些，偶尔会少一次。下一次运行会补上。
- 新的图片替换网站上旧的图片。图片不进 git，所以仓库不会变大。

**怎么看它是否正常：**

- 在 APP 里：地球仪显示数据的时间。数据超过 24 小时，APP 会提示。
- 在浏览器里：打开第 3 步的 manifest。`"run"` 是 ECMWF 开始计算的时间。正常时它比现在大约早 7 到 14 小时。
- 在 GitHub 上：第 3 步的页面列出每一次运行。

## 出错的时候

任何一步失败，网站上的图片都不变。APP 继续使用旧的图片。

失败一次：不用处理。下一次运行会重新下载。GitHub 按你的通知设置发邮件。

连续失败一天：点开失败的运行，看最后几行。

| 看到的文字 | 原因 | 怎么办 |
|---|---|---|
| `Ensure GitHub Pages has been enabled` | 第 1 步没有做 | 做第 1 步，再手动运行一次 |
| `No source has a complete run.` | ECMWF 和它的两个镜像都没有 24 小时以内的完整预报 | 等下一次运行 |
| 其他 | 不知道 | 把最后 20 行写进一个 issue |

## 仓库 60 天没有活动

- GitHub 的规则：public 仓库连续 60 天没有活动，定时的 workflow 会自动停用。
- GitHub 没有说明什么算"活动"。push 新的 commit 应该就够了。
- 有人说，GitHub 在停用之前会发一封邮件。GitHub 的文档没有写这一点。
- 停用之后，网站上的旧图片还在，但是不再更新。地球仪直接向 ECMWF 取数据，所以平时不受影响，只是没有新的备用图片。天气、widget 和预警也不受影响。
- 重新打开：在第 3 步的页面点 **Enable workflow**，然后手动运行一次。
- 不要使用自动 commit 的"保活"工具。最有名的一个因为违反 GitHub 的条款，被 GitHub 停用了。

## 关掉它

- 停止更新：在第 3 步的页面点 **···**，再点 **Disable workflow**。
- 删除网站上的图片：在第 1 步的页面，点 "Your site is live at" 旁边的菜单，再点 **Unpublish site**。以后运行一次 workflow，网站就会回来。

## Fork 这个仓库的人

1. Fork 里的定时 workflow 默认是停用的。在 **Actions** 页面打开它，再点 **Globe textures** 和 **Enable workflow**。
2. 在你的仓库里做上面的 3 步。
3. 你的地址是 `https://<用户名>.github.io/<仓库名>/globe/`。
4. 在 `app/build.gradle.kts` 里，把 `GLOBE_BASE_URL` 改成你的地址。最后的 `/` 必须保留。然后重新构建 APP。

不做这些也可以。这时你的 APP 使用原来仓库的图片。

GitHub Pages 每个月的流量有一个 100 GB 的软上限。一次运行的全部图片大约 7 MB。用你的 APP 的人很多时，请使用自己的地址。

## 在自己的电脑上生成图片

开发和测试时用。需要 Python 3.13。

```bash
scripts/setup-toolchain.sh python
.toolchain/venv/bin/python tools/globe/build.py --out ./out
.toolchain/venv/bin/python tools/globe/compare.py ./out
.toolchain/venv/bin/python -m http.server 8765 --bind 127.0.0.1 --directory ./out
```

1. 第一行安装需要的 Python 包。只需要一次。它们放在 `.toolchain/venv` 里。
2. 第二行下载最新的预报（约 10 MB），生成图片和 `manifest.json`。`out/` 不进 git。
3. 第三行把 3 个地点的温度和 Open-Meteo 比较。相差超过 3°C 就是失败。
4. 第四行启动一个小的网站。只有这台电脑能访问它。按 Ctrl+C 停止。

在这台电脑的 emulator 里，这个网站的地址是 `http://10.0.2.2:8765/`。

### 在 emulator 里用这些图片

只有 debug 版本能换地址。Release 版本永远使用 `GLOBE_BASE_URL`。

1. 保持上面的第四行在运行。
2. 只有 Android 17 需要这一步：允许 APP 访问本地网络。APP 自己不会问。没有这个权限时，连接等 10 秒后失败，地球只有海岸线。
   `adb -s <serial> shell pm grant io.github.handsomevictor.weather.debug android.permission.ACCESS_LOCAL_NETWORK`
3. 在 APP 里打开 **设置**，再打开最下面的 **调试：数据**。
4. 在"图片的地址"里输入 `http://10.0.2.2:8765/`。最后的 `/` 必须有。点 **使用并重新加载**。
5. 打开地球仪。

- 想用回原来的地址：把输入框清空，再点一次按钮。
- 每次换地址，手机上保存的图片全部删除。
- Debug 版本只对 `10.0.2.2` 允许没有加密的 HTTP。其他地址必须是 HTTPS。
- 测试"没有图片"：停止网站，再换一次地址。
