plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 签名信息只从环境变量读，绝不写进仓库：
//   RELEASE_STORE_FILE      keystore 路径（相对仓库根目录或绝对路径）
//   RELEASE_STORE_PASSWORD  仓库口令
//   RELEASE_KEY_ALIAS       别名
//   RELEASE_KEY_PASSWORD    别名口令
// 没有配这些变量时，release 包不签名（assembleRelease 仍能产出未签名 APK），
// debug 构建不受影响。
val releaseStoreFile: String? = System.getenv("RELEASE_STORE_FILE")
    ?.takeIf { it.isNotBlank() }

android {
    namespace = "com.fe.fonteditor"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.fe.fonteditor"
        minSdk = 26
        targetSdk = 34
        versionCode = 23
        versionName = "1.10.2"
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = System.getenv("RELEASE_STORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (releaseStoreFile != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.0")
    implementation("androidx.core:core-ktx:1.13.1")
    // Magisk 字体模块里的字体是 .ttf.xz / .ttc.xz，需要 XZ 解码（纯 Java，体积约 110KB）
    implementation("org.tukaani:xz:1.9")
    testImplementation("junit:junit:4.13.2")
}
