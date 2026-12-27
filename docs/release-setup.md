# 发布的设置和步骤

这份说明写给仓库的主人。

- 第 1 到 4 步只做一次。
- 以后每次发布只做第 5 步。
- 命令都在你自己的电脑的终端里运行。
- 这里只写 secret 的名称。它们的值不要写进任何文件，也不要发给任何人。


## 事先要知道的三件事

1. **Keystore 不能丢。** 手机只接受用同一个 keystore 签名的更新。它丢了，已经安装的人就再也收不到更新，只能卸载重装，设置也会丢失。没有补救的办法。
2. **Keystore 不能泄漏。** 拿到它的人可以做出一个假的更新，手机会接受它。
3. **第一次公开发布之后，包名和 keystore 不能再换。** 包名是 `io.github.handsomevictor.weather`。

## 1. 生成 keystore

1. 在你的密码管理器里生成两样东西：一个长的密码，和一个别名（alias，一个英文单词就可以）。
2. 打开终端，进入这个仓库的文件夹，运行 `source scripts/env.sh`。这样就能找到 `keytool`。
3. 进入一个**仓库之外**的文件夹。`cd ~` 就可以。
4. 运行下面的命令。把 `<别名>` 换成你的别名：

   ```
   keytool -genkeypair -keystore weather-release.p12 -storetype PKCS12 -alias <别名> -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Victor Weather"
   ```

5. 它会问两次密码。粘贴你的密码。输入时屏幕上什么都不显示，这是正常的。

说明：

- 证书是公开的，每个 APK 里都有它。所以命令里只写了 APP 的名称，没有你的姓名和邮箱。
- 这种格式的 keystore 只有一个密码。它同时是"keystore 密码"和"key 密码"。
- 有效期是 10000 天，大约 27 年。

## 2. 备份

1. 把 `weather-release.p12` 复制到两个地方。例如密码管理器的附件，和一个不联网的 U 盘。
2. 密码和别名存在密码管理器里。
3. 检查每一份备份能不能打开：

   ```
   keytool -list -keystore <备份文件的位置>
   ```

   它问密码，然后显示一行 SHA-256 指纹。两份备份的指纹必须相同。指纹是公开的，可以记下来。


## 3. 设置 4 个 secrets

1. 打开 GitHub 上的仓库页面 → Settings → Secrets and variables → Actions。
2. 点 "New repository secret"，一个一个地添加：

   | 名称 | 内容 |
   |---|---|
   | `RELEASE_KEYSTORE_BASE64` | keystore 文件变成的文字（见下面） |
   | `RELEASE_KEYSTORE_PASSWORD` | keystore 的密码 |
   | `RELEASE_KEY_ALIAS` | 别名 |
   | `RELEASE_KEY_PASSWORD` | key 的密码，和 keystore 的密码相同 |

3. 第一个的内容这样得到。命令把它放进剪贴板，屏幕上不显示：

   ```
   base64 -i weather-release.p12 | pbcopy
   ```

4. 粘贴之后清空剪贴板：`pbcopy </dev/null`。

说明：

- 保存之后，GitHub 不再显示这些值，日志里也会遮住它们。
- 从 fork 来的 pull request 拿不到它们。
- 只有 `release.yml` 里的一个步骤使用它们。那台机器不 build，所以 APP 用到的第三方库看不到它们。
- 能登录你的 GitHub 账号的人可以发布更新。所以请给账号打开两步验证。

推荐再打开一个免费的保护：仓库页面 → Settings → 往下找到 "Releases" → 勾选 "Enable release immutability"。之后，已经发布的文件不能再被任何人替换。

## 4. 试运行

第一次 push 之后才能做。它不发布任何东西。

1. 打开 GitHub 上的仓库页面 → Actions → Release → Run workflow，选择 `main`。
2. 前两个 job（`build` 和 `sign`）必须是绿色的。`publish` 会被跳过，这是对的。
3. 页面底部的 Artifacts 里有 `release`。里面是签名的 APK。可以装到手机上试用。

也可以完全在自己的电脑上试，不需要 secrets。这个脚本临时生成一个 keystore，用完就删除：

```
scripts/check-release-build.sh
```

## 5. 发布一个版本

1. 在 `app/build.gradle.kts` 里改 `versionName`，并把 `versionCode` 加 1。第一个版本已经写好了，不用改。
2. 在 `CHANGELOG.md` 里写好这个版本的说明。`### 中文` 和 `### English` 下面的条目必须一一对应。把标题里的 `(not released yet)` 换成日期。
3. 如果天气页面、图表或四个 tab 改动很大，重新生成 profile，然后 commit 它写的两个文件。Android 用它们提前编译常用的代码（手机空闲并充电时）。需要网络。旧的 profile 也能用，只是效果差一些：

   ```
   scripts/make-profiles.sh
   ```

4. 检查是否都准备好了。写上下一步要用的 tag。它会说缺什么，或者显示版本号。没有 `--tag` 时，它不检查日期和 `versionCode`：

   ```
   python3 scripts/release_info.py --tag v0.1.0
   ```

5. Commit。打 tag。Tag 是 `v` 加版本号：

   ```
   git tag v0.1.0
   ```

6. 先运行 `scripts/scan-secrets.sh history` 和 `scripts/test-extensive.sh`。两个都通过之后，把 `main` 和 tag 一起 push：

   ```
   git push origin main v0.1.0
   ```
7. 在 Actions 页面看 Release 的运行。三个 job 都是绿色时，Releases 页面上有新的版本和两个文件：`weather-v0.1.0.apk` 和 `weather-v0.1.0.apk.sha256`。1.0 之前的版本都标为 "Pre-release"。
8. 已经装了 APP 的手机最晚在一天之后发现新版本。也可以在 设置 → 检查更新 里马上检查。

出错时：

- 任何一个检查不通过，就什么都不会发布。
- 如果只是网络的问题：在 Actions 页面点 "Re-run failed jobs"。
- 如果要改代码：先改正并 commit，再把 tag 移到新的 commit，然后 push。这只在还没有发布时可以做：

  ```
  git tag -f v0.1.0
  git push origin main +v0.1.0
  ```

- **已经发布的版本不要改，也不要换它的文件。** 有问题就发布一个更高的版本。

## 6. 第一次安装到手机上

1. 在手机的浏览器里打开仓库的 Releases 页面，下载 `.apk` 文件。
2. Android 会问是否允许浏览器安装应用。允许一次。
3. 有 Google Play 的手机可能还会问要不要扫描这个应用。
4. 以后的更新在 APP 里面做。Android 会再问一次，是否允许这个 APP 安装应用。

开发用的 debug 版和正式版是两个不同的 APP。它们可以同时存在，数据不共享。Debug 版也会检查更新，但是它会拒绝正式版的文件，因为包名不同。

## 7. Google 的开发者验证

来源是 Google 的官方说明（2026 年 12 月查看），见 `docs/api-notes.md`。

**现在的情况：**

- 从 2026 年 9 月 30 日起，它只在巴西、印度尼西亚、新加坡和泰国生效，并且只对几个指定的应用商店生效。自己下载安装的 APK 还不受影响。
- 2027 年起，它会在全球生效，也包括自己下载安装的 APK。它影响所有经过 Google 认证的手机，也就是大多数手机。
- GrapheneOS 不是经过认证的系统，所以应该不受影响。这是推断，官方没有写。

**它的意思是：** 没有注册过的开发者的 APP，默认不能安装，也不能更新。

**2027 年之后的选择：**

| 做法 | 费用 | 你需要提供 | 使用者会遇到什么 |
|---|---|---|---|
| 不注册 | 免费 | 什么都不用 | 每台手机要先做一次系统的"高级流程"：打开开发者选项，重启，等一天。之后才能安装和更新。用电脑的 ADB 安装永远可以。 |
| 注册"有限分发" | 免费 | Google 账号和两步验证、付款资料（真实姓名和地址）、联系邮箱 | 最多 50 台手机。每台都要用二维码或链接邀请一次。 |
| 注册"完全分发" | 25 美元 | 上面的全部，再加政府的证件 | 和现在一样。 |

- 注册时登记的是包名和证书的 SHA-256 指纹。所以更要保管好 keystore。
- "有限分发"以后可以升级为"完全分发"，但是不能反过来。
- 现在不需要做任何事。
- Android 因为这个原因拒绝更新时，APP 会用一句话说明，并可以打开系统的说明页面。

## 8. 给 fork 这个仓库的人

你的 APP 需要自己的包名、自己的 keystore 和自己的更新地址：

- `app/build.gradle.kts` 里的 `applicationId` 和 `UPDATE_REPOSITORY`。
- `.github/workflows/release.yml` 里的 `if: github.repository == …`。

APP 只安装和它自己的签名相同的更新。所以它不会装上别人的版本。
