plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val generatedHostSources = layout.buildDirectory.dir("generated/retro-host/java")
val prepareHostSources by tasks.registering(Sync::class) {
    from("../third_party/libretrodroid/libretrodroid/src/main/java")
    into(generatedHostSources)
    doLast {
        val view = generatedHostSources.get().file("com/swordfish/libretrodroid/GLRetroView.kt").asFile
        val original = "        LibretroDroid.destroy()\n        lifecycle = null"
        val adapted = """        // Dolphin's single-core mode installs its signal stack on GLThread. Unload
        // there too, before the GLSurfaceView thread and its EGL context disappear.
        runOnEmulationThread(true) { LibretroDroid.destroy() }
        lifecycle = null"""
        val source = view.readText()
        check(original in source || adapted in source) { "Pinned GLRetroView destroy path changed" }
        view.writeText(source.replace(original, adapted))
    }
}

android {
    namespace = "com.swordfish.libretrodroid"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["main"].java.srcDir(generatedHostSources)
    sourceSets["main"].manifest.srcFile("AndroidManifest.xml")
}

tasks.named("preBuild") { dependsOn(prepareHostSources) }

dependencies { api("androidx.lifecycle:lifecycle-runtime-ktx:2.6.2") }
