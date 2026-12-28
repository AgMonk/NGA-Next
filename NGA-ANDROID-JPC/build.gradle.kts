// NGA-Next Android 客户端根构建脚本
// 版本一律走 gradle/libs.versions.toml，不在这里写死
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
