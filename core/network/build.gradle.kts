plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

fun resolveApiBaseUrl(defaultUrl: String, releaseBuild: Boolean): String {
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
    namespace = "com.fitness.core.network"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        minSdk = 26
        val wechatAppId = (project.findProperty("wechatAppId") as String?) ?: System.getenv("WECHAT_APP_ID") ?: ""
        buildConfigField("String", "WECHAT_APP_ID", "\"$wechatAppId\"")
    }

    buildTypes {
        debug {
            buildConfigField("String", "API_BASE_URL", "\"${resolveApiBaseUrl("http://10.0.2.2:3000", releaseBuild = false)}\"")
        }
        release {
            buildConfigField("String", "API_BASE_URL", "\"${resolveApiBaseUrl("https://api.example.invalid", releaseBuild = true)}\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.kotlinx.coroutines.android)

    // T06 支付 SDK：仅封装在支付网关桥内部按需懒调用，不在 Application.onCreate 初始化
    api(libs.wechat.sdk.android)
    implementation(libs.alipay.sdk.android)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.robolectric)
}

// 微信 OpenSDK 6.8.34 的 SendAuth.Req/Resp 为 Java 7 编译且缺少 StackMapTable，
// 仅测试 JVM 关闭字节码校验以便直接构造真实 SDK 请求/回调对象（不影响打包与真机 ART 运行）。
tasks.withType<Test>().configureEach {
    jvmArgs("-noverify")
}
