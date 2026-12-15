plugins {
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.serialization") version "2.5.0"
}

group = "com.nga.webapi"
version = "0.1.0"

kotlin {
    jvmToolchain(17)
}

dependencies {
    // 对外暴露 okhttp / coroutines / serialization，App 侧不再单独声明版本
    api("com.squareup.okhttp3:okhttp:5.5.1")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    api("org.jsoup:jsoup:1.24.1")

    testImplementation("junit:junit:4.13.2")
}

tasks.withType<Test> { useJUnit() }
