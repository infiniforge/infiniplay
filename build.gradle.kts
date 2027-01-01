plugins {
    id("com.android.application") version "8.9.2"
    id("org.jetbrains.kotlin.android") version "2.2.20"
}

val termuxNative = providers.gradleProperty("termuxNative").orNull == "true"

android {
    namespace = "com.infiniplay"
    compileSdk = 36
    buildFeatures { buildConfig = true }
    defaultConfig {
        applicationId = "com.infiniplay"
        minSdk = 26
        targetSdk = 35
        versionCode = 43
        versionName = "0.7.3"
        ndk { abiFilters.add("arm64-v8a") }
        if (!termuxNative) externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static" } }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }
    if (termuxNative) sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("native/jni"))
    else
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = "3.22.1"
            }
        }
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("standalone-cores/jni"))
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/core-assets"))
    packaging {
        jniLibs.useLegacyPackaging = true
        jniLibs.pickFirsts += "**/libc++_shared.so"
        resources.merges += setOf("META-INF/services/**", "META-INF/DEPENDENCIES")
        resources.excludes += setOf("META-INF/LICENSE", "META-INF/LICENSE.txt", "META-INF/NOTICE", "META-INF/NOTICE.txt", "META-INF/AL2.0", "META-INF/LGPL2.1")
    }
}

val prepareHost by
    tasks.registering(Exec::class) {
        commandLine("python3", "scripts/prepare-native.py")
        inputs.files(
            file("scripts/prepare-native.py"),
            file("scripts/apply-n64-bob.py"),
            file("scripts/prepare-extra-cores.py"),
            file("third-party.lock.json"),
            file("src/main/cpp/play_screens.h"),
            file("src/main/cpp/play_presentation.h"),
            file("src/main/cpp/play_genesis_diagnostics.h"),
            file("src/main/cpp/play_diagnostics.h"),
            file("src/main/cpp/play_keyboard.h"),
            file("src/main/cpp/play_lightgun.h"),
            file("src/main/cpp/play_snes_guns.h"),
        )
        outputs.files(
            listOf(
                    "audio.cpp",
                    "video.cpp",
                    "input.cpp",
                    "environment.cpp",
                    "libretrodroid.cpp",
                    "quicknes-sources.cmake",
                    "gambatte-sources.cmake",
                    "fceumm-sources.cmake",
                    "extra-cores.cmake",
                )
                .map { layout.buildDirectory.file("native-source/$it") }
        )
    }
val buildTermuxNative by
    tasks.registering(Exec::class) {
        dependsOn(prepareHost)
        inputs.files(prepareHost)
        // Keep the host's packaged C++ runtime in sync with Sound's pinned Termux inputs.
        inputs.file("libraries/libinfinisound/termux-native-dependencies.json")
        commandLine("python3", "scripts/build-native.py")
        inputs.files(
            file("src/main/cpp/CMakeLists.txt"),
            file("src/main/cpp/play_screens.h"),
            file("src/main/cpp/play_presentation.h"),
            file("src/main/cpp/play_genesis_diagnostics.h"),
            file("scripts/build-native.py"),
            file("scripts/mupen-asm-defines.py"),
            file("src/main/cpp/play_private_vfs.cpp"),
            file("src/main/cpp/play_vmu_bridge.cpp"),
            file("src/main/cpp/play_private_vfs.h"),
            file("src/main/cpp/play_diagnostics.cpp"),
            file("src/main/cpp/play_diagnostics.h"),
            file("src/main/cpp/fds_adapter.c"),
            file("src/main/cpp/fceumm_adapter.c"),
            file("src/main/cpp/pce_adapter.c"),
            file("src/main/cpp/ngp_adapter.c"),
            file("src/main/cpp/megachip_adapter.cpp"),
            file("src/main/cpp/vmu_snapshot.cpp"),
            file("scripts/prepare-vemulator-core.py"),
            fileTree("third_party/cadmium"),
            fileTree("third_party/vemulator"),
            file("src/main/cpp/play_keyboard.h"),
            file("src/main/cpp/play_lightgun.h"),
            file("src/main/cpp/play_snes_guns.h"),
            file("src/main/cpp/play_touch_input.h"),
            file("src/main/cpp/play_touch_input.cpp"),
        )
        outputs.files(
            listOf(
                    "liblibretrodroid.so",
                    "libvemulator.so", "libjaguar.so", "libopera.so", "libsaturn.so", "libjaxe.so", "libcadmium_mega.so",
                    "libquicknes.so",
                    "libgambatte.so",
                    "libfceumm.so",
                    "libc++_shared.so",
                    "libgenesis.so",
                    "libpicodrive.so",
                    "libpce.so",
                    "libhandy.so",
                    "libstella.so",
                    "libatari800.so",
                    "libprosystem.so",
                    "libsnes9x.so",
                    "libvb.so",
                    "libgeolith.so",
                    "libmgba.so",
                    "libngp.so",
                    "libwswan.so",
                    "libpcsx.so",
                    "libdesmume.so",
                    "libmupen64plus.so",
                )
                .map { layout.buildDirectory.file("native/jni/arm64-v8a/$it") }
        )
    }

tasks.configureEach { if (name.startsWith("configureCMake")) dependsOn(prepareHost) }

val buildStandaloneCores by
    tasks.registering(Exec::class) {
        outputs.dir(layout.buildDirectory.dir("standalone-cores/jni"))
        outputs.file(layout.buildDirectory.file("standalone-cores/xemu-dependencies.json"))
        inputs.files(
            "scripts/build-standalone-cores.py",
            "scripts/build-xemu-core.py",
            "xemu-termux-dependencies.json",
            "scripts/source-view.py",
            "third-party.lock.json",
            "src/main/cpp/standalone-overrides.cmake",
            "src/main/cpp/flycast_vmu_adapter.cpp",
            "src/main/cpp/play_ps2_io.cpp",
            "src/main/cpp/termux-compat/syslog.h",
        )
        outputs.files(
            layout.buildDirectory.file("standalone-cores/jni/arm64-v8a/libppsspp.so"),
            layout.buildDirectory.file("standalone-cores/jni/arm64-v8a/libcitra.so"),
            layout.buildDirectory.file("standalone-cores/jni/arm64-v8a/libflycast.so"),
            layout.buildDirectory.file("standalone-cores/jni/arm64-v8a/libdolphin.so"),
            layout.buildDirectory.file("standalone-cores/jni/arm64-v8a/libplay_ps2.so"),
            layout.buildDirectory.file("standalone-cores/jni/arm64-v8a/libxemu.so"),
        )
        doFirst {
            commandLine(
                if (termuxNative) listOf("python3", "scripts/build-standalone-cores.py")
                else
                    listOf(
                        "python3",
                        "scripts/build-standalone-cores.py",
                        "--ndk",
                        androidComponents.sdkComponents.ndkDirectory.get().asFile.absolutePath,
                    )
            )
        }
    }
val prepareCoreAssets by
    tasks.registering(Exec::class) {
        commandLine("python3", "scripts/prepare-core-assets.py")
        inputs.files("scripts/prepare-core-assets.py", "third-party.lock.json")
        inputs.dir("third_party/ppsspp/assets")
        outputs.dir(layout.buildDirectory.dir("generated/core-assets"))
    }

tasks.named("preBuild").configure {
    dependsOn(buildStandaloneCores, prepareCoreAssets)
    dependsOn(if (termuxNative) buildTermuxNative else prepareHost)
}

dependencies {
    implementation("org.infiniforge.libinfinibug:bug-android:0.1.0")
    implementation("io.github.infiniforge.libinfinifx:fx-gles:0.2.0")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(project(":play-core"))
    implementation("io.github.gretchycat.libinfinivault:disc-core:0.1.0")
    debugImplementation("io.github.gretchycat.libinfinivault:vault-android:0.1.0")
    implementation("io.github.gretchycat.libinfinicore:core-android:0.1.0")
    implementation("io.github.gretchycat.libinfinisound:audio-processing:0.2.1")
    implementation(project(":retro-host"))
    implementation("io.github.gretchycat.libinfiniselect:select-android:0.2.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.6.2")
    implementation("androidx.core:core:1.15.0")
    implementation("com.caverock:androidsvg-aar:1.4")
    testImplementation("junit:junit:4.13.2")
}
