pluginManagement {
    repositories {
        // 本机（国内网络）优先 aliyun 镜像；CI（GitHub 海外 runner，自动注入 CI=true）只走官方源。
        // 实测 aliyun 偶发 HTTP 502 会让 Gradle 插件解析直接失败且不自动回退下一个仓库（2026-12-19 CI）。
        if (System.getenv("CI").isNullOrBlank()) {
            mavenLocal()
            maven { url = uri("https://maven.aliyun.com/repository/public") }
            maven { url = uri("https://maven.aliyun.com/repository/google") }
            maven { url = uri("https://maven.aliyun.com/repository/jcenter") }
            maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
            maven { url = uri("https://maven.aliyun.com/repository/spring-plugin") }
        }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
        maven { url = uri("https://www.jitpack.io") }
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (System.getenv("CI").isNullOrBlank()) {
            mavenLocal()
            maven { url = uri("https://maven.aliyun.com/repository/google") }
            maven { url = uri("https://maven.aliyun.com/repository/public") }
            maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
            maven { url = uri("https://maven.aliyun.com/repository/jcenter") }
        }
        google()
        mavenCentral()
        maven { url = uri("https://www.jitpack.io") }
    }
}

rootProject.name = "NGA-Next"
include(":app")

// API 模块不单独发布：走复合构建，debug/release 都从源码编译（D9）
includeBuild("../NGA-WEB-API/kotlin")

// BBCode 解析库同理：不发布、不入 jitpack，App 每次构建从源码编（开发计划 §6.1）
// 目录同样叫 kotlin，必须显式给 build name，否则和上一个 includeBuild 的 build path 撞车
includeBuild("../NGA-BBSCODE-TO-JSON/kotlin") {
    name = "nga-bbscode"
}