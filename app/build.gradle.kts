import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.yunxi.ntegfx"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.yunxi.ntegfx"
        minSdk = 29
        targetSdk = 36
        // 发布前同步更新根目录 RELEASE_NOTES.md，正文会显示在切换游戏页。
        versionCode = 220
        versionName = "v2.0.4"
        val body = rootProject.file("RELEASE_NOTES.md").readLines()
            .joinToString("\n") { it.removeSuffix("\\") }
        require(body.substringBefore('\n').isNotBlank() &&
            body.substringAfter('\n', "").isNotBlank()) {
            "请填写项目根目录 RELEASE_NOTES.md 的更新说明标题和正文"
        }
        val escaped = body.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        buildConfigField("String", "RELEASE_NOTES", "\"$escaped\"")
        resValue("string", "app_version_name", requireNotNull(versionName))
        vectorDrawables { useSupportLibrary = true }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    packaging {
        jniLibs.useLegacyPackaging = false
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/OSGI-INF/MANIFEST.MF")
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    applicationVariants.all {
        val vName = versionName.removeSuffix("-debug")
        val suffix = if (buildType.name == "release") "release" else "debug"
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
                "鸢梦画质助手-$vName-$suffix.apk"
        }
    }
}

// Build the CN 451 bridge from source. No game libraries are inputs to the app build.
val zenlessLibs = layout.buildDirectory.dir("generated/zenless/jniLibs")
val zenlessNdk = providers.environmentVariable("ANDROID_NDK_HOME").map { file(it) }
    .orElse(androidComponents.sdkComponents.sdkDirectory.map { it.dir("ndk/27.3.13750724").asFile })
val buildZenlessUnity by tasks.registering(Exec::class) {
    val os = System.getProperty("os.name")
    val host = when {
        os.startsWith("Windows") -> "windows-x86_64"
        os.startsWith("Mac") -> "darwin-x86_64"
        else -> "linux-x86_64"
    }
    val bin = zenlessNdk.get().resolve("toolchains/llvm/prebuilt/$host/bin")
    val compiler = bin.resolve(if (host.startsWith("windows")) "clang.exe" else "clang")
    val source = file("src/main/cpp/zenless_gfx.c")
    val output = zenlessLibs.get().file("arm64-v8a/libzenless_gfx.so").asFile
    inputs.files(compiler, source, fileTree("src/main/cpp") { include("zenless_*.h") })
    outputs.file(output)
    doFirst { output.parentFile.mkdirs() }
    commandLine(compiler, "--target=aarch64-linux-android29", "-std=c11", "-O2",
        "-Wall", "-Wextra", "-Werror", "-fPIC", "-fvisibility=hidden", "-shared",
        "-Wl,-z,max-page-size=16384", "-Wl,-z,defs", "-Wl,-soname,libzenless_gfx.so",
        source, "-ldl", "-o", output)
}
android.sourceSets.getByName("release").jniLibs.srcDir(zenlessLibs)
tasks.matching { it.name == "mergeReleaseJniLibFolders" }.configureEach {
    dependsOn(buildZenlessUnity)
}

// Build Silver Palace's native menu from the checked-in sources for every release.
// The Lua chunk is embedded in the signed library. There are no runtime script files.
val silverLibs = layout.buildDirectory.dir("generated/silver/jniLibs")
val silverNdk = providers.environmentVariable("ANDROID_NDK_HOME").map { file(it) }
    .orElse(androidComponents.sdkComponents.sdkDirectory.map { it.dir("ndk/27.3.13750724").asFile })
val buildSilverMenu by tasks.registering(Exec::class) {
    val host = when {
        System.getProperty("os.name").startsWith("Windows") -> "windows-x86_64"
        System.getProperty("os.name").startsWith("Mac") -> "darwin-x86_64"
        else -> "linux-x86_64"
    }
    val bin = silverNdk.get().resolve("toolchains/llvm/prebuilt/$host/bin")
    val compiler = bin.resolve(if (host.startsWith("windows")) "clang++.exe" else "clang++")
    val cpp = file("src/main/cpp")
    val bridge = cpp.resolve("silver_settings.cpp")
    val menu = cpp.resolve("silver_menu.lua")
    val hook = cpp.resolve("And64InlineHook.cpp")
    val header = layout.buildDirectory.file("generated/silver/include/silver_menu.h").get().asFile
    val output = silverLibs.get().file("arm64-v8a/libsilver_settings.so").asFile
    inputs.files(compiler, bridge, menu, hook, cpp.resolve("And64InlineHook.hpp"), cpp.resolve("silver_lua_layout.h"))
    outputs.files(header, output)
    doFirst {
        val chunk = menu.readText()
        require(")SP_MENU\"" !in chunk)
        header.parentFile.mkdirs()
        header.writeText("""constexpr char silverMenu[] = R"SP_MENU($chunk)SP_MENU";""")
        output.parentFile.mkdirs()
    }
    commandLine(compiler, "--target=aarch64-linux-android29", "-std=c++17", "-O2", "-DNDEBUG",
        "-Wall", "-Wextra", "-Werror", "-Wno-sign-compare", "-fPIC", "-fvisibility=hidden",
        "-I", header.parentFile, "-shared", "-Wl,-z,max-page-size=16384", "-Wl,-z,defs",
        "-Wl,-soname,libsilver_settings.so", bridge, hook, "-ldl", "-llog", "-static-libstdc++", "-o", output)
}
android.sourceSets.getByName("release").jniLibs.srcDir(silverLibs)
tasks.matching { it.name == "mergeReleaseJniLibFolders" }.configureEach {
    dependsOn(buildSilverMenu)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-opt-in=kotlin.RequiresOptIn")
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // 仅编译期使用：运行时由 LSPosed 提供 libxposed API 102。
    compileOnly(files("libs/libxposed-api-102.jar"))
    implementation("io.github.libxposed:service:101.0.0")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")

    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.animation:animation")

    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
