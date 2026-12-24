plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.baselineprofile)
}

import java.util.Properties

val keystorePropertiesFile = rootProject.file("keystore.properties")
val hasReleaseKeystoreProperties = keystorePropertiesFile.isFile

fun resolveAppApiBaseUrl(defaultUrl: String, releaseBuild: Boolean): String {
    val propValue = (project.findProperty("apiBaseUrl") as String?)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv("API_BASE_URL")?.trim()?.takeIf { it.isNotEmpty() }
    val candidate = propValue ?: defaultUrl
    val isLoopback = candidate.startsWith("http://10.0.2.2") ||
        candidate.startsWith("http://localhost") ||
        candidate.startsWith("http://127.0.0.1")
    if (releaseBuild) {
        val placeholder = "https://api.example.invalid"
        val effective = if (isLoopback) placeholder else candidate
        if (effective == placeholder || isLoopback) {
            if ((project.findProperty("requireRealApiUrl") as String?) == "true") {
                error("Release 使用占位/回环 API_BASE_URL（$candidate），正式打包请传 -PapiBaseUrl=https://...")
            }
            logger.warn("Release 使用占位 API_BASE_URL，正式打包请传 -PapiBaseUrl=https://...")
        }
        return effective
    }
    return candidate
}

android {
    namespace = "com.fitness.app"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    ndkVersion = "26.3.11579264"

    defaultConfig {
        applicationId = "com.fitness.mvp"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "ICP_FILING_NUMBER", "\"${(project.findProperty("icpFilingNumber") as String?) ?: System.getenv("ICP_FILING_NUMBER") ?: "京ICP备XXXXXXXX号"}\"")
        buildConfigField("String", "SUPPORT_EMAIL", "\"${(project.findProperty("supportEmail") as String?) ?: System.getenv("SUPPORT_EMAIL") ?: ""}\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseKeystoreProperties) {
            create("releaseTest") {
                val props = Properties()
                keystorePropertiesFile.inputStream().use { props.load(it) }
                storeFile = file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "API_BASE_URL", "\"${resolveAppApiBaseUrl("http://10.0.2.2:3000", false)}\"")
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            ndk {
                // debug 多 ABI 方便模拟器与本地测试
                abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
            }
        }
        release {
            buildConfigField("String", "API_BASE_URL", "\"${resolveAppApiBaseUrl("https://api.example.invalid", true)}\"")
            // 开启 R8 与资源压缩（规格 8.3 包体积预算）
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 本地验收签名：存在 keystore.properties（已 gitignore）时用其指定测试 keystore，
            // 否则回退 debug keystore 跑通 R8 验收；生产上架必须配置正式 storeFile 与密码（严禁提交生产密码）
            signingConfig = if (hasReleaseKeystoreProperties) {
                signingConfigs.getByName("releaseTest")
            } else {
                signingConfigs.getByName("debug")
            }
            ndk {
                // 正式包仅 arm64-v8a（规格 1.1 / ADR-0002）
                abiFilters += listOf("arm64-v8a")
            }
        }
        // benchmark / nonMinifiedRelease 变体由 androidx.baselineprofile 插件自动创建（非 debuggable，供基准测试使用）
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:database"))
    implementation(project(":core:network"))
    implementation(project(":core:engine"))
    implementation(project(":engine:rust"))
    implementation(project(":feature:home"))
    implementation(project(":feature:workout"))
    implementation(project(":feature:billing"))
    implementation(project(":feature:enterprise"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.profileinstaller)

    // Baseline Profile 生成模块（androidx.baselineprofile 插件消费该配置产出 baseline.prof）
    "baselineProfile"(project(":baselineprofile"))

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
}
