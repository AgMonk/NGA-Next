import java.text.SimpleDateFormat
import java.util.Date
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    id("kotlin-parcelize")
}

// 签名配置：环境变量（CI Secrets）优先，其次本地 jks/props.properties（不入仓，见 .gitignore）；
// 两者都没有就跳过签名——保证 fork/新机器 clone 下来直接能 assembleDebug / 未签名 release（§10.1）。
val signingPropsFile = rootProject.file("jks/props.properties")
val signingProps = Properties().apply {
    if (signingPropsFile.exists()) signingPropsFile.inputStream().use { load(it) }
}

fun signingValue(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: signingProps.getProperty(propKey)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("ANDROID_STORE_FILE", "RELEASE_FILE")
val releaseKeyAlias = signingValue("ANDROID_KEY_ALIAS", "RELEASE_KEY_ALIAS")
val releaseStorePassword = signingValue("ANDROID_STORE_PASSWORD", "RELEASE_STORE_PASSWORD")
val releaseKeyPassword = signingValue("ANDROID_KEY_PASSWORD", "RELEASE_KEY_PASSWORD")
val hasReleaseSigning = releaseStoreFile != null && releaseKeyAlias != null &&
    releaseStorePassword != null && releaseKeyPassword != null

fun buildTime(): String = SimpleDateFormat("yyyyMMdd-HHmm").format(Date())

android {
    namespace = "com.nga.next"
    compileSdk {
        // 37.1：Compose 1.13.x 等依赖要求 minor API level >= 1（见 开发计划 §3.2）
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "com.nga.next"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                keyAlias = releaseKeyAlias
                storePassword = releaseStorePassword
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 无签名时产出未签名包但不报错（fork / PR 的 release 构建仍可用，§10.1）
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidComponents {
        onVariants { variant ->
            variant.outputs.forEach { output ->
                output.outputFileName.set("NGA-Next-${variant.name}-${buildTime()}.apk")
            }
        }
    }
}

ksp {
    // Room schema 落地，供迁移测试比对（§5.8）
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)

    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.gif)

    implementation(libs.mmkv)
    implementation(libs.jsoup)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)

    // API 模块：复合构建替换（settings.gradle.kts 的 includeBuild），版本号仅占位
    implementation("com.nga.webapi:nga-web-api-kotlin:0.1.0")

    // BBCode 解析库：纯 Kotlin，复合构建，版本号仅占位
    implementation("com.nga.bbscode:nga-bbscode-to-json:0.2.0")

    testImplementation(libs.junit)
    testImplementation(libs.turbine)
    testImplementation(libs.coroutines.android)
    testImplementation(libs.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
