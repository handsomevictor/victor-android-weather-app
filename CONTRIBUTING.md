# 参与开发 / Contributing

[中文](#中文) · [English](#english)

## 中文

欢迎报告问题和提交代码。改动比较大时，请先开一个 issue 说明想做什么。

### 构建

需要一台 Apple 芯片的 Mac。所有工具都下载到这个文件夹的 `.toolchain/` 里，不改动电脑上的其他东西。

```bash
scripts/setup-toolchain.sh base    # JDK、扫描 secret 的工具、commit 之前的检查
scripts/setup-toolchain.sh sdk     # Android SDK
source scripts/env.sh              # 每个新的终端窗口运行一次
./gradlew assembleDebug
```

在每个新的终端窗口里，或者每个脚本的开头，先运行 `source scripts/env.sh`。没有它，Gradle 会写到你的 `~/.gradle`，adb 会连接电脑上默认的 server。

用其他系统时，自己安装 JDK 21、Android SDK 和 [gitleaks](https://github.com/gitleaks/gitleaks)。

### 运行

```bash
scripts/setup-toolchain.sh images
scripts/setup-toolchain.sh avds
serial=$(scripts/start-emulator.sh vaw_aosp | tail -1)
adb -s $serial install -r app/build/outputs/apk/debug/app-debug.apk
adb -s $serial emu kill
```

不要用 `./gradlew installDebug`，它会自己选一台设备。

### 测试

```bash
scripts/test-quick.sh core.UnitsTest widget    # 核心测试，加上你改动的 package 或测试类
scripts/test-extensive.sh                      # 全部测试，会自己启动 emulator
scripts/make-profiles.sh                       # 主要页面改动很大时：重新生成 Baseline Profile，然后 commit
```

- 每个新功能都有自己的测试。
- 改了界面，就在 emulator 里看一遍：中文和英文、深色和浅色、最大的字体、最窄的屏幕。
- 解析器的测试使用真实的回答。保存之前删掉请求头。

### 提交

- 一个 commit 只做一件事。说明用英文，格式是 [Conventional Commits](https://www.conventionalcommits.org/)，例如 `fix(widget): keep the date on one line`。
- 每次 commit 之前会自动扫描 secret。不要用 `--no-verify` 跳过它。
- 代码、注释和 commit 用英文。界面上的文字同时写进 `values/` 和 `values-zh/`。

### 不能放进仓库的东西

这个仓库是公开的。

- 任何 key、token、密码、证书或 keystore。假的和示例也不行，留空或者写 `example`。
- 个人信息：邮箱、电话、住址、你家的坐标。测试只用 [`scripts/public-places.txt`](scripts/public-places.txt) 里的地点，commit 用 GitHub 的 noreply 邮箱。
- 需要付费、账号、统计、广告、Firebase 或 Google Play Services 的东西。

新的库先在 issue 里讨论。它的名字和许可要写进"关于"页（`Libraries.kt`），`LibrariesTest` 会检查。

提交的代码使用和项目相同的许可：[Apache-2.0](LICENSE)。

## English

Reports and code are welcome. For a larger change, please open an issue first and say what you would like to do.

### Build

You need a Mac with Apple silicon. All tools are downloaded into `.toolchain/` in this folder, and nothing else on your computer changes.

```bash
scripts/setup-toolchain.sh base    # JDK, secret scanner, and the check before every commit
scripts/setup-toolchain.sh sdk     # Android SDK
source scripts/env.sh              # once in every new terminal window
./gradlew assembleDebug
```

Run `source scripts/env.sh` first in every new terminal window and at the start of every script. Without it, Gradle writes into your `~/.gradle`, and adb talks to the server that other projects on your computer use.

On another system, install JDK 21, the Android SDK and [gitleaks](https://github.com/gitleaks/gitleaks) yourself.

### Run

```bash
scripts/setup-toolchain.sh images
scripts/setup-toolchain.sh avds
serial=$(scripts/start-emulator.sh vaw_aosp | tail -1)
adb -s $serial install -r app/build/outputs/apk/debug/app-debug.apk
adb -s $serial emu kill
```

Do not use `./gradlew installDebug`, it chooses a device by itself.

### Test

```bash
scripts/test-quick.sh core.UnitsTest widget    # core tests, and the packages or test classes that you changed
scripts/test-extensive.sh                      # everything, starts an emulator by itself
scripts/make-profiles.sh                       # after a large change of the main pages: makes the Baseline Profile again, commit it
```

- Every new feature has its own tests.
- After a change of the interface, look at it in an emulator: Chinese and English, dark and light, the largest font, the narrowest screen.
- Tests of a parser use real answers. Remove the request headers before you save one.

### Commit

- One commit does one thing. The message is in English and follows [Conventional Commits](https://www.conventionalcommits.org/), for example `fix(widget): keep the date on one line`.
- Every commit is scanned for secrets. Do not skip that with `--no-verify`.
- Code, comments and commits are in English. Texts of the interface go into both `values/` and `values-zh/`.

### What must not be in the repository

This repository is public.

- Any key, token, password, certificate or keystore. Not even a fake or an example one: leave it empty or write `example`.
- Personal data: e-mail addresses, phone numbers, addresses, the coordinates of your home. Tests only use the places in [`scripts/public-places.txt`](scripts/public-places.txt), and commits use the noreply address of GitHub.
- Anything that needs payment, an account, analytics, ads, Firebase or Google Play Services.

Please discuss a new library in an issue first. Its name and licence belong on the about page (`Libraries.kt`), and `LibrariesTest` checks that.

Your code gets the same licence as the project: [Apache-2.0](LICENSE).
