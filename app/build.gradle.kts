import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.cloud123.app"
    buildToolsVersion = "37.0.0"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // Keep the existing applicationId so signed installs can update in place.
        // The visible app name and launcher artwork explicitly identify this as third-party.
        applicationId = "com.cloud123.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 104068
        versionName = "1.2.68"
        // 内置 TMDB v3 Key（可在「我的 → 媒体整理」里覆盖）；官方域名不可达时 TmdbApi 会切到 api.tmdb.org。
        buildConfigField("String", "TMDB_API_KEY", "\"8265bd1679663a7ea12ac168da84d2e8\"")
    }

    signingConfigs {
        // 国内 ROM 的包安装器普遍只认 v1(JAR) 签名，缺了会报“解析包出现问题”；
        // 这里显式打开 v1+v2+v3，兼容老安装器与新系统。
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        if (keystorePropertiesFile.exists()) create("release") {
            val props = keystoreProperties
            storeFile = rootProject.file(props.getProperty("storeFile"))
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias")
            keyPassword = props.getProperty("keyPassword")
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // 插件源码仅进入单测，正式 APK 只包含插件宿主和共享服务。
    sourceSets.getByName("test").kotlin.srcDir(rootProject.file("resource-plugins"))

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    androidResources {
        noCompress += "png"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.work.runtime)
    implementation("androidx.webkit:webkit:1.14.0")

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.miuix.ui)
    implementation(libs.miuix.preference)
    implementation(libs.miuix.blur)
    implementation(libs.miuix.glass)
    implementation(libs.miuix.icons.symbol)
    implementation(libs.miuix.squircle)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation("org.jsoup:jsoup:1.18.3")
    implementation(libs.kotlinx.serialization.json)
    // 用户输入正则使用线性时间匹配，不在后台遗留不可取消的回溯线程。
    implementation("com.google.re2j:re2j:1.8")
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.database)
    implementation(libs.nextlib.media3ext)
    // MIT libass/Media3 integration: full ASS/SSA rendering, including Matroska attachments.
    implementation("io.github.peerless2012:ass-media:0.5.1")
    implementation(libs.androidx.media3.effect)
    // MIT PikPak KMP SDK (Ktor compileOnly baseline is 3.1.1, which aligns with OkHttp 4.12.0).
    implementation(libs.pikpak.kotlin)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    // Pure Java subtitle archive extractors: 7Z (commons-compress + xz) and RAR4/5/7 (junrar 8).
    implementation(libs.commons.compress)
    implementation(libs.tukaani.xz)
    implementation(libs.junrar)

    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
}

apply(from = "resource-plugins.gradle")
