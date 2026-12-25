pluginManagement {
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/central") }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/central") }
        google()
        mavenCentral()
    }
}

rootProject.name = "FitnessMVP"

// 规格 8.2 全部 10 个 Gradle 模块一次性注册，后续票据不要重复修改本文件
include(":app")
include(":core:ui")
include(":core:database")
include(":core:network")
include(":core:engine")
include(":feature:home")
include(":feature:workout")
include(":feature:billing")
include(":feature:enterprise")
include(":engine:rust")

// T10：Baseline Profile 生成与 Macrobenchmark 模块（规格 8.3 性能验收）
include(":baselineprofile")
include(":macrobenchmark")

project(":engine:rust").projectDir = file("engine/rust")
