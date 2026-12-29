# 宝宝播放器 (BabyPlayer)

给 0–4 岁宝宝看离线动画的安卓播放器（手机 / 平板 / 电视）。

[![CI](https://github.com/hukuantao/babyplayer/actions/workflows/ci.yml/badge.svg)](https://github.com/hukuantao/babyplayer/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/hukuantao/babyplayer)](https://github.com/hukuantao/babyplayer/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

![首页截图](docs/screenshot-home.png)

> 技术栈：Kotlin + Jetpack Compose + Media3 ExoPlayer（安卓）；局域网遥控为纯 JDK 实现，安卓与电脑端共用。
> Windows 电脑版目前是 Kotlin + JavaFX 的实验实现，后续计划改用 Electron / Tauri 重做界面。

## 已实现功能

**播放**

- [x] 选择动画文件夹（SAF 授权，长期有效，支持多文件夹）
- [x] **按目录选择播放**：首页勾选一个或多个已添加目录，只播放选中的目录内容；筛选结果会记住，至少保留一个目录
- [x] 扫描文件夹内视频（支持子文件夹，自然顺序排序）
- [x] 全屏竖滑播放（上滑下一个，下滑上一个，方向可切换）
- [x] 暂停 / 播放（点按画面显示控制条，4 秒自动隐藏）
- [x] 自动连播、三档循环模式（关闭 / 单集循环 / 列表循环），电视遥控器与手机遥控均可一键切换
- [x] **每集独立进度**：每个动画各自记住断点，首页封面 / 最近观看 / 接着看卡片都显示进度条
- [x] **接着看**：首页横向卡片，显示剩余时长与进度，一点直达断点
- [x] **动画排序**：按名称 / 最新在前 / 最早在前
- [x] **系列自动分组**：同一部动画的多集自动归组，从第 N 个开始
- [x] 长按画面 2 倍速快进
- [x] 睡眠定时（15 / 30 / 45 / 60 分钟后淡出暂停）
- [x] 画面缩放（适应画面 / 裁剪铺满）
- [x] 播放速度、单声道输出、突发音量压制、字幕开关
- [x] **后台切回自动恢复播放**、**耳机拔出自动暂停**
- [x] 熄屏继续播放（可选，默认关闭）

**护眼与家长控制**

- [x] 音量上限（护耳，默认 70%）
- [x] 每日观看时长限制 + 今日已看时长 + 重置
- [x] 护眼暖色模式
- [x] 连续观看提醒（10 / 15 / 20 / 30 分钟）
- [x] **距离保护**：前置摄像头人脸测距，孩子离屏幕太近持续超过设定时长（默认 4 秒）时黑屏遮罩提醒，拉开距离自动恢复；家长长按遮罩可停止保护（需相机、悬浮窗、通知权限）
- [x] 允许观看的时间段（不限制 / 多个时段）
- [x] 儿童锁（锁住返回键，防误触退出）
- [x] 观看报告
- [x] 家长密码（4~8 位数字）
- [x] 忘记密码：密保问题找回 / 恢复出厂设置
- [x] **密码错误次数限制**：连续错 5 次锁 1 分钟，错 10 次锁 5 分钟
- [x] 宝宝档案（多宝宝分别记录进度与时长）

**界面与设备**

- [x] **电视遥控器支持**：方向键移动焦点、橙色焦点描边、确定键操作、屏幕数字键盘输入密码
- [x] **局域网手机遥控**：手机浏览器打开 `http://平板IP:8765`，或直接装 App 点首页右上角「遥控」图标自动发现同一 Wi-Fi 下的设备，输入 4 位遥控码即可暂停 / 播放、上一个 / 下一个、调音量、拖动进度、重播、静音、切换循环模式（关闭 / 单集循环 / 列表循环）；进度条与音量条拖动即生效，松手后不会被轮询回弹
- [x] 首页封面墙懒加载（动画多也不卡）
- [x] 封面缓存（可查看占用 / 一键清理）
- [x] 横竖屏切换
- [x] 语音唤醒词（可选）

**隐私**

- [x] 全部离线播放，只在局域网内提供遥控服务（不连接互联网）
- [x] 关闭系统备份与设备迁移（家长密码不会被备份带走）

**Windows 电脑版（JavaFX 实验版，计划改用 Electron / Tauri 重做）**

- [x] 与安卓版共用局域网遥控协议（`shared/` 模块），同样支持手机遥控
- [x] 打开文件夹 / 单个文件、拖拽文件或文件夹到窗口、播放列表（自然排序）
- [x] 播放 / 暂停、上一个 / 下一个、重播、进度条拖动、音量、静音、全屏
- [x] 自动记住上次打开的文件夹、视频和播放进度，下次打开接着看
- [x] 键盘快捷键：空格 播放/暂停，←/→ 快退/快进 10 秒，↑/↓ 音量，N/P 下一个/上一个，M 静音，F 全屏

## 环境

- Android SDK: `D:\AICoding\.android-dev\sdk`（platform-tools、android-35、build-tools 35.0.0）
- JDK 17: `D:\AICoding\.android-dev\jdk17`
- Gradle 8.9: `D:\AICoding\.android-dev\gradle-8.9`

## 构建

```bash
export JAVA_HOME='D:\AICoding\.android-dev\jdk17'
export GRADLE_USER_HOME='D:/AICoding/.android-dev/gradle-home'
export JAVA_TOOL_OPTIONS='-Duser.home=D:/AICoding/.android-dev/home -Djava.io.tmpdir=D:/AICoding/.android-dev/tmp'
cd D:/AICoding/BabyPlayer
"D:/AICoding/.android-dev/gradle-8.9/bin/gradle.bat" --no-daemon assembleDebug
```

APK 输出：`app/build/outputs/apk/debug/app-debug.apk`

### 构建 Windows 电脑版

```bash
export JAVA_HOME='D:\\AICoding\\.android-dev\\jdk17'
export GRADLE_USER_HOME='D:/AICoding/.android-dev/gradle-home'
export JAVA_TOOL_OPTIONS='-Duser.home=D:/AICoding/.android-dev/home -Djava.io.tmpdir=D:/AICoding/.android-dev/tmp'
export TMP='D:/AICoding/.android-dev/tmp'
export TEMP='D:/AICoding/.android-dev/tmp'
cd D:/AICoding/BabyPlayer
"D:/AICoding/.android-dev/gradle-8.9/bin/gradle.bat" --no-daemon -p desktop fatJar
```

生成 `desktop/build/fat/BabyPlayer.jar`，可直接双击运行（需要系统有 Java 17 和 JavaFX 依赖已打进 jar）。

也可以一键打包成 Windows 免安装版（内置精简 Java 运行时 + 启动脚本；装有 WiX 时会额外生成 `.exe` 安装包）：

```bash
cd D:/AICoding/BabyPlayer
bash desktop/package-windows.sh
```

输出在 `desktop/build/dist/` 下：

- `BabyPlayer Desktop/`：免安装目录，双击 `BabyPlayer.vbs`（无黑框）或 `BabyPlayer.bat` 启动，可整个文件夹拷到别的 Windows 电脑直接用。
- `jpackage/`：有 WiX 时生成的 `.exe` 安装包。

> Windows 上如果 Kotlin 编译报 `AccessDeniedException: ...kotlin-compiler-in-*.alive`，
> 把 `TMP` / `TEMP` 指到 `.android-dev\tmp` 再构建即可。

## 安装

```bash
export TMP='D:/AICoding/.android-dev/tmp'
"D:/AICoding/.android-dev/sdk/platform-tools/adb.exe" install -r app/build/outputs/apk/debug/app-debug.apk
```

手机上需要开启「USB 调试」，或直接把 APK 拷贝到手机安装。

## 使用

1. 打开 App，点「添加文件夹」，选中存放动画片的文件夹。
2. 首页点「开始观看」，或点「接着看」卡片直接从上次的地方继续。
3. 上下滑动切换动画，点按画面暂停 / 播放。
4. 退出：点左上角返回 → 选「退出」。
5. 家长设置：右上角齿轮 → 输入家长密码。

### 手机遥控平板 / 电脑

1. 平板端（安卓）在「家长设置 → 局域网手机遥控」打开开关，会显示遥控地址（如 `http://192.168.1.23:8765`）和 4 位遥控码。
2. 电脑版默认开启遥控，窗口底部显示遥控地址和遥控码，可关闭 / 更换遥控码 / 复制地址。
3. 手机连同一个 Wi-Fi，用浏览器打开该地址，输入遥控码即可遥控：暂停 / 播放、上一个 / 下一个、音量加减、静音、拖动进度、快进快退、重播。
4. 手机上如果也装了 BabyPlayer App，点首页右上角的遥控图标，会自动发现同一 Wi-Fi 下开启遥控的设备（先 UDP 广播，广播被拦截时自动改为扫描本机网段，无需手输 IP）；选中后输入一次遥控码即可控制，并记住上次的设备与遥控码，下次打开自动重连。实在发现不了时，可以点「手动输入设备地址」填 `192.168.1.23` 这样的地址。
5. Web 遥控页面继续保留，两种方式走同一套接口，可以同时使用。
6. 遥控服务只监听局域网，需要遥控码验证；可在设置里随时关闭或更换遥控码。
7. 电脑版作为被控端时，Windows 防火墙需要允许该程序访问专用网络（TCP 8765 + UDP 8766）；发现不了设备时先在电脑上确认能打开 `http://电脑IP:8765`。

### 距离保护（宝宝离屏幕太近时提醒）

1. 家长设置 →「距离保护」打开开关，按提示授予相机、悬浮窗（显示在其他应用上层）、通知权限。
2. 可调触发距离（默认 40 厘米，20~300 厘米）和需要持续多久才触发（默认 4 秒，2~10 秒）。
3. 进入播放页后会自动启动前置摄像头测距：右上角小窗显示实时距离，离得太近并持续超过设定时长时全屏黑屏遮罩提醒，拉开距离后自动恢复。
4. 家长需要提前结束时，长按黑屏遮罩约 4 秒即可停止保护；退出播放页也会自动停止并释放摄像头。

### 电视上使用

- 方向键移动焦点，确定键点击，返回键返回。
- 密码用屏幕上的数字键盘输入；电视上不支持输入中文密保答案，忘记密码时请用「恢复出厂设置」。
- 调试包可以用 `adb shell settings put global babyplayer_force_tv 1` 强制打开电视交互（正式包无效）。

### 检查更新

- 启动 1.5 秒后自动检查一次 GitHub Releases，6 小时内不重复请求。
- 有新版本时首页顶部出现「发现新版本」提示条，点「去更新」直接在应用内下载 APK 并调起系统安装器覆盖安装；下载中显示进度条、实时速度与预计剩余时间，权限不足或下载失败时提示条会显示具体原因并弹 Toast，不会静默无反应；点「忽略」只隐藏本次提示。
- 家长设置 →「关于与更新」可看当前版本、手动检查、忽略某个版本、一键下载并安装更新（带下载进度）。
- 首次使用应用内更新时，系统会要求允许「安装未知应用」，按提示打开开关后返回再点一次即可。
- 下载走 GitHub 官方地址 + 多个国内加速镜像（gh-proxy.com / ghfast.top / ghproxy.net / gh-proxy.org）并发探测，支持 Range 的线路按 1MB 分段多线程并行下载、某段失败自动换线路重试；下载完成后按 GitHub 提供的 SHA-256 校验（若有），并核对 APK 的包名与签名证书，防止装到损坏或被替换的安装包。
- 只读取公开的 GitHub API，不上报任何设备信息；检查失败只影响提示，不影响播放。
- 更新包下载到应用缓存目录 `cache/updates/`，安装时通过 FileProvider 交给系统安装器。

## 技术栈

Kotlin + Jetpack Compose + Media3 ExoPlayer + VerticalPager + DataStore + SAF。
视频全部离线播放；网络权限只用于局域网遥控和检查更新。

## 版本管理

版本号只有一个来源：仓库根目录的 `version.properties`。

```properties
versionName=0.3.4
```

- 发版时只改 `versionName`，与 tag 保持一致。
- `versionCode` 不手写，统一由 `versionName` 推导：`major*10000 + minor*100 + patch`（v0.3.2 → 302）。本地包和 CI 包用同一套规则，可以互相覆盖安装。
- 打 tag 时 Release workflow 会用 tag 覆盖 `versionName`，所以 tag 和包内版本不会不一致。
- 发布签名固定：CI 用 GitHub Secret `ANDROID_KEYSTORE_BASE64`（本地 debug keystore 的 base64）解码出 keystore 后打包，本地没配环境变量时也回退到同一个 debug keystore。所有正式包证书指纹一致（SHA-256 `4e9fc13e…0eace3f`），才能互相覆盖安装、应用内更新才不会报签名冲突。

## 自动构建与发版

| 工作流 | 触发 | 做什么 |
| --- | --- | --- |
| [CI](.github/workflows/ci.yml) | push 到 main、PR、手动 | 构建 debug APK（上传 artifact 保留 14 天）、编译 JavaFX 电脑版 |
| [Release](.github/workflows/release.yml) | push `v*` tag、手动 | 用固定签名构建 release APK（`BabyPlayer-<version>.apk`），生成 sha256，从 README「版本」一节提取本版本更新内容写入 Release notes，创建或更新 GitHub Release 并上传 |

## 版本

- 0.3.11：更新页面显示版本更新内容——发版时自动从本 README 的版本说明提取更新内容写入 GitHub Release notes（下载与安装方法保留在其后），应用内「关于与更新」与首页更新提示条都能看到；并已回填 v0.3.9、v0.3.10 的更新说明。
- 0.3.10：更新下载加速与更稳健的校验——并发探测 GitHub 官方地址与 gh-proxy / ghfast / ghproxy 镜像，按 1MB 分段 6 线程并行下载、单段失败自动切换线路重试；下载中显示实时速度与预计剩余时间（页面内刷新，不再每 1% 弹一次 Toast）；下载完成后校验 SHA-256 与 APK 签名；Release 包启用 R8 压缩、资源裁剪并只保留 ARM 架构，安装包更小、下载更快。
- 0.3.9：首页「播放目录」默认收起，可展开 / 收起管理目录；首页列表铺满整屏，横屏时左右两侧留白也可以上下滑动；更新页面完整显示新版本更新内容（不再截断），并按 Markdown 渲染标题、列表、代码、链接等格式；首页更新提示条也可以展开查看更新内容。
- 0.3.8：修复播放中途突然停止、点播放也没有反应的问题——播放出错（遇到不支持的格式或损坏文件）后播放器停在 IDLE 状态，原代码只调用 `play()` 不会重新 `prepare()`，现在统一先准备再播放；坏文件跳过改为按当前播放项定位、正常起播后重置跳过计数，并给出明确的打不开提示。
- 0.3.7：修复首页「去更新」点击后无反馈（权限提示、下载进度、失败原因现在直接显示在提示条并弹 Toast）；新增关闭 / 单集循环 / 列表循环三档循环模式，播放页控制条（支持电视遥控器）、家长设置与手机 / 网页遥控均可切换，遥控状态同步显示当前循环模式；修复距离保护开启时播放一段时间后可能闪退的问题（补强前台服务重复启动、悬浮窗异常和摄像头回调的异常处理）。
- 0.3.6：首页支持勾选一个或多个已添加目录，只播放所选目录的动画；勾选结果自动保存，首页播放列表、封面墙、接着看、最近观看与播放页范围同步过滤；新添加的目录默认参与播放，至少保留一个目录。
- 0.3.5：手机遥控新增循环播放开关；修复 Web 端与 App 端进度条 / 音量条拖动时被 1 秒轮询回弹、控制不灵敏的问题（拖动期间与松手后短时暂停状态回写）；新增「距离保护」：前置摄像头人脸测距，孩子离屏幕太近持续超过设定时长时黑屏提醒，拉开距离自动恢复，家长长按可停止。
- 0.3.4：修复 App 端真机上搜不到设备：UDP 广播改为按网卡绑定发送（避免走蜂窝数据 / 广播被拦），并根据界面提示自动回退到网段扫描（走已验证可用的 HTTP 接口），空状态显示本机网段、提供手动输入地址；电脑版 `/api/ping` 增加端口与设备标识。
- 0.3.3：App 端局域网遥控器：自动发现同一 Wi-Fi 下开启遥控的设备（UDP 广播），输入一次遥控码即可控制并自动重连；Web 遥控页面继续保留。
- 0.3.2：版本号集中管理（version.properties）、启动自动检查更新与首页提示、应用内下载并安装更新（FileProvider + 系统安装器）、固定发布签名、GitHub Actions 自动构建与发版。
- 0.3.0：局域网手机遥控（安卓平板 + Windows 电脑版通用）、Windows 电脑桌面版。
- 0.2.0（versionCode 2）：每集独立进度、接着看卡片、动画排序、电视遥控器支持、密码错误锁定、封面墙懒加载。
- 0.1.0（versionCode 1）：可运行骨架。

## 许可证

[MIT](LICENSE) © 2026 hukuantao
