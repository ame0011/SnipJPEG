import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.aboutLibraries)
}

// libjpeg-turbo は CMake 経由で静的リンクされるため Gradle 依存として収集されない。
// config ディレクトリの JSON で About 画面のライセンス一覧に手動追加する。
aboutLibraries {
    collect {
        configPath = file("aboutlibraries-config")
    }
}

// リリース署名の秘密情報。keystore.properties は .gitignore 済みでコミットしない。
// ファイルが無い環境（CI 等）では未署名のリリースビルドになる。
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

// Axionが解決したVersionをAndroidのversionName/versionCodeにも反映する。
// SNAPSHOTはversionNameに保持し、versionCodeはmajor.minor.patchから算出する。
val androidVersionName = rootProject.version.toString()
val semanticVersion = androidVersionName.removeSuffix("-SNAPSHOT")
val versionParts = semanticVersion.split(".")
require(versionParts.size == 3) {
    "AxionのVersionはmajor.minor.patch形式である必要があります: $androidVersionName"
}
val majorVersion = versionParts[0].toInt()
val minorVersion = versionParts[1].toInt()
val patchVersion = versionParts[2].toInt()
require(minorVersion in 0..999 && patchVersion in 0..999) {
    "versionCodeを一意にするため、minorとpatchは0〜999である必要があります: $androidVersionName"
}
val androidVersionCode = majorVersion * 1_000_000 + minorVersion * 1_000 + patchVersion

android {
    namespace = "com.amesingularity.snipjpeg"

    // AGP 更新でデフォルト NDK が変わっても同じツールチェーンで再現できるよう固定する
    ndkVersion = "28.2.13676358"

    // インストール済み最新のプラットフォーム (android-37.1) を使用
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.amesingularity.snipjpeg"
        minSdk {
            version = release(24)
        }
        targetSdk {
            version = release(37)
        }
        versionCode = androidVersionCode
        versionName = androidVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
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
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    // Compose BOM が各 Compose ライブラリのバージョンをまとめる
    implementation(platform(libs.androidx.compose.bom))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.navigationevent)
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.aboutlibraries.compose.m3)
    implementation(libs.coil.compose)
    implementation(libs.konfetti.compose)

    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.leakcanary.android)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
