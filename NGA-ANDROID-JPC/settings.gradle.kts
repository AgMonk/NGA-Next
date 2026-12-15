pluginManagement {
    repositories {
        mavenLocal()
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/jcenter") }
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        maven { url = uri("https://maven.aliyun.com/repository/spring-plugin") }
        maven { url = uri("https://www.jitpack.io") }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenLocal()
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        maven { url = uri("https://maven.aliyun.com/repository/jcenter") }
        maven { url = uri("https://www.jitpack.io") }
        google()
        mavenCentral()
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
