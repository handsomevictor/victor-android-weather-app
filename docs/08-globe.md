# 08 地球仪

一个可以旋转和缩放的 3D 地球。用颜色显示全球的温度或降水。缩小看大范围时，不需要精细的数据，近似就可以。

## 核心决定：用贴图，不用点查询

- 不能用 Open-Meteo 的点查询 API 画地球。5° 的全球网格需要 2,592 个点，一次刷新就会超过每分钟 600 次的限额。
- 正确的方法：整个地球的一个变量、一个时刻，是**一张图片**。APP 把这张图片贴在球面上。一次请求，几百 KB。
- 图片由 GitHub Actions 定时生成，用官方的 `deploy-pages` 发布到 GitHub Pages。零成本，没有 rate limit。

## 托管

- 主仓库 `handsomevictor/victor-android-weather-app` 是 public 的。所以贴图的 workflow 和 GitHub Pages 都放在主仓库里，并且是免费的。
- 输出是一个 Pages artifact，内容在 `globe/` 目录。不用 `gh-pages` 分支：workflow 用默认 token 推到那里，不会触发 Pages 发布。APP 的 base URL 是 `https://handsomevictor.github.io/victor-android-weather-app/globe/`。
- 注意：public repo 里的定时 workflow，在仓库连续 60 天没有活动后会被 GitHub 自动停用。所以 APP 的地球仪页面显示贴图的生成时间，超过 24 小时就提示。
- Workflow 在第一次 push 之后才会开始运行。GitHub Pages 由仓库的主人打开。

## 第一部分：贴图 pipeline（`tools/globe/` 和 `globe-textures.yml` workflow）

### 数据

- ECMWF open data：IFS 模型，0.25° 全球网格，CC-BY-4.0，免费。
- 文档：<https://www.ecmwf.int/en/forecasts/datasets/open-data>
- 用 Python 3.13+、官方的 `ecmwf-opendata` 包和 `eccodes`。版本在 `tools/globe/requirements.txt` 里。
- 变量：2 米温度（`2t`）、总降水（`tp`）。以后可以加 10 米风。
- 时间步：从最新一次模型运行开始，0 到 48 小时，每 3 小时一帧。温度共 17 帧。降水是 16 个 3 小时的区间，共 16 帧。

### 输出

- 每个变量、每一帧一张 PNG：equirectangular 投影，1440 × 720 像素，8-bit 灰度。
- **PNG 里存的是数值，不是颜色。** 颜色在 APP 的 shader 里用色带（color ramp）映射。好处：文件更小，APP 可以换色带和适配深浅主题。
  - 温度：−80°C 到 +55°C 线性映射到 0–255。
  - 降水：每 3 小时的累积量，用对数映射（0 mm → 0，≥ 50 mm → 255）。`tp` 是从运行开始的累积值，要用相邻两帧相减。相减得到的微小负值归零。
- 一个 `manifest.json`：

```json
{
  "schema": 1,
  "model": "ecmwf-ifs-0.25",
  "run": "2026-12-22T12:00:00Z",
  "generated_at": "2026-12-22T19:40:00Z",
  "layers": {
    "t2m": {"unit": "C", "min": -80, "max": 55, "scale": "linear",
            "frames": [{"valid": "2026-12-22T12:00:00Z", "file": "t2m_000.png"}]},
    "precip": {"unit": "mm/3h", "min": 0, "max": 50, "scale": "log",
               "frames": []}
  },
  "attribution": "…"
}
```

- `attribution` 用 ECMWF 要求的完整署名：版权行，"based on data and products of the European Centre for Medium-Range Weather Forecasts (ECMWF)"，来源 www.ecmwf.int，CC BY 4.0 的链接，免责声明，以及"数据经过修改"的说明。写之前再核对一次 ECMWF 页面上的原文。

- 一次性的静态资源（不是每次运行都生成）：海岸线和国界的贴图，各一张，2880 × 1440，单通道 alpha，来自 Natural Earth 110m。有争议的国界用虚线。把它们打包进 APP 的 assets。

### Workflow

- 触发：一天 4 次，在 ECMWF 的真实发布时间之后（约 07:34、12:27、19:34、00:27 UTC），加手动触发。
- 步骤：下载 → 生成 PNG → 写 manifest → 用 `deploy-pages` 发布。贴图不进 git，所以仓库不会变大。
- 失败时不覆盖旧的文件。APP 继续用上一次的数据。
- 脚本要能在本地运行（`python tools/globe/build.py --out ./out`），并有一个小的测试：用一个保存的小 GRIB 样本验证数值映射。

APP 里的 base URL 是一个 `BuildConfig` 字段。Fork 的人可以改成自己的。


## 第二部分：APP 里的地球

### 渲染

- 用 AGSL `RuntimeShader`（Android 13+）。在 fragment shader 里做球体的 ray casting，不需要 3D 网格和 OpenGL 的样板代码。采样和坐标的规则见 `docs/api-notes.md`。
- Shader 的输入：旋转（四元数或矩阵）、缩放、数值贴图、色带贴图（256 × 1）、海岸线贴图、两帧之间的混合比例。
- Shader 的步骤：屏幕像素 → 射线和球的交点 → 经纬度 → 贴图坐标 → 采样数值 → 色带 → 叠加海岸线（和国界，如果用户打开了它）→ 边缘做轻微的变暗（让它看起来是球）→ 球外是透明的。
- 贴图要做双线性过滤，放大时不能有明显的方块。经度的接缝（±180°）不能有缝。
- 目标：在真机上稳定达到屏幕的刷新率。

### 交互

- 单指拖动：旋转。松手后有惯性，并平滑地减速。
- 双指：缩放（1× 到 8×）和旋转。
- 双击：放大一级。
- 点击一个点：把屏幕坐标换算成经纬度，底部弹出一个 sheet，显示该点的当前天气（这时才发一次点查询 API）。Sheet 里有"添加为地点"的按钮。
- 用户的地点在地球上显示为小的标记和温度数字。
  - 数字平时在点的上面。上面没有位置时，它换到下面、右边或左边。四边都没有位置时只剩点。
  - 没有任何东西能切到或盖住一个数字：状态栏、按钮、卡片、点开的 sheet、屏幕的边、点周围的圈和别的数字。点自己被盖住时，数字也不显示。
  - 换边时，数字先消失，再在另一边出现。它只在新的位置有多余的空间时才换回去。所以地球慢慢转动或手指发抖时，数字不会闪。很少见的情况下（一个地点正好在角落里），数字先消失，再在另一边出现，然后停在那里。
- 初始视角：以当前位置为中心。

### 界面

- 顶部：图层选择（温度 / 降水）。两个按钮永远在一行里。放不下时字变小，但是不小于没有放大时的大小。
- 底部：时间滑块（0 到 48 小时，每 3 小时一档），加一个播放按钮。两帧之间用混合比例做平滑过渡。
- 一个图例：色带加数值刻度。单位跟随设置。
- 角落：数据的时间（"ECMWF 12:00 UTC 的预报"）和署名。
- 控件不盖住整个地球。缩放是 1× 时，地球在按钮和卡片之间，至少有 136 dp 高（很矮的屏幕上是页面高度的 30%）。位置不够时：
  - 卡片和 sheet 变矮，里面的内容可以滚动。"重试"按钮一直看得到。
  - 还不够时，sheet 打开的期间图层按钮消失，关上之后回来。
- 横屏：地球在左边，按钮和卡片在右边。点开的地方也显示在右边，不从下面盖上来。
- 国界：设置里有一个开关，默认关闭。关闭时只有海岸线。
- 色带：温度用从冷色到暖色、亮度单调变化的色带；降水用从透明到深蓝再到紫色的色带。色带要对色觉障碍的用户也可读。

### 数据和缓存

- 进入这个 tab 时：先画只有海岸线的地球（来自 assets，立即可用），可以马上旋转。
- 下载 manifest，然后只下载当前图层、当前时间的那一帧。它到了以后淡入。
- 其他的帧在后台按顺序预取。只在 Wi-Fi 下预取全部；移动网络下只取用户选到的帧。
- 缓存规则见 `02-architecture.md`：6 小时有效，50 MB 上限。
- manifest 下载失败时：用缓存的旧贴图，并显示数据的时间。

## 第三部分（以后）：实时雷达层

- RainViewer 的 tile 是 Web Mercator 投影的 XYZ tile。要贴到球面上，需要在 shader 里做重投影，或者先把低 zoom 的 tile 拼成一张 equirectangular 图。

## 验收标准

1. `tools/globe/build.py` 在本地运行成功，生成 manifest 和 PNG。数值映射的测试通过。
2. 用一张生成的温度贴图检查 3 个已知的地点（例如赤道附近、极地、一个中纬度城市），数值和 Open-Meteo 的点查询结果相差在 3°C 以内。
3. 地球在 emulator 里可以旋转、缩放、点击。经度接缝没有缝。两极没有明显的变形错误。
4. 点击一个点得到的经纬度是正确的（用几个已知的城市位置验证）。
5. 时间滑块的过渡是平滑的。
6. 断网时，进入这个 tab 不崩溃，显示缓存或只有海岸线的地球。
7. `docs/globe-setup.md` 写明了开启 GitHub Pages 和 workflow 的步骤。
