import java.util.Properties

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val rustTargetDir = layout.projectDirectory.dir("target").asFile
val uniffiOutDir = layout.buildDirectory.dir("generated/uniffi").get().asFile
val jniLibsOutDir = layout.buildDirectory.dir("generated/rustJniLibs").get().asFile
val hostLibExtension = when {
    System.getProperty("os.name").lowercase().contains("mac") -> "dylib"
    System.getProperty("os.name").lowercase().contains("win") -> "dll"
    else -> "so"
}
val hostReleaseLibFile = File(rustTargetDir, "release/${if (hostLibExtension == "dll") "" else "lib"}fitness_engine_rust.$hostLibExtension")
val hostDebugLibFile = File(rustTargetDir, "debug/${if (hostLibExtension == "dll") "" else "lib"}fitness_engine_rust.$hostLibExtension")
val androidSoFile = File(rustTargetDir, "aarch64-linux-android/release/libfitness_engine_rust.so")

// 本机 macOS 交叉/宿主链接环境：不写入 .cargo/config.toml，避免把机器绝对路径提交进 git
fun commandLineSdkDir(): String {
    System.getenv("ANDROID_HOME")?.let { return it }
    val props = Properties()
    val localProps = rootProject.file("local.properties")
    if (localProps.isFile) {
        localProps.inputStream().use { props.load(it) }
        props.getProperty("sdk.dir")?.let { return it }
    }
    return "${System.getProperty("user.home")}/Library/Android/sdk"
}

fun resolveNdkLinker(): File {
    val ndkRoot = File(commandLineSdkDir(), "ndk")
    val preferred = File(ndkRoot, "26.3.11579264")
    val ndkDir = if (preferred.isDirectory) preferred else ndkRoot.listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.name }
        ?: preferred
    val prebuiltDir = File(ndkDir, "toolchains/llvm/prebuilt")
    val osName = System.getProperty("os.name").lowercase()
    val candidateDirs = when {
        osName.contains("mac") -> listOf("darwin-arm64", "darwin-x86_64")
        osName.contains("linux") -> listOf("linux-x86_64")
        osName.contains("win") -> listOf("windows-x86_64")
        else -> emptyList()
    }
    val hostPrebuilt = candidateDirs.map { File(prebuiltDir, it) }.firstOrNull { it.isDirectory }
        ?: prebuiltDir.listFiles()?.firstOrNull { it.isDirectory }
        ?: File(prebuiltDir, candidateDirs.firstOrNull() ?: "linux-x86_64")
    val clangSuffix = if (osName.contains("win")) ".cmd" else ""
    return File(hostPrebuilt, "bin/aarch64-linux-android24-clang$clangSuffix")
}

fun cargoEnv(): Map<String, String> {
    val env = linkedMapOf<String, String>()
    env["CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER"] = resolveNdkLinker().absolutePath
    if (System.getProperty("os.name").lowercase().contains("mac") && System.getenv("SDKROOT") == null) {
        // 避开本机 CLT MacOSX27 .tbd 与 ld 版本不兼容问题，优先使用已安装的 15..26 SDK
        val sdkDir = File("/Library/Developer/CommandLineTools/SDKs")
        val candidates = sdkDir.listFiles { f ->
            f.isDirectory && Regex("MacOSX\\d+(\\.\\d+)?\\.sdk").matches(f.name)
        }?.sortedByDescending {
            val parts = it.name.removePrefix("MacOSX").removeSuffix(".sdk").split(".")
            (parts[0].toIntOrNull() ?: 0) * 1000 + (parts.getOrNull(1)?.toIntOrNull() ?: 0)
        } ?: emptyList()
        val preferred = candidates.firstOrNull {
            val major = it.name.removePrefix("MacOSX").removeSuffix(".sdk").substringBefore(".").toIntOrNull() ?: 0
            major in 15..26
        } ?: candidates.firstOrNull()
        preferred?.let { env["SDKROOT"] = it.absolutePath }
    }
    return env
}

val cargoPath = run {
    val cargoBin = File(System.getProperty("user.home"), ".cargo/bin")
    val pathEnv = System.getenv("PATH") ?: ""
    listOf(cargoBin.absolutePath, pathEnv).filter { it.isNotBlank() }.joinToString(File.pathSeparator)
}
val cargoExe: String = run {
    val userCargo = File(System.getProperty("user.home"), ".cargo/bin/cargo")
    if (userCargo.canExecute()) return@run userCargo.absolutePath
    val dirs = (System.getenv("PATH") ?: "").split(File.pathSeparator)
    val found = dirs.asSequence().map { File(it, "cargo") }.firstOrNull { it.canExecute() }
    found?.absolutePath ?: "cargo"
}

val buildRustHostDebugLib = tasks.register<Exec>("buildRustHostDebugLib") {
    workingDir = projectDir
    environment("PATH", cargoPath)
    environment(cargoEnv())
    commandLine(cargoExe, "build", "--locked", "--lib", "--manifest-path", File(projectDir, "Cargo.toml").absolutePath)
    inputs.files("Cargo.toml", "Cargo.lock", "src/lib.rs")
    outputs.file(hostDebugLibFile)
}

val buildRustHostReleaseLib = tasks.register<Exec>("buildRustHostReleaseLib") {
    workingDir = projectDir
    environment("PATH", cargoPath)
    environment(cargoEnv())
    commandLine(cargoExe, "build", "--release", "--locked", "--lib", "--manifest-path", File(projectDir, "Cargo.toml").absolutePath)
    inputs.files("Cargo.toml", "Cargo.lock", "src/lib.rs")
    outputs.file(hostReleaseLibFile)
}

val buildRustAndroidRelease = tasks.register<Exec>("buildRustAndroidRelease") {
    workingDir = projectDir
    environment("PATH", cargoPath)
    environment(cargoEnv())
    commandLine(
        cargoExe, "build", "--release", "--locked",
        "--target", "aarch64-linux-android",
        "--manifest-path", File(projectDir, "Cargo.toml").absolutePath,
    )
    inputs.files("Cargo.toml", "Cargo.lock", "src/lib.rs")
    outputs.file(androidSoFile)
}

val syncRustJniLibs = tasks.register<Copy>("syncRustJniLibs") {
    dependsOn(buildRustAndroidRelease)
    from(androidSoFile) { into("arm64-v8a") }
    into(jniLibsOutDir)
}

val buildUniFFIBindgen = tasks.register<Exec>("buildUniFFIBindgen") {
    workingDir = projectDir
    environment("PATH", cargoPath)
    environment(cargoEnv())
    commandLine(
        cargoExe, "build", "--release", "--locked",
        "--bin", "uniffi-bindgen", "--features", "bindgen-cli",
        "--manifest-path", File(projectDir, "Cargo.toml").absolutePath,
    )
    inputs.files("Cargo.toml", "Cargo.lock", "uniffi-bindgen.rs")
    val bindgenBin = File(rustTargetDir, "release/uniffi-bindgen${if (hostLibExtension == "dll") ".exe" else ""}")
    outputs.file(bindgenBin)
}

val generateUniFFIBindings = tasks.register<Exec>("generateUniFFIBindings") {
    dependsOn(buildRustHostDebugLib, buildUniFFIBindgen)
    workingDir = projectDir
    environment("PATH", cargoPath)
    environment(cargoEnv())
    val bindgenBin = File(rustTargetDir, "release/uniffi-bindgen")
    commandLine(
        bindgenBin.absolutePath, "generate",
        "--language", "kotlin",
        "--no-format",
        "--out-dir", uniffiOutDir.absolutePath,
        "--library", hostDebugLibFile.absolutePath,
    )
    inputs.files("src/lib.rs", hostDebugLibFile)
    outputs.dir(uniffiOutDir)
}

android {
    namespace = "com.fitness.engine.rust"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    ndkVersion = "26.3.11579264"

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets.getByName("main").apply {
        java.srcDir(uniffiOutDir)
        jniLibs.srcDir(jniLibsOutDir)
    }

    testOptions {
        unitTests.isIncludeAndroidResources = false
    }
}

tasks.configureEach {
    val n = name
    if (n == "mergeDebugJniLibFolders" || n == "mergeReleaseJniLibFolders" ||
        n == "mergeDebugNativeLibs" || n == "mergeReleaseNativeLibs"
    ) {
        dependsOn(syncRustJniLibs)
    }
    if ((n.startsWith("compile") && n.endsWith("Kotlin")) ||
        n.contains("ksp", ignoreCase = true) ||
        (n.startsWith("compile") && n.endsWith("JavaWithJavac"))
    ) {
        dependsOn(generateUniFFIBindings)
    }
}

tasks.withType<Test>().configureEach {
    dependsOn(buildRustHostReleaseLib, generateUniFFIBindings)
    systemProperty("uniffi.component.fitness_engine_rust.libraryOverride", hostReleaseLibFile.absolutePath)
    testLogging {
        events("failed", "skipped")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":core:engine"))
    implementation(libs.jna) {
        artifact {
            type = "aar"
        }
    }
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    // 单测在 macOS 宿主 JVM 跑真 Rust dylib，需要 JNA 桌面 jar（内含 darwin-aarch64 libjnidispatch）
    testImplementation(libs.jna) {
        artifact {
            type = "jar"
        }
    }
}
