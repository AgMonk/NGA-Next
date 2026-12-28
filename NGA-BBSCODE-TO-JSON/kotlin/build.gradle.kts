plugins {
    kotlin("jvm") version "2.1.0"
}

group = "com.nga.bbscode"
version = "0.2.0"

repositories {
    mavenCentral()
}

dependencies {
    // 纯 Kotlin：无 Jackson、无 Android 依赖（AST + 手写 JSON 输出只在调试用）
    testImplementation("org.jetbrains.kotlin:kotlin-test")
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.10.2")
}

kotlin {
    // Android App 直接依赖本库，产物按 JVM 11（App 侧 sourceCompatibility 17 向下兼容）
    jvmToolchain(17)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

tasks.withType<Test> {
    useJUnitPlatform()
}
