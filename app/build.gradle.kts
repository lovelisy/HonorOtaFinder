import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// ---------------------------------------------------------------------------
// 签名与版本配置
// 优先级：命令行 -P 参数 > 根目录 keystore.properties；都没有时 Release
// 回退 debug 签名（仅供本地自装测试）。公开仓库不含签名密钥，
// 官方包请下载 Releases 中的 APK。
// ---------------------------------------------------------------------------
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun signingValue(gradleKey: String, propKey: String): String? =
    (findProperty(gradleKey) as String?)?.takeIf { it.isNotBlank() }
        ?: keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }

val customKsFile = signingValue("keystore.file", "storeFile")
val customKsStorePass = signingValue("keystore.storePassword", "storePassword")
val customKsAlias = signingValue("keystore.keyAlias", "keyAlias")
val customKsKeyPass = signingValue("keystore.keyPassword", "keyPassword")

data class ReleaseSigning(val file: File, val storePass: String, val alias: String, val keyPass: String)

val releaseSigning: ReleaseSigning? = if (customKsFile != null) {
    val f = rootProject.file(customKsFile)
    if (!f.exists()) throw GradleException("keystore 文件不存在：${f.absolutePath}")
    val sp = customKsStorePass ?: throw GradleException("缺少 storePassword（-Pkeystore.storePassword 或 keystore.properties 的 storePassword）")
    val al = customKsAlias ?: throw GradleException("缺少 keyAlias（-Pkeystore.keyAlias 或 keystore.properties 的 keyAlias）")
    ReleaseSigning(f, sp, al, customKsKeyPass ?: sp)
} else {
    null
}

android {
    namespace = "github.lovelisy.honorotafinder"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "github.lovelisy.honorotafinder"
        minSdk = 24
        targetSdk = 37
        versionCode = (findProperty("app.versionCode") as String?)?.toInt() ?: 27
        versionName = (findProperty("app.versionName") as String?) ?: "2.9.2"
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = releaseSigning.file
                storePassword = releaseSigning.storePass
                keyAlias = releaseSigning.alias
                keyPassword = releaseSigning.keyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (releaseSigning != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core:1.19.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // payload.bin 解压：bzip2 / xz / zstd
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    implementation("io.airlift:aircompressor:0.27")
}
