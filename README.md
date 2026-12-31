# HonorOtaFinder（Android 原生版）

Kotlin + Jetpack Compose 客户端，包名 `github.lovelisy.honorotafinder`。

官方 APK 请从 [Releases](https://github.com/lovelisy/HonorOtaFinder/releases) 下载；网页版：[lovelisy.github.io/HonorOtaFinder](https://lovelisy.github.io/HonorOtaFinder/)。

## 环境

- JDK 17+
- Android SDK（platform 37.2、build-tools 37.x）
- 用环境变量 `ANDROID_HOME` 指定 SDK，或写进 `local.properties`（`sdk.dir=/path/to/android-sdk`，已加入 `.gitignore`）
- Gradle 无需单独安装，仓库自带 Gradle Wrapper（Gradle 9.8.2）

## 构建

```bash
./gradlew :app:assembleRelease      # release APK → app/build/outputs/apk/release/app-release.apk
./gradlew :app:assembleDebug        # debug APK
./gradlew :app:testDebugUnitTest    # 单元测试，截图输出到 app/build/screenshots/*.png
```

Windows 用 `gradlew.bat`；也可以直接用 Android Studio 打开工程根目录构建。工程不依赖 shell 脚本，版本号与签名都由 Gradle 配置和文本属性文件决定。

## 版本号

写在根目录 `gradle.properties`：

```properties
app.versionCode=25
app.versionName=2.9.0
```

升级时改这两行，或临时用命令行覆盖：

```bash
./gradlew :app:assembleRelease -Papp.versionCode=26 -Papp.versionName=2.9.1
```

## 签名

公开仓库不包含任何签名密钥。Release 构建按以下顺序解析签名：

1. 命令行 `-P` 参数
2. 根目录 `keystore.properties`
3. 两者都没有时回退 debug 签名（可安装，仅供自用测试，不能覆盖官方包）

官方版本使用固定签名，可覆盖安装官方旧版；自行构建的包签名不同，需先卸载旧版。

### 1. `keystore.properties`（推荐）

复制 `keystore.properties.example` 为 `keystore.properties`（已加入 `.gitignore`），填写：

```properties
storeFile=/absolute/path/to/your-release.jks
storePassword=你的keystore密码
keyAlias=你的key别名
keyPassword=你的key密码
```

### 2. 命令行参数

```bash
./gradlew :app:assembleRelease \
  -Pkeystore.file=$HOME/keys/my.jks -Pkeystore.storePassword=密码 \
  -Pkeystore.keyAlias=mykey -Pkeystore.keyPassword=密码
```

### 生成新 keystore

```bash
keytool -genkeypair -v -keystore keystore/my-release.jks -storetype PKCS12 \
  -alias mykey -keyalg RSA -keysize 2048 -validity 10000
```

生成后按方式 1 写入 `keystore.properties`。`.jks` 与密码需自行备份，丢失后新包无法覆盖旧包，只能卸载重装。

注意：Android 只允许「同一包名 + 同一签名证书 + `versionCode` 不低于已装版本」的 APK 覆盖安装；更换签名需先卸载旧版一次。

## 致谢与许可

- Payload 解析 / 提取核心移植自 [PayloadDumper-Flux](https://github.com/kexi1412/PayloadDumper-Flux)（Apache License 2.0）。
- 下载器设计思路参考 [gopeed](https://github.com/GopeedLab/gopeed)（GPL-3.0，仅参考思路，未使用其代码）。
