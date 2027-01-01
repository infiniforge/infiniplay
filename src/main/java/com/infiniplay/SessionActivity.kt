package com.infiniplay

import android.app.*
import android.content.res.Configuration
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.opengl.GLSurfaceView
import android.view.*
import android.widget.*
import androidx.lifecycle.*
import com.infiniplay.core.*
import com.swordfish.libretrodroid.*
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

open class SessionActivity : Activity(), LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    private val launchTrace by lazy { PlayDiagnostics.LaunchTrace.read(intent.extras) }
    override val lifecycle: Lifecycle
        get() = registry

    private lateinit var retro: GLRetroView
    private lateinit var pad: PadView
    private lateinit var store: PlayStore
    private lateinit var shaderStore: VideoShaderStore
    private lateinit var game: PlayStore.Game
    private lateinit var core: CoreCatalog.Core
    private lateinit var router: GamepadRouter
    private val digital = Array(4) { DigitalInput() }

    private data class Axis(val port: Int, val stick: Int, val x: Float, val y: Float)

    private val axes = mutableMapOf<String, Axis>()
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task,"PlaySessionWork") }
    private var preparationText: TextView? = null
    private lateinit var loadingOverlay: LoadingOverlay
    private var starting = true
    private var ready = false
    private var active = false
    private var menu = false
    private var sourceDialogShowing = false
    @Volatile private var lightGunDevice = TouchLightGun.OFF
    @Volatile private var lightGunSelection = TouchLightGun.AUTO
    @Volatile private var paddleEnabled = false
    @Volatile private var mouseEnabled = false
    private var paddleTouchPosition: Float? = null
    private var paddleControl: PaddleControlView? = null
    private var mouseTouchPointer = MotionEvent.INVALID_POINTER_ID
    private var mouseTouchLastX = 0f
    private var mouseTouchLastY = 0f
    private var mouseTouchRemainderX = 0f
    private var mouseTouchRemainderY = 0f
    private var mouseTouchButtons = 0
    private val physicalMousePositions = mutableMapOf<Int, Pair<Float, Float>>()
    private var closing = false
    private var restarting = false
    private var coreFailed = false
    private lateinit var mediaRow: LinearLayout
    private lateinit var eject: Button
    private lateinit var previous: Button
    private lateinit var next: Button
    private lateinit var mediaText: TextView
    private var media = intArrayOf(0, 0, 0, 0)
    private var labels = emptyList<String>()
    private var menuControl: View? = null
    private var touchModeToggle: TouchModeToggle? = null
    private var touchSettings = TouchController.Settings.defaults()
    private var debugControl: View? = null
    private var keyboardToggle: View? = null
    private var keyboardPanel: VirtualKeyboardView? = null
    private val physicalKeyboardHeld = linkedSetOf<Int>()
    private var famicomKeyboardConnected = false
    // LibretroDroid reserves event port 4 for the app-owned keyboard event set.
    private val keyboardEventPort = 4
    private val famicomFamilyKeyboardDevice = 1283
    private var debugGesture = false
    private var touchModeGesture = false
    private var controlsHidden = false
    private var wakeGesture = false
    private var screenTap = false
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private val touchIdle = TouchControlsTimeout()
    private val touchHandler = Handler(Looper.getMainLooper())
    private val memoryWatch=object:Runnable {
        override fun run() {
            if(!active || isFinishing || isDestroyed)return
            PlayDiagnostics.sampleMemory(if(starting)"loading" else "running")
            touchHandler.postDelayed(this,if(starting)1000L else 10000L)
        }
    }
    private val hideControls = object : Runnable {
        override fun run() {
            if(!active || controlsHidden || !::pad.isInitialized) return
            if(starting || menu || sourceDialogShowing || keyboardPanel?.visibility == View.VISIBLE ||
                pad.editing || pad.hasPersistentInput()) {
                touchHandler.postDelayed(this,TouchControlsTimeout.DELAY_MILLIS);return
            }
            val remaining=touchIdle.remaining(SystemClock.uptimeMillis())
            if(remaining>0) { touchHandler.postDelayed(this,remaining);return }
            controlsHidden=true
            pad.release();pad.controlsVisible=false;pad.invalidate()
            menuControl?.visibility=View.INVISIBLE
            touchModeToggle?.visibility=View.INVISIBLE
            keyboardToggle?.visibility=View.INVISIBLE
            paddleControl?.visibility=View.INVISIBLE
            mediaRow.alpha=0f
            if(stereoRow?.visibility==View.VISIBLE) { stereoRow?.visibility=View.GONE;geometry() }
        }
    }
    private fun scheduleControlsHide() {
        touchHandler.removeCallbacks(hideControls)
        if(active && !controlsHidden) touchHandler.postDelayed(hideControls,touchIdle.remaining(SystemClock.uptimeMillis()).coerceAtLeast(1L))
    }
    private fun revealControls() {
        controlsHidden=false;if(::pad.isInitialized) { pad.controlsVisible=true;pad.invalidate() };menuControl?.visibility=View.VISIBLE
        if (::pad.isInitialized && !pad.editing) touchModeToggle?.visibility = View.VISIBLE
        if (::core.isInitialized && keyboardInputEnabled()) keyboardToggle?.visibility=View.VISIBLE
        if(paddleEnabled) paddleControl?.visibility=View.VISIBLE
        if(::mediaRow.isInitialized) mediaRow.alpha=1f
    }
    private fun hitsOverlay(view: View?, rawX: Float, rawY: Float): Boolean {
        if(view==null || view.visibility!=View.VISIBLE || view.alpha==0f) return false
        val location=IntArray(2);view.getLocationOnScreen(location)
        return rawX>=location[0] && rawX<location[0]+view.width && rawY>=location[1] && rawY<location[1]+view.height
    }
    private fun routeTouchMouse(event: MotionEvent,x: Float,y: Float): Boolean {
        if(!mouseEnabled || !active || !ready || menu) return false
        val active=mouseTouchPointer
        if(active!=MotionEvent.INVALID_POINTER_ID) {
            when(event.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> {
                    mouseTouchButtons=mouseTouchButtons or (1 shl 3)
                    NativeScreens.mouse(TouchMouse.PORT,0,0,mouseTouchButtons,0)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val index=event.findPointerIndex(active)
                    if(index>=0) {
                        val px=event.rawX
                        val py=event.rawY
                        val screen=pad.screens.firstOrNull()?.destination()
                        if(screen!=null) {
                            val unitsX=(px-mouseTouchLastX)*320f/screen.width().toFloat()+mouseTouchRemainderX
                            val unitsY=(py-mouseTouchLastY)*224f/screen.height().toFloat()+mouseTouchRemainderY
                            val dx=unitsX.toInt();val dy=unitsY.toInt()
                            mouseTouchRemainderX=unitsX-dx;mouseTouchRemainderY=unitsY-dy
                            NativeScreens.mouse(TouchMouse.PORT,dx,-dy,mouseTouchButtons,0)
                        }
                        mouseTouchLastX=px;mouseTouchLastY=py
                    }
                    return true
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if(event.getPointerId(event.actionIndex)==active) {
                        mouseTouchPointer=MotionEvent.INVALID_POINTER_ID;mouseTouchButtons=0
                        NativeScreens.mouse(TouchMouse.PORT,0,0,0,0)
                    } else {
                        mouseTouchButtons=mouseTouchButtons and (1 shl 3).inv()
                        NativeScreens.mouse(TouchMouse.PORT,0,0,mouseTouchButtons,0)
                    }
                    return true
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                    mouseTouchPointer=MotionEvent.INVALID_POINTER_ID;mouseTouchButtons=0
                    mouseTouchRemainderX=0f;mouseTouchRemainderY=0f
                    NativeScreens.mouse(TouchMouse.PORT,0,0,0,0)
                    return true
                }
                else -> return true
            }
        }
        if(event.actionMasked!=MotionEvent.ACTION_DOWN) return false
        val screen=pad.screens.firstOrNull()?.destination() ?: return false
        if(!screen.contains(x.toDouble(),y.toDouble()) || pad.isControlAt(x,y)) return false
        mouseTouchPointer=event.getPointerId(0);mouseTouchLastX=event.rawX;mouseTouchLastY=event.rawY
        mouseTouchRemainderX=0f;mouseTouchRemainderY=0f;mouseTouchButtons=1 shl 2
        NativeScreens.mouse(TouchMouse.PORT,0,0,mouseTouchButtons,0)
        return true
    }

    private fun libretroMouseButtons(state: Int): Int {
        var buttons=0
        if(state and MotionEvent.BUTTON_PRIMARY!=0) buttons=buttons or (1 shl 2)
        if(state and MotionEvent.BUTTON_SECONDARY!=0) buttons=buttons or (1 shl 3)
        if(state and MotionEvent.BUTTON_TERTIARY!=0) buttons=buttons or (1 shl 6)
        return buttons
    }

    private fun routePhysicalMouse(event: MotionEvent): Boolean {
        if(!mouseEnabled || !active || !ready || menu || !event.isFromSource(InputDevice.SOURCE_MOUSE)) return false
        val id=event.deviceId
        val buttons=libretroMouseButtons(event.buttonState)
        when(event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER -> {
                physicalMousePositions[id]=event.x to event.y
                NativeScreens.mouse(TouchMouse.PORT,0,0,buttons,0)
                return true
            }
            MotionEvent.ACTION_HOVER_MOVE,MotionEvent.ACTION_MOVE -> {
                val previous=physicalMousePositions.put(id,event.x to event.y)
                if(previous!=null) NativeScreens.mouse(TouchMouse.PORT,
                    (event.x-previous.first).roundToInt(),-(event.y-previous.second).roundToInt(),buttons,0)
                else NativeScreens.mouse(TouchMouse.PORT,0,0,buttons,0)
                return true
            }
            MotionEvent.ACTION_BUTTON_PRESS,MotionEvent.ACTION_BUTTON_RELEASE -> {
                NativeScreens.mouse(TouchMouse.PORT,0,0,buttons,0)
                return true
            }
            MotionEvent.ACTION_SCROLL -> {
                var wheel=0
                val vertical=event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                if(vertical>0) wheel=wheel or (1 shl 4) else if(vertical<0) wheel=wheel or (1 shl 5)
                NativeScreens.mouse(TouchMouse.PORT,0,0,buttons,wheel)
                return true
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                physicalMousePositions.remove(id)
                NativeScreens.mouse(TouchMouse.PORT,0,0,0,0)
                return true
            }
            else -> return false
        }
    }

    private fun releaseMouseInput() {
        mouseTouchPointer=MotionEvent.INVALID_POINTER_ID
        mouseTouchButtons=0;mouseTouchRemainderX=0f;mouseTouchRemainderY=0f
        physicalMousePositions.clear()
        if(::retro.isInitialized) NativeScreens.resetMouse()
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if(!::pad.isInitialized) return super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            debugGesture = hitsOverlay(debugControl, event.rawX, event.rawY)
            touchModeGesture = hitsOverlay(touchModeToggle, event.rawX, event.rawY)
        }
        if(debugGesture) {
            if(event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL)debugGesture=false
            return super.dispatchTouchEvent(event)
        }
        val now=SystemClock.uptimeMillis()
        val location=IntArray(2);pad.getLocationOnScreen(location)
        val x=event.rawX-location[0];val y=event.rawY-location[1]
        if (!touchModeGesture && routeTouchMouse(event,x,y)) {
            touchIdle.touch(now,if(event.actionMasked in setOf(MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL)) 0 else event.pointerCount)
            scheduleControlsHide()
            return true
        }
        if(event.actionMasked==MotionEvent.ACTION_DOWN) {
            downX=event.rawX;downY=event.rawY;downTime=now
            val aiming=lightGunDevice.port()>=0 && pad.screens.any { it.destination().contains(x.toDouble(),y.toDouble()) }
            wakeGesture=controlsHidden && !aiming
            screenTap=lightGunDevice.port()<0 && pad.screens.any { it.destination().contains(x.toDouble(),y.toDouble()) } &&
                (controlsHidden || !pad.isControlAt(x,y)) && !pad.editing &&
                !hitsOverlay(menuControl,event.rawX,event.rawY) && !touchModeGesture &&
                !hitsOverlay(stereoRow,event.rawX,event.rawY) &&
                !hitsOverlay(keyboardToggle,event.rawX,event.rawY) && !hitsOverlay(keyboardPanel,event.rawX,event.rawY) &&
                !hitsOverlay(paddleControl,event.rawX,event.rawY) &&
                !hitsOverlay(if(::mediaRow.isInitialized) mediaRow else null,event.rawX,event.rawY)
            if(controlsHidden && !aiming) revealControls()
        }
        if(event.pointerCount>1 || kotlin.math.abs(event.rawX-downX)>12*resources.displayMetrics.density ||
            kotlin.math.abs(event.rawY-downY)>12*resources.displayMetrics.density) screenTap=false
        val pointers=when(event.actionMasked) {
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> 0
            MotionEvent.ACTION_POINTER_UP -> event.pointerCount-1
            else -> event.pointerCount
        }
        touchIdle.touch(now,pointers);scheduleControlsHide()
        val handled=if(wakeGesture) true else super.dispatchTouchEvent(event)
        if(event.actionMasked==MotionEvent.ACTION_UP) {
            if(screenTap && now-downTime<400 && stereoRow!=null &&
                (StereoVideo.detected || game.system==Console.NES)) {
                stereoRow?.visibility=if(stereoRow?.visibility==View.VISIBLE) View.GONE else View.VISIBLE
                geometry()
            }
            wakeGesture=false;screenTap=false;touchModeGesture=false
        } else if(event.actionMasked==MotionEvent.ACTION_CANCEL) {
            wakeGesture=false;screenTap=false;touchModeGesture=false
        }
        return handled
    }
    private var stereoRow: LinearLayout? = null
    private var stereoSlider: SeekBar? = null
    private var stereoLabel: TextView? = null
    private var cdIndicator:CdDriveIndicator?=null
    private var stereoPath = ""
    private val tilt = org.infiniforge.fx.api.FxStereoTiltController()
    private val sensorListener = object : android.hardware.SensorEventListener {
        override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) = Unit
        override fun onSensorChanged(event: android.hardware.SensorEvent) {
            if(StereoVideo.selected!=5) return
            val rotation=when(windowManager.defaultDisplay.rotation) { Surface.ROTATION_90->90;Surface.ROTATION_180->180;Surface.ROTATION_270->270;else->0 }
            StereoVideo.position=tilt.updateAcceleration(event.values[0],event.values[1],event.values[2],event.timestamp,rotation)
        }
    }
    private var mediaRegion: MediaRegion.Region? = null
    private var frameRateLabel: TextView? = null
    private var frameRateStart = 0L
    private var frameRateSnapshot = LongArray(7)
    private var frameRateLog = 0L
    private var chip8GovernorReadAt = 0L

    private fun resetFrameRate() {
        frameRateStart = 0L
        frameRateLabel?.text = "FPS · —  Speed · —"
    }

    private fun updateFrameRate() {
        if (!active || !ready || menu) {
            frameRateStart = 0L
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (Chip8Speed.supported(core.id()) && chip8AutoEnabled() && now - chip8GovernorReadAt >= 1000) {
            chip8GovernorReadAt = now
            chip8AutomaticRate()
        }
        if (frameRateStart != 0L && now - frameRateStart < 1000) return
        val stats = NativeScreens.frameStats()
        if (frameRateStart != 0L) {
            val elapsed = now - frameRateStart
            val fps = (stats[0] - frameRateSnapshot[0]) * 1000.0 / elapsed
            // Generated PCM measures guest time even when video duplicates or I/O stalls.
            val clock = if (stats[6] > 0L) 5 else 2
            val speed = (stats[clock] - frameRateSnapshot[clock]) / (elapsed * 10000.0)
            val format = if (clock == 5) "FPS · %.1f  Speed · %.0f%%" else "FPS · %.1f  Speed · ~%.0f%%"
            frameRateLabel?.text = String.format(java.util.Locale.ROOT, format, fps, speed)
            if (now - frameRateLog >= 10000) {
                frameRateLog = now
                PlayDiagnostics.event("core.timing", String.format(java.util.Locale.ROOT,
                    "core=%s video_fps=%.2f speed_percent=%.1f core_calls_s=%.2f duplicates=%d target_hz=%.3f clock=%s",
                    core.id(), fps, speed, (stats[3] - frameRateSnapshot[3]) * 1000.0 / elapsed,
                    stats[1] - frameRateSnapshot[1], stats[4] / 1000.0, if (clock == 5) "audio" else "core_intervals"))
            }
        }
        frameRateStart = now
        frameRateSnapshot = stats
    }

    private var vmuFrameAt = 0L
    private var vmuAvailable = false
    private var handoffVmu: String? = null
    private var restoreVmuCheckpoint = false
    private var automaticSnapshot: ByteArray? = null
    private var automaticSnapshotApplied = false
    private var automaticSnapshotError: String? = null
    private var frames = 0
    private var cdAudio:CdAudioSession?=null
    private val audioClosing=java.util.concurrent.atomic.AtomicBoolean()
    private val stateFile
        get() = File(filesDir, "saves/${game.id}/${core.id()}/slot.state")

    private val ramFile
        get() = File(filesDir, "saves/${game.id}/${core.id()}/save.srm")

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        PlayDiagnostics.initialize(this)
        if(this !is CompatibilitySessionActivity && SessionStartup.superseded(this,intent)) {finish();return}
        SessionStartup.entered(this,intent)
        launchTrace?.event("debug.launch.enter", "game=${intent.getStringExtra("game")}")
        PlayDiagnostics.event("session.enter","game=${intent.getStringExtra("game")} core=${intent.getStringExtra("core")}")
        loadingOverlay=LoadingOverlay(this)
        showPreparationScreen()
        // Let Android draw the status and debug controls before startup work.
        window.decorView.post {
            if(!isFinishing && !isDestroyed)runCatching {prepareSession()}.onFailure {showPreparationError(it)}
        }
    }

    private fun prepareSession() {
        PlayDiagnostics.nativeCapture(this)
        CdActivity.reset()
        store = PlayStore(this)
        shaderStore = VideoShaderStore(this)
        game = store.games().firstOrNull { it.id == intent.getStringExtra("game") }
            ?: error("The selected game's prepared media is missing or its library record is invalid. Open the original media again.")
        loadingOverlay.mediaName(game.sourceName.ifBlank {game.name})
        core = CoreCatalog.get(intent.getStringExtra("core") ?: "")
        famicomKeyboardConnected =
            game.system == Console.NES && core.id() == "fceumm" &&
                getSharedPreferences("keyboards", MODE_PRIVATE).getBoolean(game.id, false)
        mediaRegion = runCatching { MediaRegion.Region.valueOf(intent.getStringExtra("region") ?: "") }.getOrNull()
        check(core.system()==game.system) {"The selected engine ${core.id()} does not support ${game.system}."}
        if (MediaSystem.isWiiWarePackage(game.system, game.file)) {
            check(WiiNandStore.availableForGame(this, game.id)) {MediaSystem.wiiWarePackageMessage()}
        }
        val missing=Firmware.missing(core.id(),File(filesDir,"firmware/${core.id()}"),mediaRegion)
        check(missing.isEmpty()) {"Required firmware is missing or invalid: ${missing.joinToString {it.name()}}"}
        restoreVmuCheckpoint = core.id()=="flycast" && VmuHandoff.pending(this,game.id)
        if(restoreVmuCheckpoint)menu=true
        recordSession("starting")
        PlayDiagnostics.event("session.start","game=${game.name} core=${core.id()} entry=${game.file}")
        requestedOrientation = store.orientation()
        preparationText?.text="Preparing ${game.name}…"
        PlayDiagnostics.event("session.prepare.begin","game=${game.id} core=${core.id()}")
        worker.execute {
            val prepared=runCatching {
                if (MediaSystem.isWiiWarePackage(game.system, game.file))
                    WiiNandStore.prepareForGame(this, game.id)
                CdAudioSession.prepare(this,File(filesDir,"games/${game.file}"),cancelled={audioClosing.get()},
                    rawPcm=!core.id().startsWith("segacd_"),cdSystem=game.system in CdLoading.systems || game.system in setOf(Console.DREAMCAST,Console.GAMECUBE,Console.WII,Console.PS2,Console.XBOX))
            }
            val snapshot = if (prepared.isSuccess && !restoreVmuCheckpoint)
                runCatching { AutoSnapshotStore(this).load(game, core.id()) }
            else Result.success(null)
            runOnUiThread {
                if(isDestroyed || isFinishing) {prepared.getOrNull()?.close();return@runOnUiThread}
                prepared.onSuccess { audio ->
                    cdAudio=audio
                    audio.onDataReadFailure = { error -> runOnUiThread { showDiscReadError(error) } }
                    PlayDiagnostics.event("session.prepare.ready","entry=${audio.entry.name}")
                    launchTrace?.event("debug.launch.media_ready", "game=${game.id} core=${core.id()}")
                    snapshot.onSuccess { automaticSnapshot = it }
                        .onFailure { error -> automaticSnapshotError = error.message ?: "Storage request failed" }
                    loadingOverlay.hide()
                    runCatching {startGame()}.onFailure {showPreparationError(it)}
                }.onFailure {showPreparationError(it)}
            }
        }
    }

    private fun recordSession(stage: String) {
        val state = mutableMapOf(
            "game" to game.id, "name" to game.name, "system" to game.system.name, "core" to core.id(),
            "entry" to game.file, "directory" to game.id, "stage" to stage, "region" to (mediaRegion?.name ?: "core-auto"),
        )
        launchTrace?.let { trace ->
            state["launch_id"] = trace.id
            state["launch_route"] = trace.route
            state["source_id"] = PlayDiagnostics.sourceFingerprint(game.source)
        }
        PlayDiagnostics.snapshot("session", state)
    }

    private fun showPreparationScreen() {
        val box=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER
            setBackgroundColor(PlayUi.background)
            setPadding(24,24,24,24)
        }
        box.addView(PlayUi.label(this,"Starting emulator",22f))
        box.addView(ProgressBar(this))
        preparationText=PlayUi.label(this,"Checking media and engine…").apply {gravity=Gravity.CENTER}
        box.addView(preparationText)
        if(org.infiniforge.bug.InfiniBug.enabled(this))box.addView(org.infiniforge.bug.InfiniBug.button(this).apply {
            setOnClickListener {PlayDiagnostics.share(this@SessionActivity)}
        })
        box.addView(PlayUi.button(this,"Return to library") {audioClosing.set(true);finish()})
        setContentView(box)
    }

    private fun showPreparationError(error:Throwable) {
        PlayDiagnostics.failure("session.prepare.failed",error)
        loadingOverlay.hide();preparationText?.text=error.message ?: "Preparation failed";starting=false;coreFailed=true
        AlertDialog.Builder(this).setTitle("Unable to start game").setMessage(error.message ?: error.javaClass.simpleName)
            .setPositiveButton("Return to library") {_,_->finish()}
            .setNeutralButton("Offload debug information",null).setOnCancelListener {finish()}.show()
            .also {PlayDiagnostics.keepShareButton(it,this)}
    }

    private fun showDiscReadError(error: Exception) {
        if (closing || coreFailed || isFinishing || isDestroyed) return
        coreFailed = true
        ready = false
        starting = false
        retro.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        cdAudio?.stopRemoteReads()
        loadingOverlay.hide()
        AlertDialog.Builder(this)
            .setTitle("Unable to read disc data")
            .setMessage(if (error is java.io.InterruptedIOException)
                "The storage source took too long to respond. Return to the library to retry."
            else "The storage source could not supply data for the game. Return to the library to retry.")
            .setPositiveButton("Return to library") { _, _ -> finish() }
            .setNeutralButton("Offload debug information", null)
            .setOnCancelListener { finish() }
            .show().also { PlayDiagnostics.keepShareButton(it, this) }
    }

    private fun startGame() {
        // Play! attaches its emulation worker through its public Framework JVM API.
        if(core.id()=="play_ps2") System.loadLibrary("play_ps2")
        if(core.id()=="xemu") check(android.os.Build.VERSION.SDK_INT>=29) {"The Xbox core requires Android 10 or newer"}
        cdAudio?.registerNativeFiles()
        val path =
            if (core.bundled()) File(applicationInfo.nativeLibraryDir, core.file()).absolutePath
            else
                store.corePath(core.id())
                    ?: error("The selected engine ${core.id()} is unavailable. Choose another engine or install it again.")
        lightGunSelection=getSharedPreferences("lightguns",MODE_PRIVATE).getInt(game.id,TouchLightGun.AUTO)
        lightGunDevice=if(!TouchLightGun.supported(game.system,core.id())) TouchLightGun.OFF else TouchLightGun.resolve(game.system,lightGunSelection,0)
        paddleEnabled=TouchPaddle.supported(game.system,core.id()) &&
            getSharedPreferences("paddles",MODE_PRIVATE).getBoolean(game.id,false)
        mouseEnabled=TouchMouse.supported(game.system,core.id()) &&
            getSharedPreferences("mice",MODE_PRIVATE).getBoolean(game.id,false)
        paddleTouchPosition=null
        physicalMousePositions.clear()
        stereoPath = path
        StereoVideo.system = game.system
        StereoVideo.selected = 0
        StereoVideo.resetDetection()
        stereoSlider?.visibility=View.GONE
        stereoLabel?.visibility=View.GONE
        val stereoPreferences=getSharedPreferences("stereo_sources",MODE_PRIVATE)
        val nesSource=stereoPreferences.getInt(game.id,0)
        StereoVideo.nesShutter=when(nesSource) {3->1;4->2;else->0}
        StereoVideo.nesGlasses=when(nesSource) { 1->org.infiniforge.fx.api.FxAnaglyph.RED_BLUE;2->org.infiniforge.fx.api.FxAnaglyph.RED_CYAN;else->null }
        StereoVideo.setNesSourceConfigured(nesSource!=0)
        val data =
            GLRetroViewData(this).apply {
                coreFilePath = path
                gameFilePath = cdAudio?.entry?.absolutePath ?: File(filesDir, "games/${game.file}").absolutePath
                if(core.id()=="xemu") gameFilePath="content://com.infiniplay.emulator-vfs$gameFilePath"
                systemDirectory =
                    (when(core.id()) {"xemu"->File(filesDir,"saves/xemu/system");"play_ps2"->File(filesDir,"saves/play_ps2");"dolphin_wii"->File(filesDir,"firmware/dolphin");else->File(filesDir, "firmware/${core.id()}")}).apply { mkdirs() }.absolutePath
                savesDirectory = ramFile.parentFile!!.apply { mkdirs() }.absolutePath
                saveRAMState =
                    runCatching {
                            ramFile
                                .takeIf { it.isFile && it.length() in 1..32 * 1024 * 1024 }
                                ?.readBytes()
                        }
                        .getOrNull()
                val timingHeader = if (core.id() in setOf("jaxe", "jaxe_schip", "jaxe_xo")) {
                    runCatching {
                        File(gameFilePath).inputStream().use { input ->
                            val header = ByteArray(10)
                            if (input.read(header) == header.size) header else ByteArray(0)
                        }
                    }.getOrDefault(ByteArray(0))
                } else ByteArray(0)
                val options = CoreSettings.forContent(core.id(), timingHeader).toMutableMap()
                if(Chip8Speed.supported(core.id())) {
                    chip8DefaultSpeed=Chip8Speed.defaultRate(core.id(),timingHeader)
                    chip8RomHash = chip8RomHash(gameFilePath.orEmpty())
                    chip8AutomaticRate = store.chip8AutomaticSpeed(chip8RomHash, core.id()) ?: chip8DefaultSpeed
                    val automatic = store.chip8AutoEnabled(chip8RomHash, core.id())
                    val manual = store.chip8ManualSpeed(chip8RomHash, core.id()) ?: store.chip8Speed(game.id, core.id()) ?: chip8DefaultSpeed
                    options[Chip8Speed.autoOption(core.id())] = if (automatic) "enabled" else "disabled"
                    options[Chip8Speed.option(core.id())] = (if (automatic) chip8AutomaticRate else manual).toString()
                }
                options.putAll(MediaRegion.options(core.id(),mediaRegion))
                if (core.id().startsWith("segacd_"))
                    options[CoreSettings.SEGA_CD_VIDEO_STANDARD] = store.segaCdVideoStandard(game.id).option
                // Let the actual PlayStation firmware run while background CD audio materializes.
                if(game.system==Console.PSX && CdActivity.backgroundRemaining>0)options["pcsx_rearmed_show_bios_bootlogo"]="enabled_no_pcsx"
                if(core.id()=="sms") options[MasterSystemFm.OPTION]=masterSystemFm().value
                if (core.id() == "pcecd")
                    options[CoreSettings.PCE_LAST_SCANLINE] = CoreSettings.pceCdLastScanline(store.pceCdTrimBottom(game.id))
                if (game.system == Console.VIRTUALBOY)
                    options.putAll(mapOf("vb_3dmode" to "side-by-side", "vb_sidebyside_separation" to "0", "vb_color_mode" to "black & white"))
                options.putAll(mapOf("genesis_plus_gx_gun_cursor" to "enabled", "genesis_plus_gx_gun_input" to "lightgun",
                    "fceumm_zapper_mode" to "clightgun", "fceumm_show_crosshair" to "enabled"))
                PlayDiagnostics.event("core.options",options.toString())
                variables = options.map { Variable(it.key, it.value) }.toTypedArray()
            }
        labels =
            runCatching {
                    val entry = File(filesDir, "games/${game.file}")
                    val named=File(entry.parentFile,entry.name+".labels")
                    if(named.isFile && named.length()<=1024*1024)named.readLines()
                    else if (entry.extension.equals("m3u", true) && entry.length() <= 1024 * 1024)
                        MediaManifest.references(entry.name, entry.readText()).map {
                            it.substringAfterLast('/')
                        }
                    else emptyList()
                }
                .getOrDefault(emptyList())
        val box =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xff0b1017.toInt())
                fitsSystemWindows = true
            }
        setContentView(box)
        preparationText=null
        val area = FrameLayout(this)
        box.addView(area, LinearLayout.LayoutParams(-1, 0, 1f))
        retro = GLRetroView(this, data)
        area.addView(retro, FrameLayout.LayoutParams(-1, -1))
        touchSettings = store.touchController()
        pad =
            PadView(this).apply {
                system = game.system
                gameId = game.id
                onDirectionalEditor = {open -> if(open)pauseForMenu() else resumeFromMenu()}
                onVmuTap = { showVmuStandaloneDialog() }
                onScreenLongPress = { screen, anchor, x, y -> showVideoShaderMenu(screen, anchor, x, y) }
                preview = false
                onGeometry = { geometry() }
                onKeys = { s, k -> keys("touch:$s", 0, k) }
                onAnalog = { x, y ->
                    analog("touch:stick", 0, GLRetroView.MOTION_SOURCE_ANALOG_LEFT, x, y)
                }
                onRightAnalog = { x, y ->
                    analog("touch:right-stick", 0, GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, x, y)
                }
                onFrameButton = { slot, key, state, cancelTap ->
                    pad.controls.getOrNull(slot)?.let { store.touchButtonState(game.id, it.id(), state) }
                    if (ready && active && !starting && !menu)
                        retro.queueEvent {
                            NativeScreens.touchButton(slot, key, state.held(), state.latched(), state.rate(), cancelTap)
                        }
                }
                onFramePad = { lane, x, y, fourWay ->
                    if (ready && active && !starting && !menu)
                        retro.queueEvent { NativeScreens.touchPad(lane, x, y, fourWay) }
                }
                onFrameInputReset = {
                    if (ready) retro.queueEvent { NativeScreens.resetTouchInput() }
                }
                configureTouch(touchSettings)
                onStylus = { x, y ->
                    if (ready) retro.sendMotionEvent(GLRetroView.MOTION_SOURCE_POINTER, x, y)
                }
                lightGun = lightGunDevice.port()>=0
                onLightGun = { x,y,pressed ->
                    val port=lightGunDevice.port()
                    if(ready && port>=0) retro.queueEvent { NativeScreens.gun(port,x,y,pressed) }
                }
                onChanged = { store.saveLayout(game.system, portrait(), controls, defaults(portrait())) }
            }
        area.addView(pad, FrameLayout.LayoutParams(-1, -1))
        val modeToggle = TouchModeToggle(this) { mode ->
            val previous = touchSettings
            updateTouchController(TouchController.Settings(
                mode, previous.analogSimulation(), previous.deadZone(), previous.sensitivity(), previous.curve(),
            ))
        }.apply { showMode(touchSettings.mode()) }
        touchModeToggle = modeToggle

        if (TouchPaddle.supported(game.system,core.id())) {
            val density=resources.displayMetrics.density
            val sliderWidth=minOf((resources.displayMetrics.widthPixels*.62f).toInt(),(360*density).toInt())
            paddleControl=PaddleControlView(this).apply {
                visibility=if(paddleEnabled) View.VISIBLE else View.GONE
                onPosition={ value -> analog("touch:paddle",TouchPaddle.PORT,
                    GLRetroView.MOTION_SOURCE_ANALOG_LEFT,value,0f) }
            }
            area.addView(paddleControl,FrameLayout.LayoutParams(sliderWidth,(56*density).toInt(),Gravity.CENTER))
        } else paddleControl=null
        if(game.system in CdLoading.systems) {
            cdIndicator=CdDriveIndicator(this)
            area.addView(cdIndicator,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.END))
        }
        if(game.system in setOf(Console.VIRTUALBOY,Console.MASTERSYSTEM,Console.NES)) {
            val row=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(0xdd0b1017.toInt()) }
            val label=TextView(this).apply {
                text="3D output · Flat";maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END
                setTextColor(0xffffffff.toInt());gravity=Gravity.CENTER
                visibility=if(StereoVideo.detected) View.VISIBLE else View.GONE
            }
            stereoLabel=label
            row.addView(label)
            if(game.system==Console.NES) row.addView(Button(this).apply {
                text="3D source…";maxLines=1
                setOnClickListener {
                    sourceDialogShowing=true
                    AlertDialog.Builder(this@SessionActivity).setOnDismissListener {
                        sourceDialogShowing=false;touchIdle.touch(SystemClock.uptimeMillis(),0);scheduleControlsHide()
                    }.setTitle("NES video source").setItems(arrayOf("Ordinary 2D game","Red/blue 3D game","Red/cyan 3D game","Famicom shutter glasses","Famicom shutter glasses · swap eyes")) { _,index ->
                        stereoPreferences.edit().putInt(game.id,index).apply()
                        StereoVideo.nesShutter=when(index) {3->1;4->2;else->0}
                        StereoVideo.nesGlasses=when(index) {1->org.infiniforge.fx.api.FxAnaglyph.RED_BLUE;2->org.infiniforge.fx.api.FxAnaglyph.RED_CYAN;else->null}
                        StereoVideo.setNesSourceConfigured(index!=0)
                    }.show()
                }
            })
            val slider=SeekBar(this).apply {
                max=StereoVideo.modes.lastIndex;progress=0;contentDescription="3D output mode"
                visibility=if(StereoVideo.detected) View.VISIBLE else View.GONE
                setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(bar:SeekBar?)=Unit
                    override fun onStopTrackingTouch(bar:SeekBar?)=Unit
                    override fun onProgressChanged(bar:SeekBar?,value:Int,user:Boolean) {
                        if(user) {
                            if(game.system==Console.NES && value>0 && StereoVideo.nesGlasses==null && StereoVideo.nesShutter==0) {
                                StereoVideo.nesGlasses=org.infiniforge.fx.api.FxAnaglyph.RED_BLUE
                                stereoPreferences.edit().putInt(game.id,1).apply()
                            }
                            StereoVideo.selected=value;tilt.recenter();updateStereoSensor();geometry()
                        }
                        label.text="3D output · ${StereoVideo.labels[value]}"
                    }
                })
            }
            stereoSlider=slider
            row.addView(slider)
            StereoVideo.onDetectionChanged={detected -> runOnUiThread {
                slider.visibility=if(detected) View.VISIBLE else View.GONE
                label.visibility=if(detected) View.VISIBLE else View.GONE
                if(!detected && game.system!=Console.NES) row.visibility=View.GONE
                if(row.visibility==View.VISIBLE) geometry()
            }}
            row.visibility=View.GONE
            stereoRow=row;area.addView(row,FrameLayout.LayoutParams(-1,-2))
        }
        val density = resources.displayMetrics.density
        frameRateLabel = TextView(this).apply {
            text = "FPS · —"
            textSize = 13f
            setTextColor(0xffffffff.toInt())
            setBackgroundColor(0xaa000000.toInt())
            setPadding((6*density).toInt(), (3*density).toInt(), (6*density).toInt(), (3*density).toInt())
            visibility = if (store.showFrameRate()) View.VISIBLE else View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        area.addView(frameRateLabel, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            rightMargin = (64*density).toInt()
            topMargin = (10*density).toInt()
        })
        area.addView(modeToggle, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT))
        area.addView(
            PlayUi.sessionMenuButton(this) { openMenu() }.also { menuControl=it },
            FrameLayout.LayoutParams(
                (48 * density).toInt(),
                (48 * density).toInt(),
                Gravity.TOP or Gravity.LEFT,
            ).apply {
                leftMargin = (10 * density).toInt()
                topMargin = (10 * density).toInt()
            },
        )
        if(org.infiniforge.bug.InfiniBug.enabled(this))area.addView(
            org.infiniforge.bug.InfiniBug.button(this).apply {debugControl=this;setOnClickListener {PlayDiagnostics.share(this@SessionActivity)}},
            FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.RIGHT).apply {topMargin=(10*density).toInt();rightMargin=(10*density).toInt()})
        if (keyboardControlSupported()) {
            keyboardToggle = Button(this).apply {
                text = "⌨"
                contentDescription = "Show on-screen keyboard"
                visibility = if (keyboardInputEnabled()) View.VISIBLE else View.GONE
                setOnClickListener { toggleVirtualKeyboard() }
            }
            area.addView(keyboardToggle, FrameLayout.LayoutParams(
                (48 * density).toInt(), (44 * density).toInt(), Gravity.TOP or Gravity.LEFT
            ).apply {
                leftMargin = (10 * density).toInt()
                topMargin = (64 * density).toInt()
            })
            keyboardPanel = VirtualKeyboardView(this, sc3000 = core.id() == "picodrive_sc3000") { action, keyCode ->
                sendKeyboardEvent(action, keyCode)
            }.apply {
                visibility = View.GONE
                elevation = 12 * density
            }
            area.addView(keyboardPanel, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                (if (portrait()) 260 * density else 200 * density).toInt(),
                Gravity.BOTTOM
            ).apply {
                leftMargin = (6 * density).toInt()
                rightMargin = (6 * density).toInt()
                bottomMargin = (6 * density).toInt()
            })
        }
        mediaRow =
            LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                visibility = View.GONE
            }
        val theme = ControllerTheme.of(game.system)
        fun mediaButton(label: String, action: () -> Unit) =
            PlayUi.button(this, label, action).apply {
                setTextColor(
                    when (game.system) {
                        Console.FDS -> 0xff681e22.toInt()
                        Console.PCECD -> 0xff343238.toInt()
                        else -> theme.ink()
                    }
                )
                background =
                    GradientDrawable().apply {
                        setColor(
                            when (game.system) {
                                Console.FDS -> 0xffd6bc78.toInt()
                                Console.PCECD -> theme.shell()
                                else -> theme.cap()
                            }
                        )
                        cornerRadius =
                            (if (theme.roundMedia()) 48f else 5f) * resources.displayMetrics.density
                        setStroke((2 * resources.displayMetrics.density).toInt(), theme.shell())
                    }
                setPadding(12, 8, 12, 8)
            }
        eject = mediaButton(theme.mediaLabel()) { mediaCommand(2, 0) }
        previous =
            mediaButton("◀") { mediaCommand(3, (media[1] - 1 + media[0]) % maxOf(1, media[0])) }
        next = mediaButton("▶") { mediaCommand(3, (media[1] + 1) % maxOf(1, media[0])) }
        mediaText =
            PlayUi.label(this, "").apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        mediaRow.addView(eject)
        mediaRow.addView(previous)
        mediaRow.addView(mediaText, LinearLayout.LayoutParams(0, -2, 1f))
        mediaRow.addView(next)
        box.addView(mediaRow)
        router =
            GamepadRouter(
                this,
                { s, p, k -> keys(s, p, k) },
                { s, p, a, x, y -> analog(s, p, a, x, y) },
                { clear(it) },
                {},
                disconnected = { pad.release() },
            )
        lifecycleScope.launch {
            retro.getGLRetroEvents().collect { event ->
                when (event) {
                    is GLRetroView.GLRetroEvents.SurfaceCreated -> {
                        // The host view may emit this event after a caught load failure.
                        if (coreFailed || !NativeScreens.surfaceReady()) return@collect
                        ready = true
                        PlayDiagnostics.event("core.surface.ready","core=${core.id()}")
                        retro.queueEvent {
                            NativeScreens.videoDiagnostics(BuildConfig.DEBUG && core.id().startsWith("dolphin"))
                            StereoVideo.newSurface()
                            PixelVideo.newSurface()
                            NativeScreens.resetMouse()
                            NativeScreens.resetTouchInput()
                            NativeScreens.stereo(null,null,null)
                            for (p in 0..3) {
                                NativeScreens.key(p, -1, false)
                                if (game.system == Console.ATARI5200)
                                    retro.setControllerType(p, 769)
                                if (core.id() == "opera")
                                    retro.setControllerType(p, if (p == 0) 1 else 0)
                                // Dolphin starts with no controller selected until the frontend
                                // chooses a port device.  Keep player one usable for both
                                // GameCube and Wii content, while leaving the other ports empty.
                                if (core.id().startsWith("dolphin"))
                                    retro.setControllerType(p, if (p == 0) 1 else 0)
                            }
                            if (game.system == Console.NES && core.id() == "fceumm")
                                retro.setControllerType(4, if (famicomKeyboardConnected) famicomFamilyKeyboardDevice else 1)
                            if(core.id()=="flycast") {
                                vmuAvailable=NativeScreens.vmuConnect(File(applicationInfo.nativeLibraryDir,core.file()).absolutePath)
                                PlayDiagnostics.event("vmu.screen.connected","available=$vmuAvailable")
                            }
                            applyLightGun()
                            NativeScreens.setN64Deinterlace(
                                core.id() == "mupen64plus_next" && store.n64Deinterlace(game.id)
                            )
                            if (!automaticSnapshotApplied) {
                                automaticSnapshotApplied = true
                                automaticSnapshot?.let { bytes ->
                                    val restored = runCatching { retro.unserializeState(bytes, false) }.getOrDefault(false)
                                    if (restored) {
                                        StereoVideo.discontinuity(); PixelVideo.discontinuity(); applyLightGun()
                                        if (Chip8Speed.supported(core.id())) {
                                            val rate = chip8EffectiveRate()
                                            val option = Chip8Speed.option(core.id())
                                            retro.updateVariables(Variable(Chip8Speed.autoOption(core.id()), if (chip8AutoEnabled()) "enabled" else "disabled"), Variable(option, if (rate == 60) "61" else "60"), Variable(option, rate.toString()))
                                        }
                                        PlayDiagnostics.event("snapshot.restore", "game=${game.id} core=${core.id()} result=restored")
                                    } else PlayDiagnostics.event("snapshot.restore", "game=${game.id} core=${core.id()} result=rejected bytes=${bytes.size}")
                                }
                                automaticSnapshot = null
                                automaticSnapshotError?.let { error -> runOnUiThread { toast("Snapshot unavailable: $error") } }
                            }
                        }
                        geometry()
                        mediaCommand(0, 0)
                        if(restoreVmuCheckpoint)restoreDreamcastAfterVmu()
                    }
                    is GLRetroView.GLRetroEvents.FrameRendered -> {
                        if (coreFailed) return@collect
                        updateFrameRate()
                        if(vmuAvailable && active && ready && pad.controlsVisible && SystemClock.uptimeMillis()-vmuFrameAt>=100) {
                            vmuFrameAt=SystemClock.uptimeMillis()
                            NativeScreens.vmuLcd()?.let(pad::updateVmu)
                        }
                        if (active && ready && !menu) {
                            pad.updateButtonLamps(NativeScreens.buttonPressMask(), NativeScreens.fireRateMask())
                            pad.updateDirectionFeedback(NativeScreens.directionMask())
                        }
                        if (starting) {
                            starting = false
                            PlayDiagnostics.event("core.first.frame","core=${core.id()}")
                            launchTrace?.event("debug.launch.first_frame", "game=${game.id} core=${core.id()}")
                            recordSession("running")
                            touchIdle.touch(SystemClock.uptimeMillis(),0);scheduleControlsHide()
                            loadingOverlay.hide()
                        }
                        if (++frames == 120) worker.execute {
                            runCatching {
                                store.coreSucceeded(game.source, game.system, core.id())
                                PlayCollections(this@SessionActivity).successful(game)
                            }.onFailure { PlayDiagnostics.event("collection.success.failed", it.toString()) }
                        }
                        if (frames % 120 == 0) mediaCommand(0, 0)
                        if(frames%600==0) PlayDiagnostics.event("core.running","core=${core.id()} frames=$frames media=${media.joinToString()}")
                    }
                }
            }
        }
        lifecycleScope.launch {
            retro.getGLRetroErrors().collect { code ->
                if (!closing && !coreFailed) {
                    coreFailed=true
                    PlayDiagnostics.event("core.error","core=${core.id()} code=$code game=${game.name}")
                    ready = false
                    starting = false
                    loadingOverlay.hide()
                    AlertDialog.Builder(this@SessionActivity)
                        .setTitle("Core could not run")
                        .setMessage(
                            "${core.title()} reported error $code. " +
                                (if (game.system == Console.THREEDS)
                                    "Use a decrypted .3ds/.cci/.cxi image or .3dsx homebrew. "
                                else "Check that this core, game and firmware are compatible. ") +
                                "Your source files are unchanged."
                        )
                        .setPositiveButton("Return to library") { _, _ -> finish() }
                        .setNeutralButton("Offload debug information",null)
                        .setOnCancelListener { finish() }
                        .show().also {PlayDiagnostics.keepShareButton(it,this@SessionActivity)}
                }
            }
        }
        if(active && starting)loadingOverlay.show("Starting ${game.name}…")
        PlayDiagnostics.event("core.create.begin","core=${core.id()}")
        registry.currentState = Lifecycle.State.CREATED
        registry.addObserver(retro)
        PlayDiagnostics.event("core.create.ready","core=${core.id()}")
        if(active) {
            router.start()
            registry.currentState=Lifecycle.State.RESUMED
            if(starting)loadingOverlay.show("Starting ${game.name}…")
        }
    }

    private fun portrait() =
        resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE

    private fun positionTouchModeToggle(controllerFooter: Double): Double {
        val toggle = touchModeToggle ?: return controllerFooter
        val bounds = pad.controllerBounds() ?: return controllerFooter
        toggle.measure(
            View.MeasureSpec.makeMeasureSpec(pad.width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(pad.height, View.MeasureSpec.AT_MOST),
        )
        val gap = (6 * resources.displayMetrics.density).roundToInt()
        val left = (bounds.centerX() - toggle.measuredWidth / 2f).roundToInt()
            .coerceIn(0, (pad.width - toggle.measuredWidth).coerceAtLeast(0))
        val above = bounds.top.roundToInt() - toggle.measuredHeight - gap
        val top = if (above >= 0) above else bounds.top.roundToInt()
            .coerceIn(0, (pad.height - toggle.measuredHeight).coerceAtLeast(0))
        val params = toggle.layoutParams as FrameLayout.LayoutParams
        if (params.leftMargin != left || params.topMargin != top) {
            params.leftMargin = left
            params.topMargin = top
            toggle.layoutParams = params
        }
        // DS and 3DS need their touch screen clear of the controller header.
        // A saved layout can place buttons anywhere, so cap the additional footer
        // at the space occupied by the switch itself.
        if (controllerFooter == 0.0) return 0.0
        val extra = toggle.measuredHeight + gap
        return maxOf(controllerFooter, (pad.height - top + gap).toDouble()).coerceAtMost(pad.height*.65)
            .coerceAtMost(minOf(controllerFooter + extra, (pad.height - 1).toDouble()))
    }

    private fun geometry() {
        if (!::pad.isInitialized || pad.width <= 0 || pad.height <= 0) return
        pad.release()
        pad.controls = store.layouts(game.system, portrait(), pad.defaults(portrait()))
        pad.restoreTouchButtonStates(store.touchButtonStates(game.id))
        val footerHeight = stereoRow?.takeIf { it.visibility==View.VISIBLE }?.let { row ->
            row.measure(View.MeasureSpec.makeMeasureSpec((pad.width*.96f).toInt().coerceAtLeast(1), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            row.measuredHeight.toDouble().coerceAtMost((pad.height-1).toDouble())
        } ?: 0.0
        val controllerFooter = positionTouchModeToggle(pad.screenFooter(portrait()))
        pad.screens =
            ScreenLayout.fitPresentation(
                game.system,
                pad.width.toDouble(),
                pad.height.toDouble(),
                portrait(),
                store.gap(game.system),
                maxOf(footerHeight, controllerFooter),
                stereoRow!=null && StereoVideo.selected in 2..3,
            )
        pad.pairedGunAim=stereoRow!=null && StereoVideo.selected in 2..3
        pad.invalidate()
        if (!ready) return
        val screens = pad.screens
        cdIndicator?.let {indicator ->
            indicator.measure(View.MeasureSpec.makeMeasureSpec(pad.width,View.MeasureSpec.AT_MOST),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
            val d=screens.first().destination();val gap=(4*resources.displayMetrics.density).toInt()
            val below=d.bottom().toInt()+gap
            indicator.layoutParams=(indicator.layoutParams as FrameLayout.LayoutParams).apply {
                marginEnd=(pad.width-d.right().toInt()).coerceAtLeast(0)
                topMargin=if(below+indicator.measuredHeight<=pad.height)below else (d.bottom().toInt()-indicator.measuredHeight-gap).coerceAtLeast(0)
            }
        }
        stereoRow?.let { row ->
            val d=screens.first().destination()
            row.layoutParams=(row.layoutParams as FrameLayout.LayoutParams).apply {
                width=(pad.width*.96f).toInt();leftMargin=(pad.width*.02f).toInt();topMargin=d.bottom().toInt()
            }
        }
        val w = pad.width.toFloat()
        val h = pad.height.toFloat()
        if (game.system.dual()) {
            val values =
                screens
                    .flatMap { s ->
                        val r = s.source()
                        val d = s.destination()
                        listOf(
                            r.left().toFloat(),
                            r.top().toFloat(),
                            r.right().toFloat(),
                            r.bottom().toFloat(),
                            d.left().toFloat() / w,
                            d.top().toFloat() / h,
                            d.right().toFloat() / w,
                            d.bottom().toFloat() / h,
                        )
                    }
                    .toFloatArray()
            retro.queueEvent {
                retro.viewport = RectF(0f, 0f, 1f, 1f)
                NativeScreens.set(values)
            }
        } else {
            val d =
                if (game.system in setOf(Console.WONDERSWAN, Console.WONDERSWANCOLOR))
                    ScreenLayout.availableArea(w.toDouble(), (h-maxOf(footerHeight,controllerFooter)).toDouble(), portrait())
                else screens.single().destination()
            retro.queueEvent {
                NativeScreens.set(null)
                retro.viewport = RectF(0f, 0f, 1f, 1f)
            }
        }
        val destination = if (game.system.dual()) null else
            if (game.system in setOf(Console.WONDERSWAN, Console.WONDERSWANCOLOR))
                ScreenLayout.availableArea(w.toDouble(), (h-maxOf(footerHeight,controllerFooter)).toDouble(), portrait())
            else screens.single().destination()
        StereoVideo.enabled = stereoRow != null
        val fxSources = screens.map { s ->
            val r=s.source(); floatArrayOf(r.left().toFloat(),r.top().toFloat(),r.right().toFloat(),r.bottom().toFloat())
        }
        val fxDestinations = screens.map { s ->
            val r=if(game.system.dual()) s.destination() else destination ?: s.destination()
            floatArrayOf(r.left().toFloat()/w,r.top().toFloat()/h,r.right().toFloat()/w,r.bottom().toFloat()/h)
        }
        val fxConfigs = screens.indices.map { shaderStore.get(game.id,game.system,it) }
        PixelVideo.configure(pad.width,pad.height,game.system,fxSources.toTypedArray(),fxDestinations.toTypedArray(),fxConfigs.toTypedArray())
        // The FX target already contains the fitted image composition at view resolution.
        val rect = floatArrayOf(0f,0f,1f,1f)
        retro.queueEvent { NativeScreens.stereo(GameVideo::class.java,stereoPath,rect) }
    }

    private fun shaderScreenTitle(index: Int): String = when {
        game.system == Console.DS || game.system == Console.THREEDS -> if(index == 0) "Upper screen" else "Touch screen"
        else -> game.system.title
    }

    private fun showVideoShaderMenu(index: Int, anchor: View, touchX: Float, touchY: Float) {
        if (!ready || menu || index !in pad.screens.indices) return
        val current = shaderStore.get(game.id,game.system,index)
        val container = anchor.parent as? FrameLayout ?: return
        val popupAnchor = View(this).apply { visibility = View.INVISIBLE }
        val anchorLayout = FrameLayout.LayoutParams(1,1).apply {
            leftMargin = (anchor.left + touchX).toInt().coerceIn(0,(container.width-1).coerceAtLeast(0))
            topMargin = (anchor.top + touchY).toInt().coerceIn(0,(container.height-1).coerceAtLeast(0))
        }
        container.addView(popupAnchor,anchorLayout)
        val popup = PopupMenu(this,popupAnchor)
        popup.setOnDismissListener { container.removeView(popupAnchor) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) popup.menu.setGroupDividerEnabled(true)
        VideoShaderChoice.values().forEach { choice ->
            val group = if (choice == VideoShaderChoice.PIXEL || choice == VideoShaderChoice.SMOOTH) 1 else 2
            popup.menu.add(group, choice.ordinal, choice.ordinal,
                if(current.choice==choice) "✓ ${choice.title}" else choice.title).setOnMenuItemClickListener {
                saveVideoShader(index,current.copy(choice=choice))
                true
            }
        }
        val options = popup.menu.add(2, VideoShaderChoice.values().size, VideoShaderChoice.values().size, "Options…")
        options.isEnabled = current.choice == VideoShaderChoice.LCD || current.choice == VideoShaderChoice.CRT
        options.setOnMenuItemClickListener {
            when (shaderStore.get(game.id,game.system,index).choice) {
                VideoShaderChoice.LCD -> showLcdOptions(index)
                VideoShaderChoice.CRT -> showCrtOptions(index)
                else -> Unit
            }
            true
        }
        popup.show()
    }

    private fun saveVideoShader(index: Int, value: VideoShaderConfig) {
        shaderStore.put(game.id,index,value)
        PixelVideo.update(index,value)
    }

    private fun showLcdOptions(index: Int) {
        val value=shaderStore.get(game.id,game.system,index)
        val panel=VideoShaderProfiles.panel(game.system,index)
        val labels=arrayOf(
            "Subpixel order: ${value.subpixel}",
            "Pixel-gap/background tone: ${value.gapTone}",
            "Monochrome dark pixels: ${value.monoDark}",
            "Monochrome light panel: ${value.monoLight}",
        )
        AlertDialog.Builder(this).setTitle("${shaderScreenTitle(index)} LCD panel")
            .setItems(labels) { _, selected ->
                when(selected) {
                    0 -> chooseShaderValue("Subpixel order",arrayOf("None","RGB vertical","BGR vertical","RGB horizontal","BGR horizontal"),
                        arrayOf("none","rgb_vertical","bgr_vertical","rgb_horizontal","bgr_horizontal"),value.subpixel) { saveVideoShader(index,value.copy(subpixel=it)); showLcdOptions(index) }
                    1 -> chooseShaderValue("LCD pixel gaps",arrayOf("Dark gaps / black matrix","Light panel background"),arrayOf("darkest","lightest"),value.gapTone) { saveVideoShader(index,value.copy(gapTone=it)); showLcdOptions(index) }
                    2 -> chooseShaderValue("Monochrome dark pixel color",arrayOf("Black","Dark green","Dark gray-green","Dark gray","Dark amber","Dark red"),arrayOf("black","dark_green","dark_gray_green","dark_gray","dark_amber","dark_red"),value.monoDark) { saveVideoShader(index,value.copy(monoDark=it)); showLcdOptions(index) }
                    3 -> chooseShaderValue("Monochrome light panel color",arrayOf("White","Light green","Light gray","Light amber","Light red"),arrayOf("white","light_green","light_gray","light_amber","light_red"),value.monoLight) { saveVideoShader(index,value.copy(monoLight=it)); showLcdOptions(index) }
                }
            }.setMessage("${panel.width} × ${panel.height} logical pixels · ${if(panel.color) "color" else "monochrome"} panel")
            .setNegativeButton("Done",null).show()
    }

    private fun showCrtOptions(index: Int) {
        val value=shaderStore.get(game.id,game.system,index)
        AlertDialog.Builder(this).setTitle("${shaderScreenTitle(index)} CRT")
            .setItems(arrayOf("Phosphor mask: ${value.crtMask}","Subpixel direction: ${value.crtOrientation}","Subpixel order: ${value.crtOrder.uppercase()}")) { _, selected ->
                when(selected) {
                    0 -> chooseShaderValue("CRT phosphor mask",arrayOf("None","Aperture grille","Shadow mask","Slot mask"),
                        arrayOf("none","aperture_grille","shadow_mask","slot_mask"),value.crtMask) { saveVideoShader(index,value.copy(crtMask=it)); showCrtOptions(index) }
                    1 -> chooseShaderValue("CRT subpixel direction",arrayOf("Vertical RGB triads","Horizontal RGB triads"),arrayOf("vertical","horizontal"),value.crtOrientation) { saveVideoShader(index,value.copy(crtOrientation=it)); showCrtOptions(index) }
                    2 -> chooseShaderValue("CRT phosphor order",arrayOf("RGB","BGR"),arrayOf("rgb","bgr"),value.crtOrder) { saveVideoShader(index,value.copy(crtOrder=it)); showCrtOptions(index) }
                }
            }.setNegativeButton("Done",null).show()
    }

    private fun chooseShaderValue(title: String, labels: Array<String>, values: Array<String>, current: String, selected: (String)->Unit) {
        AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(labels,values.indexOf(current).coerceAtLeast(0)) { dialog, which ->
            dialog.dismiss(); selected(values[which])
        }.setNegativeButton("Cancel",null).show()
    }

    private fun applyChanges(port: Int, changes: List<DigitalInput.Change>) {
        if (!ready) return
        for (c in changes) if (c.key() >= 2000) {
            retro.queueEvent { NativeScreens.key(port, c.key() - 2000, c.pressed()) }
        } else if (c.key() < 1000)
            retro.sendKeyEvent(
                if (c.pressed()) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
                c.key(),
                port,
            )
        val held = digital[port].held()
        analog(
            "cbuttons:$port",
            port,
            GLRetroView.MOTION_SOURCE_ANALOG_RIGHT,
            (if (1004 in held) 1f else 0f) - (if (1003 in held) 1f else 0f),
            (if (1002 in held) 1f else 0f) - (if (1001 in held) 1f else 0f),
        )
        if (port == 0) {
            pad.pressed = held
            pad.invalidate()
        }
    }

    private fun keys(source: String, port: Int, keys: Set<Int>) {
        if (!ready || starting || menu || !active) return
        applyChanges(port, digital[port].update(source, keys))
    }

    private fun analog(source: String, port: Int, stick: Int, x: Float, y: Float) {
        if (!ready) return
        val paddleAxis = paddleEnabled && TouchPaddle.supported(game.system,core.id()) &&
            port == TouchPaddle.PORT && stick == GLRetroView.MOTION_SOURCE_ANALOG_LEFT
        if (paddleAxis && source == "touch:paddle") paddleTouchPosition=x.coerceIn(-1f,1f)
        else if (paddleAxis && source.startsWith("hardware:") && (x != 0f || y != 0f)) {
            paddleTouchPosition=null
            axes.remove("touch:paddle")
        }
        if (
            !paddleAxis && stick == GLRetroView.MOTION_SOURCE_ANALOG_LEFT &&
                game.system !in setOf(Console.ATARI5200, Console.N64, Console.PSP, Console.THREEDS, Console.DREAMCAST, Console.GAMECUBE, Console.WII, Console.PS2, Console.XBOX)
        ) {
            applyChanges(
                port,
                digital[port].update(
                    source + ":digital",
                    if (active && !starting && !menu)
                        PadLayout.digitalAxes(x.toDouble(), y.toDouble())
                    else emptySet(),
                ),
            )
        }
        if (x == 0f && y == 0f) axes.remove(source)
        else if (active && !starting && !menu) axes[source] = Axis(port, stick, x, y)
        val values = axes.values.filter { it.port == port && it.stick == stick }
        fun strongest(get: (Axis) -> Float): Float =
            values.maxByOrNull { abs(get(it)) }?.let(get) ?: 0f
        val outX=if(paddleAxis) paddleTouchPosition ?: strongest { it.x } else strongest { it.x }
        val outY=if(paddleAxis) 0f else strongest { it.y }
        retro.sendMotionEvent(stick, outX, outY, port)
    }

    private fun clear(prefix: String) {
        if (!::retro.isInitialized) return
        for (p in 0..3) applyChanges(p, digital[p].removePrefix(prefix))
        val affected = axes.filterKeys { it.startsWith(prefix) }.values.map { it.port to it.stick }
        axes.keys.removeAll { it.startsWith(prefix) }
        for ((p, s) in affected) analog("removed", p, s, 0f, 0f)
    }

    private fun mediaCommand(command: Int, index: Int) {
        if (!ready) return
        retro.queueEvent {
            runCatching { NativeScreens.media(command, index) }
                .onSuccess { status ->
                    runOnUiThread {
                        if (!isDestroyed) {
                            media = status
                            updateMedia()
                            if (status[3] < 0) toast("The core could not change media")
                        }
                    }
                }
                .onFailure { runOnUiThread { toast(it.message ?: "Media control failed") } }
        }
    }

    private fun updateMedia() {
        mediaRow.visibility = if (media[0] > 0) View.VISIBLE else View.GONE
        val out = media[2] != 0
        val theme = ControllerTheme.of(game.system)
        eject.text = if (out) "⏏ INSERT" else theme.mediaLabel()
        previous.visibility = if (out && media[0] > 1) View.VISIBLE else View.GONE
        next.visibility = previous.visibility
        mediaText.text =
            if (game.system == Console.FDS)
                "Disk ${media[1]/2+1} · Side ${if(media[1]%2==0)"A"else"B"}${if(out)" · ejected"else""}"
            else
                "${labels.getOrNull(media[1])?:"Disc ${media[1]+1} / ${media[0]}"}${if(out)" · open"else""}"
    }

    private fun keyboardControlSupported() =
        core.id() == "picodrive_sc3000" || (game.system == Console.NES && core.id() == "fceumm")

    private fun keyboardInputEnabled() =
        core.id() == "picodrive_sc3000" || (game.system == Console.NES &&
            core.id() == "fceumm" && famicomKeyboardConnected)

    private fun isKeyboardKey(code: Int) =
        code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z ||
            code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ||
            code in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 ||
            code in setOf(
                KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_COMMA, KeyEvent.KEYCODE_PERIOD,
                KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_LEFT_BRACKET,
                KeyEvent.KEYCODE_RIGHT_BRACKET, KeyEvent.KEYCODE_BACKSLASH,
                KeyEvent.KEYCODE_SEMICOLON, KeyEvent.KEYCODE_APOSTROPHE, KeyEvent.KEYCODE_GRAVE,
                KeyEvent.KEYCODE_SLASH, KeyEvent.KEYCODE_AT, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL,
                KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_HOME,
                KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_INSERT, KeyEvent.KEYCODE_PAGE_UP,
                KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT,
                KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT,
                KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT, KeyEvent.KEYCODE_CAPS_LOCK,
            )

    private fun sendKeyboardEvent(action: Int, keyCode: Int) {
        if (ready && keyboardInputEnabled() &&
            action in setOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
            retro.sendKeyEvent(action, keyCode, keyboardEventPort)
    }

    private fun releasePhysicalKeyboard() {
        if (::retro.isInitialized)
            physicalKeyboardHeld.toList().forEach {
                retro.sendKeyEvent(KeyEvent.ACTION_UP, it, keyboardEventPort)
            }
        physicalKeyboardHeld.clear()
        keyboardPanel?.releaseAll()
    }

    private fun closeVirtualKeyboard() {
        keyboardPanel?.releaseAll()
        keyboardPanel?.visibility = View.GONE
        keyboardToggle?.isSelected = false
    }

    private fun toggleVirtualKeyboard() {
        val panel = keyboardPanel ?: return
        if (!keyboardInputEnabled()) return
        if (panel.visibility == View.VISIBLE) {
            closeVirtualKeyboard()
            touchIdle.touch(SystemClock.uptimeMillis(), 0)
            scheduleControlsHide()
        } else {
            revealControls()
            panel.visibility = View.VISIBLE
            panel.bringToFront()
            keyboardToggle?.bringToFront()
            touchHandler.removeCallbacks(hideControls)
        }
    }

    private fun toggleFamicomKeyboard() {
        famicomKeyboardConnected = !famicomKeyboardConnected
        getSharedPreferences("keyboards", MODE_PRIVATE).edit()
            .putBoolean(game.id, famicomKeyboardConnected).apply()
        if (!famicomKeyboardConnected) closeVirtualKeyboard()
        val device = if (famicomKeyboardConnected) famicomFamilyKeyboardDevice else 1
        retro.queueEvent { retro.setControllerType(4, device) }
        keyboardToggle?.visibility =
            if (famicomKeyboardConnected && !controlsHidden) View.VISIBLE else View.GONE
        resumeFromMenu()
        toast(if (famicomKeyboardConnected) "Family BASIC keyboard connected" else "Family BASIC keyboard disconnected")
    }

    private fun pauseForMenu() {
        pad.release()
        clear("")
        closeVirtualKeyboard()
        releasePhysicalKeyboard()
        releaseMouseInput()
        menu = true
        resetFrameRate()
        // Switching render modes does not wait for an in-flight disc read or GL frame.
        retro.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
    }

    private fun resumeFromMenu() {
        menu = false
        touchIdle.touch(SystemClock.uptimeMillis(),0);scheduleControlsHide()
        val editedLayout = pad.editing
        pad.editing = false
        touchModeToggle?.visibility = if (controlsHidden) View.INVISIBLE else View.VISIBLE
        (pad.parent as? FrameLayout)?.let { parent ->
            for (i in parent.childCount - 1 downTo 0) {
                val child = parent.getChildAt(i)
                if (child.tag == "editDone") parent.removeView(child)
            }
        }
        if (editedLayout) geometry() else pad.invalidate()
        if (active && !coreFailed) retro.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
    }

    /** Called on the emulation GL thread after core initialization or device changes. */
    private fun applyLightGun() {
        NativeScreens.resetGuns()
        if (paddleEnabled && TouchPaddle.supported(game.system,core.id())) {
            lightGunDevice=TouchLightGun.OFF
            retro.setControllerType(TouchPaddle.PORT,TouchPaddle.DEVICE)
            retro.setControllerType(1,1)
            runOnUiThread { if(::pad.isInitialized) pad.lightGun=false }
            return
        }
        if (mouseEnabled && TouchMouse.supported(game.system,core.id())) {
            lightGunDevice=TouchLightGun.OFF
            retro.setControllerType(TouchMouse.PORT,TouchMouse.DEVICE)
            retro.setControllerType(1,1)
            runOnUiThread { if(::pad.isInitialized) pad.lightGun=false }
            return
        }
        if(!TouchLightGun.supported(game.system,core.id())) {
            lightGunDevice=TouchLightGun.OFF
            if(TouchMouse.supported(game.system,core.id())) {
                retro.setControllerType(0,1);retro.setControllerType(1,1)
            }
            return
        }
        lightGunDevice=TouchLightGun.resolve(game.system,lightGunSelection,
            if(lightGunSelection==TouchLightGun.AUTO) NativeScreens.detectGun(stereoPath) else 0)
        val enabled=lightGunDevice.port()>=0
        runOnUiThread { if(::pad.isInitialized) pad.lightGun=enabled }
        // Restore default joypads when disabling/changing an optional gun device.
        retro.setControllerType(0,1);retro.setControllerType(1,1)
        if(lightGunDevice.port()>=0) retro.setControllerType(lightGunDevice.port(),lightGunDevice.device())
    }
    private fun chooseLightGun() {
        if(!TouchLightGun.supported(game.system,core.id())) {
            toast("Touch light gun requires the bundled FCEUmm, Genesis Plus GX or Snes9x2010 core");resumeFromMenu();return
        }
        val choices=TouchLightGun.choices(game.system)
        AlertDialog.Builder(this).setTitle("Touch light gun").setSingleChoiceItems(
            (listOf("Auto · detect from game")+choices.map { it.label() }).toTypedArray(),
            (lightGunSelection+1).coerceIn(0,choices.size)) { dialog,index ->
            pad.release();lightGunSelection=index-1
            getSharedPreferences("lightguns",MODE_PRIVATE).edit().putInt(game.id,lightGunSelection).apply()
            if(lightGunSelection!=0) {
                paddleEnabled=false;mouseEnabled=false;paddleTouchPosition=null
                getSharedPreferences("paddles",MODE_PRIVATE).edit().putBoolean(game.id,false).apply()
                getSharedPreferences("mice",MODE_PRIVATE).edit().putBoolean(game.id,false).apply()
                paddleControl?.visibility=View.GONE;releaseMouseInput()
                if(ready) analog("touch:paddle",TouchPaddle.PORT,GLRetroView.MOTION_SOURCE_ANALOG_LEFT,0f,0f)
            }
            retro.queueEvent { applyLightGun() }
            dialog.dismiss();resumeFromMenu()
        }.setOnCancelListener { resumeFromMenu() }.show()
    }

    private fun toggleMasterSystemPaddle() {
        if(!TouchPaddle.supported(game.system,core.id())) { resumeFromMenu();return }
        paddleEnabled=!paddleEnabled
        paddleTouchPosition=if(paddleEnabled) 0f else null
        getSharedPreferences("paddles",MODE_PRIVATE).edit().putBoolean(game.id,paddleEnabled).apply()
        paddleControl?.visibility=if(paddleEnabled && !controlsHidden) View.VISIBLE else View.GONE
        if(ready) analog("touch:paddle",TouchPaddle.PORT,GLRetroView.MOTION_SOURCE_ANALOG_LEFT,
            paddleTouchPosition ?: 0f,0f)
        retro.queueEvent { applyLightGun() }
        resumeFromMenu()
        toast(if(paddleEnabled) "Master System paddle connected · left stick or touch slider" else "Master System paddle disconnected")
    }

    private fun toggleGenesisMouse() {
        if(!TouchMouse.supported(game.system,core.id())) { resumeFromMenu();return }
        mouseEnabled=!mouseEnabled
        getSharedPreferences("mice",MODE_PRIVATE).edit().putBoolean(game.id,mouseEnabled).apply()
        releaseMouseInput()
        retro.queueEvent { applyLightGun() }
        resumeFromMenu()
        toast(if(mouseEnabled) "Genesis Mega Mouse connected · touch the game screen or use a mouse" else "Genesis Mega Mouse disconnected")
    }

    private fun masterSystemFm()=MasterSystemFm.stored(
        getSharedPreferences("sms_fm",MODE_PRIVATE).getString(game.id,"auto"))

    private fun chooseMasterSystemFm() {
        val modes=MasterSystemFm.values()
        AlertDialog.Builder(this).setTitle("Yamaha FM · next launch")
            .setSingleChoiceItems(modes.map { it.label }.toTypedArray(),masterSystemFm().ordinal) { dialog,index ->
                getSharedPreferences("sms_fm",MODE_PRIVATE).edit().putString(game.id,modes[index].value).apply()
                dialog.dismiss();resumeFromMenu();toast("FM setting saved · applies next launch")
            }.setOnCancelListener { resumeFromMenu() }.show()
    }

    private fun chooseRegion() {
        val regions=MediaRegion.choices(game.system)
        val selected=store.regionOverride(game.id)
        val labels=listOf("Auto · detect or ask")+regions.map { it.title }
        AlertDialog.Builder(this).setTitle("Region")
            .setSingleChoiceItems(labels.toTypedArray(),if(selected==null) 0 else regions.indexOf(selected)+1) { dialog,index ->
                store.regionOverride(game.id,regions.getOrNull(index-1))
                dialog.dismiss();resumeFromMenu();toast("Region saved · applies after reset or relaunch")
            }.setOnCancelListener {resumeFromMenu()}.show()
    }

    private fun chooseSegaCdVideoStandard() {
        val standards = CoreSettings.SegaCdVideoStandard.values()
        AlertDialog.Builder(this).setTitle("Video standard")
            .setSingleChoiceItems(standards.map { it.label }.toTypedArray(), store.segaCdVideoStandard(game.id).ordinal) { dialog, index ->
                store.segaCdVideoStandard(game.id, standards[index])
                dialog.dismiss()
                resumeFromMenu()
                toast("Video standard saved · applies after reset or relaunch")
            }.setOnCancelListener { resumeFromMenu() }.show()
    }

    private fun updateTouchController(settings: TouchController.Settings) {
        if (settings == touchSettings) return
        pad.configureTouch(settings)
        touchSettings = settings
        touchModeToggle?.showMode(settings.mode())
        store.touchController(settings)
        touchIdle.touch(SystemClock.uptimeMillis(), 0)
        scheduleControlsHide()
    }

    private fun chip8RomHash(path: String): String = runCatching {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        File(path).inputStream().use { stream ->
            val buffer = ByteArray(32 * 1024)
            while (true) { val count = stream.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault(game.id)

    private var chip8DefaultSpeed = 1000
    private var chip8RomHash = ""
    private var chip8AutomaticRate = 1000

    private fun chip8ManualRate(): Int =
        store.chip8ManualSpeed(chip8RomHash, core.id())
            ?: store.chip8Speed(game.id, core.id())
            ?: chip8DefaultSpeed

    private fun chip8AutomaticRate(): Int {
        val status = File(ramFile.parentFile, "chip8-auto-ips.txt")
        val live = runCatching { status.readText().trim().toInt() }.getOrNull()
            ?.takeIf { it in Chip8Speed.MIN..Chip8Speed.MAX }
        if (live != null) {
            if (chip8AutomaticRate != live) {
                chip8AutomaticRate = live
                if (chip8RomHash.isNotBlank()) store.chip8AutomaticSpeed(chip8RomHash, core.id(), live)
            }
        } else {
            chip8AutomaticRate = store.chip8AutomaticSpeed(chip8RomHash, core.id()) ?: chip8DefaultSpeed
        }
        return chip8AutomaticRate
    }

    private fun chip8AutoEnabled() = chip8RomHash.isNotBlank() && store.chip8AutoEnabled(chip8RomHash, core.id())
    private fun chip8EffectiveRate() = if (chip8AutoEnabled()) chip8AutomaticRate() else chip8ManualRate()

    private fun chooseChip8Speed() {
        var selected = chip8ManualRate()
        var automatic = chip8AutoEnabled()
        val automaticRate = chip8AutomaticRate()
        val inset=(24*resources.displayMetrics.density).roundToInt()
        val content=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(inset,inset/2,inset,inset/3) }
        val label=TextView(this)
        val autoCheck = CheckBox(this).apply {
            text = "Automatic speed"
            isChecked = automatic
        }
        var refreshLabel: () -> Unit = {}
        val slider = SeekBar(this).apply {
            max=Chip8Speed.STEPS;progress=Chip8Speed.toProgress(selected)
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar:SeekBar?)=Unit
                override fun onStopTrackingTouch(bar:SeekBar?)=Unit
                override fun onProgressChanged(bar:SeekBar?,value:Int,user:Boolean) {
                    if(user) {
                        selected=Chip8Speed.fromProgress(value)
                        refreshLabel()
                    }
                }
            })
        }
        fun updateLabel() {
            val rate = if (automatic) automaticRate else selected
            label.text = if (automatic) "Automatic · ${Chip8Speed.label(rate)}" else "Manual · ${Chip8Speed.label(rate)}"
            slider.isEnabled = !automatic
            slider.alpha = if (automatic) .45f else 1f
            slider.contentDescription = if (automatic) "Manual emulation speed disabled; automatic speed is ${Chip8Speed.label(rate)}" else "Manual emulation speed, ${Chip8Speed.label(rate)}"
        }
        refreshLabel = ::updateLabel
        autoCheck.setOnCheckedChangeListener { _, checked -> automatic = checked; refreshLabel() }
        content.addView(autoCheck)
        content.addView(label)
        content.addView(slider)
        content.addView(TextView(this).apply { text="60–500,000 instructions/s · logarithmic scale\nAutomatic regulation uses timer polling when it can be identified. CHIP-8 timers remain at 60 Hz." })
        refreshLabel()
        fun applySpeed() {
            store.chip8AutoEnabled(chip8RomHash, core.id(), automatic)
            store.chip8ManualSpeed(chip8RomHash, core.id(), selected)
            store.chip8Speed(game.id, core.id(), selected)
            val rate = if (automatic) automaticRate else selected
            retro.queueEvent {
                retro.updateVariables(
                    Variable(Chip8Speed.autoOption(core.id()), if (automatic) "enabled" else "disabled"),
                    Variable(Chip8Speed.option(core.id()), rate.toString()),
                )
            }
            resumeFromMenu()
        }
        AlertDialog.Builder(this).setTitle("Emulation speed").setView(content)
            .setPositiveButton("Apply") {_,_->applySpeed()}
            .setNeutralButton("Automatic") {_,_->automatic=true;applySpeed()}
            .setNegativeButton("Cancel") {_,_->resumeFromMenu()}
            .setOnCancelListener {resumeFromMenu()}.show()
    }

    private fun openMenu() {
        if (!ready || menu) return
        pauseForMenu()
        val menuItems =
            mutableListOf(
                "Resume",
                "Save state",
                "Load state",
                "Edit controls",
                "Controllers",
                "Screen orientation",
                "Screen spacing",
                "Reset game",
                "Return to library",
            )
        val dualScreen = game.system == Console.DS || game.system == Console.THREEDS
        if (!dualScreen) menuItems.removeAt(6)
        if (core.id() == "mupen64plus_next") {
            val mode = if (store.n64Deinterlace(game.id)) "On" else "Off"
            menuItems.add("N64 bob deinterlacing: $mode")
        }
        val pceCropIndex = if (core.id() == "pcecd") {
            menuItems.size.also {
                val state = if (store.pceCdTrimBottom(game.id)) "On" else "Off"
                menuItems.add("Trim bottom edge · $state")
            }
        } else -1
        val vmuMenuIndex=if(core.id()=="flycast")menuItems.size else -1
        if(vmuMenuIndex>=0)menuItems.add("VMU · launch standalone")
        val chip8SpeedIndex=if(Chip8Speed.supported(core.id())) menuItems.size else -1
        if(chip8SpeedIndex>=0) menuItems.add("Emulation speed · ${if (chip8AutoEnabled()) "Automatic" else "Manual"} · ${Chip8Speed.label(chip8EffectiveRate())}")
        val frameRateIndex = menuItems.size
        menuItems.add("Frame rate counter · ${if (store.showFrameRate()) "On" else "Off"}")
        val directionIndex = if(pad.directionalControls().isNotEmpty())menuItems.size else -1
        if(directionIndex>=0)menuItems.add("Directional controls")
        val touchSettingsIndex = menuItems.size
        menuItems.add("Touch controls")
        val gunMenuIndex=if(TouchLightGun.choices(game.system).size>1) menuItems.size else -1
        if(gunMenuIndex>=0) menuItems.add("Touch light gun · ${if(lightGunSelection==TouchLightGun.AUTO) "Auto · " else ""}${lightGunDevice.label()}")
        val paddleMenuIndex=if(TouchPaddle.supported(game.system,core.id())) menuItems.size else -1
        if(paddleMenuIndex>=0) menuItems.add("Master System paddle · ${if(paddleEnabled) "On" else "Off"}")
        val mouseMenuIndex=if(TouchMouse.supported(game.system,core.id())) menuItems.size else -1
        if(mouseMenuIndex>=0) menuItems.add("Genesis Mega Mouse · ${if(mouseEnabled) "On" else "Off"}")
        val fmMenuIndex=if(core.id()=="sms") menuItems.size else -1
        if(fmMenuIndex>=0) menuItems.add("Yamaha FM · ${masterSystemFm().label}")
        val keyboardMenuIndex =
            if (game.system == Console.NES && core.id() == "fceumm") menuItems.size else -1
        if (keyboardMenuIndex >= 0)
            menuItems.add("Family BASIC keyboard · ${if (famicomKeyboardConnected) "Connected" else "Disconnected"}")
        val regionMenuIndex=if(MediaRegion.supported(game.system))menuItems.size else -1
        if(regionMenuIndex>=0)menuItems.add("Region · ${store.regionOverride(game.id)?.title ?: "Auto"}")
        val videoStandardIndex = if (core.id().startsWith("segacd_")) {
            menuItems.size.also { menuItems.add("Video standard · ${store.segaCdVideoStandard(game.id).label}") }
        } else -1
        val debugIndex=if(org.infiniforge.bug.InfiniBug.enabled(this))menuItems.size else -1
        if(debugIndex>=0)menuItems.add("Offload debug information")
        AlertDialog.Builder(this)
            .setTitle(game.name)
            .setItems(menuItems.toTypedArray()) { _, n ->
                if(n==directionIndex) {
                    val directions=pad.directionalControls()
                    AlertDialog.Builder(this).setTitle("Directional controls")
                        .setItems(directions.map {it.label()}.toTypedArray()) {_,i->pad.editDirection(directions[i])}
                        .setOnCancelListener {resumeFromMenu()}.show()
                    return@setItems
                }
                if(n==chip8SpeedIndex) {chooseChip8Speed();return@setItems}
                if(n==vmuMenuIndex) {showVmuStandaloneDialog();return@setItems}
                if (n == frameRateIndex) {
                    val enabled = !store.showFrameRate()
                    store.showFrameRate(enabled)
                    frameRateLabel?.visibility = if (enabled) View.VISIBLE else View.GONE
                    resetFrameRate()
                    resumeFromMenu()
                    return@setItems
                }
                if (n == touchSettingsIndex) {
                    touchControllerDialog(this, touchSettings, ::updateTouchController, ::resumeFromMenu)
                    return@setItems
                }
                if (n == pceCropIndex) {
                    val enabled = !store.pceCdTrimBottom(game.id)
                    store.pceCdTrimBottom(game.id, enabled)
                    val scanline = CoreSettings.pceCdLastScanline(enabled)
                    retro.queueEvent { retro.updateVariables(Variable(CoreSettings.PCE_LAST_SCANLINE, scanline)) }
                    resumeFromMenu()
                    return@setItems
                }
                if(n==debugIndex) {resumeFromMenu();PlayDiagnostics.share(this);return@setItems}
                if(n==gunMenuIndex) { chooseLightGun();return@setItems }
                if(n==paddleMenuIndex) { toggleMasterSystemPaddle();return@setItems }
                if(n==mouseMenuIndex) { toggleGenesisMouse();return@setItems }
                if(n==fmMenuIndex) { chooseMasterSystemFm();return@setItems }
                if(n==keyboardMenuIndex) { toggleFamicomKeyboard();return@setItems }
                if(n==regionMenuIndex) {chooseRegion();return@setItems}
                if (n == videoStandardIndex) { chooseSegaCdVideoStandard(); return@setItems }
                when (if (!dualScreen && n >= 6) n + 1 else n) {
                    0 -> resumeFromMenu()
                    1 -> {
                        resumeFromMenu()
                        saveState()
                    }
                    2 -> {
                        resumeFromMenu()
                        loadState()
                    }
                    3 -> editControls()
                    4 -> {
                        PlayUi.controllerDialog(this, router)
                        resumeFromMenu()
                    }
                    5 -> {
                        PlayUi.orientation(this)
                        resumeFromMenu()
                    }
                    6 -> {
                        PlayUi.gapDialog(this, pad, store) { geometry() }
                        resumeFromMenu()
                    }
                    7 -> {
                        resumeFromMenu()
                        quit(restart = true)
                    }
                    8 -> {
                        resumeFromMenu()
                        quit()
                    }
                    9 -> {
                        val enabled = !store.n64Deinterlace(game.id)
                        store.n64Deinterlace(game.id, enabled)
                        retro.queueEvent { NativeScreens.setN64Deinterlace(enabled) }
                        resumeFromMenu()
                        toast(
                            if (enabled) "N64 bob deinterlacing enabled"
                            else "N64 bob deinterlacing disabled"
                        )
                    }
                }
            }
            .setOnCancelListener { resumeFromMenu() }
            .show()
    }

    private fun editControls() {
        touchModeToggle?.visibility = View.GONE
        pad.editing = true
        val actions =
            arrayOf("Size / position of selected control", "Reset this orientation", "Done")
        val done =
            PlayUi.button(this, "Edit: tap / drag / pinch · Done") {
                    AlertDialog.Builder(this)
                        .setTitle("Edit controls")
                        .setItems(actions) { _, n ->
                            when (n) {
                                0 -> PlayUi.controlSettings(this, pad)
                                1 -> {
                                    pad.controls = pad.defaults(portrait())
                                    pad.onChanged()
                                    pad.invalidate()
                                }
                                2 -> {
                                    (pad.parent as? FrameLayout)?.let { parent ->
                                        for (i in parent.childCount - 1 downTo 0) {
                                            val child = parent.getChildAt(i)
                                            if (child.tag == "editDone") parent.removeView(child)
                                        }
                                    }
                                    resumeFromMenu()
                                }
                            }
                        }
                        .show()
                }
                .apply { tag = "editDone" }
        (pad.parent as FrameLayout).addView(
            done,
            FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL),
        )
        toast("Tap a control, drag it, or pinch it to resize")
    }

    private fun write(file: File, bytes: ByteArray) {
        file.parentFile!!.mkdirs()
        val temp = File(file.parentFile, file.name + ".next")
        temp.outputStream().use {
            it.write(bytes)
            it.flush()
        }
        java.nio.file.Files.move(
            temp.toPath(),
            file.toPath(),
            java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
        )
    }

    private fun saveRam(done: (() -> Unit)? = null) {
        if (!ready) {
            done?.invoke()
            return
        }
        retro.queueEvent {
            val result = runCatching { retro.serializeSRAM(false) }
            worker.execute {
                result.onSuccess {
                    if (it.isNotEmpty())
                        runCatching { write(ramFile, it) }
                            .onFailure {
                                runOnUiThread { toast("Save memory failed: ${it.message}") }
                            }
                }
                if (done != null) runOnUiThread(done)
            }
        }
    }

    private fun showVmuStandaloneDialog() {
        if(!ready || core.id()!="flycast")return
        pauseForMenu()
        AlertDialog.Builder(this).setTitle("Launch VMU standalone?")
            .setMessage("Save a Dreamcast checkpoint and run a copy of this VMU's mini-game? Returning from the VMU restores Dreamcast. Its memory card and your manual state slot stay unchanged.")
            .setPositiveButton("Launch VMU") {_,_->
                loadingOverlay.show("Saving Dreamcast checkpoint…")
                retro.queueEvent {
                    val capture=runCatching {
                        val card=NativeScreens.vmuCard()?:error("The VMU in Port A is unavailable")
                        VmuMedia.program("card.bin",card)
                        val state=retro.serializeState(false)
                        require(state.isNotEmpty()) {"This Dreamcast core could not create a checkpoint"}
                        state to card
                    }
                    worker.execute {
                        val result=capture.mapCatching {(state,card)->VmuHandoff.prepare(this,game,state,card)}
                        runOnUiThread {
                            result.fold({child->handoffVmu=child.id;quit()}, {error->
                                PlayDiagnostics.failure("vmu.handoff.failed",error)
                                loadingOverlay.hide()
                                AlertDialog.Builder(this).setTitle("VMU could not launch").setMessage(error.message)
                                    .setPositiveButton("Return to Dreamcast") {_,_->resumeFromMenu()}
                                    .setOnCancelListener {resumeFromMenu()}.show()
                            })
                        }
                    }
                }
            }
            .setNegativeButton("Keep playing") {_,_->resumeFromMenu()}
            .setOnCancelListener {resumeFromMenu()}.show()
    }

    private fun restoreDreamcastAfterVmu() {
        retro.renderMode=GLSurfaceView.RENDERMODE_WHEN_DIRTY
        worker.execute {
            val state=runCatching {VmuHandoff.state(this,game.id)}
            state.onSuccess {bytes->retro.queueEvent {
                val restored=runCatching {
                    val accepted=retro.unserializeState(bytes,false)
                    if(accepted) { StereoVideo.discontinuity(); PixelVideo.discontinuity(); applyLightGun() }
                    accepted
                }
                runOnUiThread {
                    if(restored.getOrDefault(false)) {
                        retro.requestRender()
                        restoreVmuCheckpoint=false
                        VmuHandoff.restored(this,game.id)
                        resumeFromMenu()
                    } else showPreparationError(restored.exceptionOrNull()?:IllegalStateException("Dreamcast rejected its VMU checkpoint"))
                }
            }}.onFailure {error->runOnUiThread {showPreparationError(error)}}
        }
    }

    private fun saveAutomaticSnapshot(after: (() -> Unit)? = null) {
        if (!::retro.isInitialized || !ready || coreFailed) {
            after?.invoke()
            return
        }
        retro.queueEvent {
            val captured = runCatching { retro.serializeState(false) }
            worker.execute {
                val saved = captured.mapCatching { bytes ->
                    require(bytes.isNotEmpty() && bytes.size.toLong() <= AutoSnapshotStore.MAX_BYTES) {
                        "Core does not support a bounded save state"
                    }
                    AutoSnapshotStore(this).save(game, core.id(), bytes)
                }
                runOnUiThread {
                    saved.fold(
                        { published -> PlayDiagnostics.event("snapshot.save", "game=${game.id} core=${core.id()} result=${if (published) "saved" else "local_only"}") },
                        { error ->
                            PlayDiagnostics.failure("snapshot.save.failed", error)
                            toast("Snapshot could not be saved: ${error.message ?: "storage request failed"}")
                        },
                    )
                    after?.invoke()
                }
            }
        }
        retro.requestRender()
    }

    private fun saveState() {
        retro.queueEvent {
            val result = runCatching { retro.serializeState(false) }
            worker.execute {
                val saved =
                    result.mapCatching {
                        require(it.isNotEmpty() && it.size <= 128 * 1024 * 1024) {
                            "Core does not support a bounded save state"
                        }
                        write(stateFile, it)
                    }
                runOnUiThread {
                    saved.fold({ toast("State saved") }, { toast("Unable to save: ${it.message}") })
                }
            }
        }
    }

    private fun loadState() {
        worker.execute {
            val result = runCatching {
                require(stateFile.isFile && stateFile.length() in 1..128 * 1024 * 1024) {
                    "No saved state for this game and core"
                }
                stateFile.readBytes()
            }
            result
                .onSuccess { bytes ->
                    retro.queueEvent {
                        val loaded = runCatching {
                            val restored=retro.unserializeState(bytes,false)
                            if(restored) {
                                StereoVideo.discontinuity(); PixelVideo.discontinuity(); applyLightGun()
                                if(Chip8Speed.supported(core.id())) {
                                    val rate=chip8EffectiveRate()
                                    val option=Chip8Speed.option(core.id())
                                    // JAXE snapshots include their old CPU clock. Restore the
                                    // independent automatic/manual choice with the active rate.
                                    retro.updateVariables(Variable(Chip8Speed.autoOption(core.id()),if(chip8AutoEnabled()) "enabled" else "disabled"),Variable(option,if(rate==60) "61" else "60"),Variable(option,rate.toString()))
                                }
                            }
                            restored
                        }.getOrDefault(false)
                        runOnUiThread {
                            if(loaded) retro.requestRender()
                            toast(if (loaded) "State loaded" else "Core rejected the saved state")
                        }
                    }
                }
                .onFailure { runOnUiThread { toast(it.message ?: "Unable to load state") } }
        }
    }

    private fun quit(restart: Boolean = false) {
        if (closing) return
        if (restart && ::game.isInitialized && ::core.isInitialized) {
            AutoSnapshotStore(this).clear(game, core.id())
            PlayDiagnostics.event("snapshot.clear", "game=${game.id} core=${core.id()} reason=reset")
        }
        closing = true
        restarting = restart
        pad.release()
        clear("")
        if (ready && !coreFailed && !restarting) {
            saveAutomaticSnapshot { saveRam { finish() } }
        } else saveRam { finish() }
    }

    private fun toast(message: String) {
        if (!isDestroyed) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun finish() {
        cdAudio?.stopRemoteReads()
        PlayDiagnostics.event("session.finish","ready=$ready failed=$coreFailed")
        val returningFromVmu=!restarting && ::game.isInitialized && game.system==Console.VMU && VmuHandoff.resumeFor(this,game.id)!=null
        if (restarting || handoffVmu!=null || returningFromVmu) {
            restarting=true
            // The next compatibility session can start in this process before Android destroys this Activity.
            closeSession()
            setResult(RESULT_OK, if(handoffVmu!=null)android.content.Intent().putExtra("launchVmu",handoffVmu)
                else if(returningFromVmu)android.content.Intent().putExtra("finishedGame",game.id)
                else android.content.Intent().putExtra("restartGame", game.id))
        } else {
            setResult(RESULT_OK,android.content.Intent().putExtra("finishedGame",if(::game.isInitialized)game.id else ""))
            // Destroy the emulator while its GL thread is still available. Dolphin's
            // single-core teardown must run on the thread that installed its signal stack.
            closeSession()
        }
        super.finish()
    }

    override fun onStart() {
        super.onStart()
        if (::router.isInitialized) router.start()
        if (::retro.isInitialized && !restarting) registry.currentState = Lifecycle.State.STARTED
    }

    private fun updateStereoSensor() {
        val sensors=getSystemService(SENSOR_SERVICE) as android.hardware.SensorManager
        sensors.unregisterListener(sensorListener)
        if(!active || stereoRow==null || StereoVideo.selected!=5) return
        val sensor=sensors.getDefaultSensor(android.hardware.Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
        sensor?.let { sensors.registerListener(sensorListener,it,android.hardware.SensorManager.SENSOR_DELAY_GAME) }
    }

    override fun onResume() {
        super.onResume()
        active = true
        PlayDiagnostics.event("session.resume", "ready=$ready menu=$menu")
        touchHandler.removeCallbacks(memoryWatch);touchHandler.post(memoryWatch)
        revealControls();stereoRow?.visibility=View.GONE
        touchIdle.touch(SystemClock.uptimeMillis(),0);scheduleControlsHide()
        if(::pad.isInitialized) pad.post { geometry() }
        tilt.reset();updateStereoSensor()
        if (starting && ::retro.isInitialized && ::loadingOverlay.isInitialized)
            loadingOverlay.show("Starting ${game.name}…")
        if (::retro.isInitialized && !coreFailed && !restarting) {
            retro.renderMode = if (menu) GLSurfaceView.RENDERMODE_WHEN_DIRTY else GLSurfaceView.RENDERMODE_CONTINUOUSLY
            registry.currentState = Lifecycle.State.RESUMED
        }
    }

    override fun onPause() {
        PlayDiagnostics.event("session.pause", "ready=$ready menu=$menu")
        touchHandler.removeCallbacks(memoryWatch)
        touchHandler.removeCallbacks(hideControls)
        (getSystemService(SENSOR_SERVICE) as android.hardware.SensorManager).unregisterListener(sensorListener)
        if (::loadingOverlay.isInitialized) loadingOverlay.hide()
        if (::pad.isInitialized && !restarting) {
            pad.release()
            clear("")
            closeVirtualKeyboard()
            releasePhysicalKeyboard()
            releaseMouseInput()
            if (!closing) {
                saveRam()
                if (ready && !coreFailed) saveAutomaticSnapshot()
            }
        }
        active = false
        if (::retro.isInitialized && !restarting) registry.currentState = Lifecycle.State.STARTED
        resetFrameRate()
        super.onPause()
    }

    override fun onStop() {
        if (::router.isInitialized) router.stop()
        if (::retro.isInitialized && !restarting) registry.currentState = Lifecycle.State.CREATED
        super.onStop()
    }

    override fun onDestroy() {
        touchHandler.removeCallbacks(memoryWatch)
        touchHandler.removeCallbacks(hideControls)
        if (::loadingOverlay.isInitialized) loadingOverlay.hide()
        closeSession()
        StereoVideo.onDetectionChanged=null
        worker.shutdown()
        super.onDestroy()
    }

    private fun closeSession() {
        ready = false
        if(vmuAvailable) {NativeScreens.vmuClose();vmuAvailable=false}
        if (::retro.isInitialized && registry.currentState != Lifecycle.State.DESTROYED)
            registry.currentState = Lifecycle.State.DESTROYED
        audioClosing.set(true)
        cdAudio?.close()
        cdAudio = null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (active && starting && ::retro.isInitialized && ::loadingOverlay.isInitialized)
            loadingOverlay.show("Starting ${game.name}…")
        if(::pad.isInitialized)pad.post { geometry() }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyboardDevice = event.device?.let {
            it.supportsSource(InputDevice.SOURCE_KEYBOARD) &&
                !it.supportsSource(InputDevice.SOURCE_GAMEPAD) &&
                !it.supportsSource(InputDevice.SOURCE_JOYSTICK)
        } == true
        if (::core.isInitialized && ::retro.isInitialized && ready && !menu && keyboardInputEnabled() &&
            keyboardDevice && isKeyboardKey(event.keyCode) &&
            event.action in setOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 0 && physicalKeyboardHeld.add(event.keyCode))
                    retro.sendKeyEvent(event.action, event.keyCode, keyboardEventPort)
            } else if (physicalKeyboardHeld.remove(event.keyCode)) {
                retro.sendKeyEvent(event.action, event.keyCode, keyboardEventPort)
            }
            return true
        }
        return if (::router.isInitialized && router.key(event)) true else super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        if (routePhysicalMouse(event)) true else super.dispatchGenericMotionEvent(event)

    override fun onGenericMotionEvent(event: MotionEvent) =
        if (::router.isInitialized && router.motion(event)) true
        else super.onGenericMotionEvent(event)

    @Deprecated("Activity back bridge")
    override fun onBackPressed() {
        if (!::retro.isInitialized) {audioClosing.set(true);finish()}
        else if (menu) resumeFromMenu() else openMenu()
    }
}
