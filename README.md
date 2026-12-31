# HonorOtaFinder 原生 Kotlin 版（Android）

Kotlin + Jetpack Compose + Material 3 编写的原生客户端，数据源与网页版相同
（`https://lovelisy.github.io/HonorOtaFinder/packages.json`）。不加载网页、无 WebView。

## 构建

环境：JDK 17+（Android Studio 自带即可）、Android SDK（platform 37.2、build-tools 37.x）。
Gradle 不用自己装，仓库自带 Gradle Wrapper（`gradlew` / `gradlew.bat`，Gradle 9.8.2），首次运行会自动下载。
SDK 路径用环境变量 `ANDROID_HOME` 指定，或写进 `local.properties`（`sdk.dir=/path/to/android-sdk`，
这个文件是本机路径，已加入 `.gitignore`，用 Android Studio 打开工程会自动生成）。

```bash
./gradlew :app:assembleRelease      # 打包 release APK → app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest    # 跑 79 项单元测试（数据层 + Robolectric + 截图）
./gradlew :app:assembleDebug        # 调试包
```

Windows 用 `gradlew.bat :app:assembleRelease`；也可以用 Android Studio 直接打开工程根目录点 Run / Build。
工程不依赖任何 shell 脚本，版本号、签名全部由 Gradle 配置和文本属性文件决定。
整个工程目录可直接提交到 Git / GitHub（`.gitignore` 已排除 `build/`、`.gradle/`、`local.properties`、
`keystore.properties`、`*.apk` 等本机内容）。

## 签名与覆盖更新

Android 只允许「同一包名 + 签名证书一致 + versionCode 不低于已装版本」的 APK 覆盖安装。
工程的签名配置按下面的顺序解析，任选一种方式即可：

### 1. 工程自带签名（默认）

`keystore/honorotafinder.jks`（store/key 密码都是 `honorotafinder`，别名 `honorotafinder`）。
与 1.0.0 / 2.0.0 / 2.1.0 的证书相同（SHA-256 `8b7ed737…57041668`），所以默认构建出来的包
可以直接覆盖安装已装的旧版本。密码是公开的，长期自用建议换成方式 2 或 3。

### 2. `keystore.properties`（推荐，填一次以后每次直接 `./gradlew :app:assembleRelease`）

复制 `keystore.properties.example` 为 `keystore.properties`（已加入 `.gitignore`，不会提交），填写：

```properties
storeFile=/absolute/path/to/your-release.jks
storePassword=你的keystore密码
keyAlias=你的key别名
keyPassword=你的key密码
```

### 3. 命令行参数

```bash
./gradlew :app:assembleRelease \
  -Pkeystore.file=$HOME/keys/my.jks -Pkeystore.storePassword=密码 \
  -Pkeystore.keyAlias=mykey -Pkeystore.keyPassword=密码
```

### 生成一个新的 keystore

```bash
keytool -genkeypair -v -keystore keystore/my-release.jks -storetype PKCS12 \
  -alias mykey -keyalg RSA -keysize 2048 -validity 10000
```

生成后按上面方式 2 写进 `keystore.properties` 即可。**这个 .jks 文件和密码要自己备份好**：
丢了之后新包无法覆盖旧包，只能卸载重装（收藏等本地数据会丢）。
另外 `applicationId` 自 2.6.0 起改为 `github.lovelisy.honorotafinder`，与旧包名 `com.lovelisy.honorotafinder` 不是同一个应用，
两者可以共存，但新包不能覆盖安装旧包（需要先卸载旧版，旧版收藏 / 设置不会迁移）。

### 版本号

- `versionCode` / `versionName` 写在根目录 `gradle.properties`：`app.versionCode=19`、`app.versionName=2.8.1`
- 升级时改这两行，或临时用命令行覆盖：
  `./gradlew :app:assembleRelease -Papp.versionCode=20 -Papp.versionName=2.8.2`

### 换签名时的注意点

第一次用新 keystore 打包，手机上已装的旧签名版本（包括官方 2.0.0）不能直接覆盖，
需要先卸载一次；之后只要一直用同一个 keystore、versionCode 递增，就能一直覆盖安装。

## 颜色

默认配色为「跟随手机」（`ACCENT_PHONE`）：Android 12+ 读取系统动态色彩（Material You），
颜色和背景随壁纸主色变化，浅色 / 深色跟随系统；Android 12 以下自动回退为蓝色。
「更多操作 → 配色方案」里也可以固定为蓝 / 紫 / 绿 / 青 / 橙，或重新切回跟随手机。

## 底栏与下载页

底部只有一条**悬浮底栏**（贴在导航栏上方的胶囊 Dock，不再有贴底的整条导航栏）：
首页时它是原来的悬浮工具条——回到顶部 / 筛选 / 切换视图 / 下载入口 / 更多操作，最右是「找包」主按钮
（下载中下载图标变主色并在右上角显示百分比）；切到下载页后同一位置变成「列表 / 下载」两枚页签。
下载页顶部是标题栏，右上角齿轮打开「下载设置」面板（并发线程数 1–256 滑杆 + 预设、固定的保存位置说明都在里面，不再提供自定义下载路径）；
标题栏下方是两枚并排入口：「本地包解析」（SAF 选 OTA ZIP 或裸 payload.bin，按 URI 随机读取、不复制文件、不需存储权限）
和「直链解析」（粘贴 OTA 直链，远程读清单后按需提取分区）。再往下是「下载任务」卡片（百分比 / 速度 / 剩余时间 /
暂停（双竖线图标）/ 继续（三角播放图标）/ 取消 / 重试）与「已下载文件」列表（单行紧凑卡片，解析 + 删除）。

首页顶部原来的 MagicOS 版本芯片行已删除，版本筛选统一放在数据概览卡底部的「版本」chip 里（弹出「MagicOS 版本」面板）；
排序方式同样只在这一行（`sortChip`），不占底栏空间。

## 下载 / 解析：直接读链接，或下载整包

任意入口点「下载」（详情页「下载全量包」、卡片下载图标、找包结果）都会先弹确认框：

- **解析**：不下载整包。用 HTTP Range 直接读取 OTA 直链里的 ZIP 目录、payload 清单与 metadata，
  打开解析页后勾选分区（如 boot / init_boot / system），只下载所选分区并统一打包成一个 ZIP。
  实现见 `Store.parseLink()` → `ExController.openUrl()` → `payload/HttpSource.kt`；
  服务器不支持 Range 时会明确报错并提示先下载整包。
- **仅下载**：只把完整 OTA ZIP 下载到本地，稍后可在下载页手动点「解析」。
- 下载页的「直链解析」可粘贴任意 OTA 直链（OTA ZIP 或裸 payload.bin）走同样的远程解析流程。

## 内置下载

点「下载全量包」后进入应用内下载（`ui/TransferUi.kt` + `data/Downloader.kt`），思路参考 gopeed：

- **探测**：先发 `Range: bytes=0-0`，从 `Content-Range` 读总长度并确认服务端支持范围请求；
  不支持时自动退回单连接整包下载。Honor CDN 实测返回 `206` + `accept-ranges: bytes`。
- **多连接分块**：分块大小 `max(1 MiB, min(4 MiB, total / 32))`，并发连接数 = 下载线程数设置
  （默认 8，1–256 可调，见下）且不超过块数；共享原子计数器领块（工作窃取，慢连接不会拖死整体）。
- **线程数可调**：下载页右上角齿轮 →「下载设置」面板里的「下载线程数」提供 1–256 滑杆与 8/16/32/64/128/256 预设，保存在
  SharedPreferences（键 `dl.conns`）；运行中调整立即生效——调高时补开新连接，调低时多余连接在完成
  当前分块后退出，已完成分块不会重下。
- **稳健性**：连接逐个错峰建立；单块失败按 500ms×2^n 指数退避重试 5 次并回滚已计字节；
  后台存 `.part` 预分配数据文件 + `.part.json` 进度日志（已完成块列表）。
- **可控**：面板显示百分比、已下载/总大小、实时速度、连接数和 ETA；支持暂停、继续（断点续传并标记「已续传」）、
  取消（删临时文件）、失败重试；App 被杀后下次启动 `DlController.restore()` 会恢复未完成的下载。
- **保存位置（统一、不可改）**：固定保存到公共目录 `Download/HonorOtaFinder/<系统版本>/`，按包的系统版本
  自动创建版本文件夹，例如 `Download/HonorOtaFinder/11.0.0.127/11.0.0.127_983710.zip`。
  已下载列表会扫描 `Download/HonorOtaFinder/` 下的版本子文件夹（也兼容旧版直接放在该根目录里的包），
  只识别本应用命名的 `版本_数字.zip`，不会动目录里的其它压缩包。
  Android 11+ 没有「所有文件访问」权限时公共目录不可写，自动回退到应用私有目录
  `Android/data/github.lovelisy.honorotafinder/files/HonorOtaFinder/<版本>/`，下载设置面板里会标「待授权」
  并提供「去授权」，授权返回后自动切回公共 Download。自定义下载路径 / 文件管理器选目录已在 2.8.0 移除。

## 内置解析与提取

在「下载」页点「解析分区」、已下载文件行的「解析」、或顶部「本地包解析」/「直链解析」，
进入解析页（`ui/TransferUi.kt` 的 `ParseScreen` + `data/Extractor.kt` + `payload/` 目录，
解析/提取核心移植自 [PayloadDumper-Flux](https://github.com/kexi1412/PayloadDumper-Flux)，Apache-2.0）：

- 直接按 ZIP 结构定位 STORED 的 `payload.bin`（支持 ZIP64 与带注释的包），解析 CrAU 头与
  `DeltaArchiveManifest`（手写 protobuf wire 解码，不依赖 protoc）；本地文件走 SAF `UriSource` 随机读取，
  远程直链走 `HttpSource`（每次带 `Range: bytes=start-end` 的 206 随机读取，校验 Content-Range 起点，瞬时失败退避重试 3 次），
  因此解析阶段只发少量请求读取目录与清单，下载所选分区时也只读取这些分区对应的数据块。
- **固件信息卡**：从包内 `META-INF/com/android/metadata.pb` / `metadata` 与清单补丁级别读取目标系统版本、
  安全补丁、构建指纹（`FirmwareMetadata`，缺失显示未知，不读取本机系统）。
- 支持 `REPLACE` / `REPLACE_BZ` / `REPLACE_XZ`，以及未知类型按魔数嗅探 zstd / xz / bz2 解压；
  `ZERO` / `DISCARD` 写零。差分类操作（SOURCE_COPY / BSDIFF / PUFFDIFF 等）需要源镜像，会在列表里标为「不可提取」。
- 分区列表带搜索框，显示大小、操作数量与类型摘要；**默认不勾选任何分区**（2.8.0 起），
  可用「全选 / 清空」或逐行点击勾选；行内不再有单独的「提取」按钮，底部只有一个
  「打包下载 N 个分区（大小）」主按钮，未勾选时禁用并提示先勾选。
- **统一打成一个 ZIP**：勾选的多个分区会全部合并打包为单个 ZIP（ZIP64 自动启用，Deflate 最快档），
  文件名为 `<版本>_<分区名用 - 连接>.zip`（名字过长时退化为 `<版本>_<N>_partitions.zip`），
  不再在目录里散落多个 `.img`；临时镜像在打包完成后立即清理。
- 下载中行内显示进度条与百分比，底部显示阶段（分区名或「打包 ZIP」）与总进度；完成后每行标「校验通过」，
  底部显示 ZIP 路径与「复制路径 / 完成」。多工作线程并发提取 + 断点续提（`.resume` 日志绑定 manifest 身份与
  每条操作的 CRC32），每条操作数据块与最终镜像都做 SHA-256 校验。
- **输出目录（统一、不可改）**：与下载包同一个版本文件夹 `Download/HonorOtaFinder/<版本>/`，
  例如 `Download/HonorOtaFinder/11.0.0.127/11.0.0.127_boot-init_boot.zip`；没有「所有文件访问」权限时
  先落在应用私有目录 `Android/data/github.lovelisy.honorotafinder/files/HonorOtaFinder/<版本>/`，
  解析页顶部输出目录条可点「存到 Download」授权后改存公共目录。

依赖：`commons-compress`（bz2）、`xz`（1.10）、`aircompressor`（zstd），均已打进 APK。

## 致谢与许可

- Payload 解析/提取核心参考并移植自 [PayloadDumper-Flux](https://github.com/kexi1412/PayloadDumper-Flux)（Apache License 2.0）。
- 下载器（多连接分块、工作窃取、断点续传）的设计思路参考 [gopeed](https://github.com/GopeedLab/gopeed)（GPL-3.0，仅参考思路，未使用其代码）。

## 测试

```bash
./gradlew :app:testDebugUnitTest         # 数据层 + Compose 交互（Robolectric）+ 截图
```

- `DownloadTest`：本地 HTTP 服务验证多连接下载、暂停/续传、无 Range 回退、线程数持久化、按版本建文件夹与统一根目录。
- `StorageTest`：固定根目录 `Download/HonorOtaFinder`、按版本创建子目录、版本片段清理、路径展示。
- `PayloadTest`：合成 payload 验证解析/提取/校验/断点/增量拒绝，另含真实 MagicOS 11 清单（versionID 983710）解析测试。
- `ExtractFlowTest`：从 zip 解析（不默认勾选）到所选分区打包成单个 ZIP 的整条链路，并含本地 Range 服务器模拟的
  「远程链接解析 → 只下载所选分区并打包」测试。

截图输出到 `app/build/screenshots/*.png`。
