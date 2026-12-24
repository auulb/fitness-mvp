import org.gradle.api.tasks.testing.Test

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.baselineprofile) apply false
}

subprojects {
    tasks.withType<Test>().configureEach {
        testLogging {
            events("failed", "skipped")
        }
        // Robolectric android-all 依赖优先走阿里云镜像，避免海外下载超时
        systemProperty("robolectric.dependency.repo.url", "https://maven.aliyun.com/repository/central")
        systemProperty("robolectric.dependency.repo.id", "aliyun-central")
    }
}
