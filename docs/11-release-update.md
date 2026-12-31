# 11 版本、release 和 APP 内更新

仓库：`handsomevictor/victor-android-weather-app`（public）。

## 版本号

- 在 APP 正式发布之前，版本都是 `0.x.y`，都是 beta。
- `x`：大功能或大版本。`y`：小功能和修复。
- `versionCode` 是一个只增不减的整数。每次 release 加 1。
- Git tag：`v0.x.y`。一个 tag 对应一个 release。
- 每个 release 都更新 `CHANGELOG.md`（中文和英文各一段）。最多 6 条，每条一句话：中文约 20 个字，最多 40 个；英文最多 100 个字母。小的修正合成一条。`scripts/release_info.py` 检查这些。

## Release 的产物

- 一个签名的 release APK：`weather-v0.x.y.apk`。
- 一个 `weather-v0.x.y.apk.sha256` 文件。
- 两个文件都作为 asset 上传到这个 tag 的 GitHub Release。Release 的说明来自 `CHANGELOG.md`。

## 签名

- 每个版本必须用**同一个** keystore 签名。否则手机会拒绝覆盖安装。
- Keystore 由仓库的主人生成并保管，见 `docs/release-setup.md`。生成的文件必须放在仓库之外。
- CI 需要的 4 个值（keystore 的 base64、keystore 密码、key alias、key 密码）存在 GitHub Actions secrets 里。设置 secrets 由仓库的主人做。文档里只列 secrets 的名称，不写任何值。
- Workflow 里不能把这些值打印到日志。因为仓库是 public 的，workflow 的日志也是公开的。
- 来自 fork 的 pull request 不能访问 secrets。`release.yml` 只在本仓库的 tag 上运行。
- 本地的 debug build 用默认的 debug keystore。它必须在 `.toolchain/` 里或仓库之外，不能被 commit。

## GitHub Actions

public repo 在标准的 GitHub-hosted runner 上使用 Actions 是免费的。

- `ci.yml`：push 和 pull request 时运行。内容：lint 和全部的 JVM 测试。不运行 emulator 测试。
- `release.yml`：只在 push 一个 `v*` tag 时运行，或手动触发（`workflow_dispatch`）。步骤：checkout → 检查版本、tag 和更新说明 → 配置 JDK（不用缓存） → build release APK → 签名 → 计算 SHA-256 → 创建 GitHub Release 并上传 asset。它不再运行测试，因为 push 之前 `scripts/test-extensive.sh` 已经全部通过，`ci.yml` 也在同时运行一次。所以发布只等构建。
- 只用 Linux 的标准 runner。不用更大的 runner（它们即使在 public repo 上也要付费）。
- Workflow 里用到的第三方 action 固定到具体的 commit 或版本。
- Workflow 的权限设为最小（`permissions:` 明确写出）。
- 贴图的定时 workflow 见 `08-globe.md`。

## APP 内更新

### 用户看到的行为

- 设置页里有"检查更新"的按钮，和一个"自动检查更新"的开关（默认开，每 24 小时最多检查一次，只在有网络时）。
- 有新版本时：显示版本号和更新说明，一个"下载并安装"的按钮。
- 下载有进度。下载完成后校验 SHA-256。校验通过后调用系统的安装界面。
- APP 不会在没有用户点击的情况下安装任何东西。

### 实现

- 检查：`GET https://api.github.com/repos/handsomevictor/victor-android-weather-app/releases`。不需要认证。从全部 release 里选版本最高的，和当前的 `versionName` 比较。不用 `releases/latest`，因为它会忽略 pre-release，而 `0.x` 都是 beta。
- `owner/repo` 是 `BuildConfig` 里的字段。Fork 的人可以改。
- 下载 APK：用 asset 的 `browser_download_url`。
- 校验：下载 `.sha256` 文件，和 APK 的实际哈希比较。不一致就删除文件并报错。
- 另外检查：下载的 APK 的包名和签名证书必须和当前安装的 APP 一致。不一致就拒绝安装。
  `UpdateSignatureTest` 在真实的 Android 上用真实的 APK 文件验证它：同一个 key 通过；另一个 key、签名之后改过的文件、没有签名的文件都被拒绝并删除。两个 key 每次由 Android 的 key store 当场生成，测试之后删除。
- 安装：用系统的 `PackageInstaller`。需要 `REQUEST_INSTALL_PACKAGES` 权限，并引导用户允许"安装未知应用"。
- 不带认证的 GitHub API 有请求频率的限制。每 24 小时检查一次远低于它。遇到 403 或 429 时安静地跳过，下次再试。
- 这个功能不依赖 Google Play Services，也不依赖手机上的 GitHub APP。

### 测试

- 版本比较的函数有单元测试和 property test（例如 `0.9.0 < 0.10.0`）。
- 更新流程用 mock server 测试：有新版本、没有新版本、哈希不一致、网络中断、404、429。
- 真实的端到端测试（从 GitHub 下载并覆盖安装）写进 `docs/device-checklist.md`，在发布第一个 release 之后在真机上做。

## 验收标准

1. 在本地可以 build 出 release APK。签名用的 keystore 不在仓库的任何 commit 里。
2. `ci.yml` 和 `release.yml` 写好了，并通过了语法检查（例如用 `actionlint`，装在 `.toolchain/bin`）。它们的真实运行要等第一次 push 之后，所以写进 `docs/device-checklist.md`。
3. `docs/release-setup.md` 写明了仓库的主人要做的事：生成 keystore、设置 4 个 secrets（只列名称）、发布第一个 release 的步骤。
4. APP 内"检查更新"的全部测试通过。
5. 用 secret 扫描工具扫描全部历史，没有任何发现。
