package com.infiniplay

/** Capture process and constructor failures before either Activity is created. */
class PlayApplication : android.app.Application() {
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        PlayDiagnostics.initialize(base)
        PlayDiagnostics.event("process.attached")
        val name=if(android.os.Build.VERSION.SDK_INT>=28)android.app.Application.getProcessName() else runCatching {
            java.io.File("/proc/self/cmdline").readText().substringBefore('\u0000')
        }.getOrDefault("")
        if(name.endsWith(":play_session"))SessionStartup.processAttached(base)
    }

    override fun onCreate() {
        super.onCreate()
        PlayDiagnostics.initialize(this)
    }
}
