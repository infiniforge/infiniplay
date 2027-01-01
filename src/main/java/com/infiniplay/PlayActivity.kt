package com.infiniplay

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.*
import com.infiniplay.core.*
import io.github.gretchycat.infiniselect.*
import java.io.File
import java.util.concurrent.Executors

class PlayActivity : Activity() {
    private lateinit var store: PlayStore
    private lateinit var root: LinearLayout
    private var system = Console.NES
    private var coreId = "quicknes"
    private var pendingGame: String? = null
    private var sessionRequest:SessionStartup.Request?=null
    private var launchTrace: PlayDiagnostics.LaunchTrace? = null
    private var picking = "game"
    private var firmwareName = ""
    private var regionCheckedGame: String? = null
    private var pendingRegion: MediaRegion.Region? = null
    private var regionDetail = ""
    private val progress = LaunchProgress()
    private val busy
        get() = progress.blocked()

    private lateinit var loadingOverlay: LoadingOverlay
    private var cancelWork:(()->Unit)?=null
    private var currentCancellation:WorkCancellation?=null
    private var openingListings: FolderStorage.ListingCache? = null
    private var loadingLabel = "Loading…"
    private var loadingMediaName:String?=null
    private var loadingCompleted: Long? = null
    private var loadingTotal: Long? = null
    @Volatile private var lastPreparationLabel=""
    @Volatile private var lastPreparationAt=0L
    private fun preparationProgress(label: String, completed: Long?, total: Long?) {
        val now=SystemClock.elapsedRealtime()
        if(completed!=null && (total==null || completed<total) && label==lastPreparationLabel && now-lastPreparationAt<150)return
        lastPreparationLabel=label;lastPreparationAt=now
        runOnUiThread {
            if(!isDestroyed && progress.loading() && currentCancellation?.cancelled!=true) {
                loadingLabel=label;loadingCompleted=completed;loadingTotal=total
                refreshLibrary()
            }
        }
    }
    private var resumed = false
    private var restorePendingLaunch = false
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var browser: EmbeddedFileBrowser
    private lateinit var statusText: TextView
    private lateinit var favoriteBanner:LinearLayout
    private lateinit var favoriteTitle:TextView
    private lateinit var favoriteStep:TextView
    private lateinit var favoriteBytes:TextView
    private lateinit var favoriteProgress:ProgressBar
    private lateinit var favoriteLaunch:Button
    private lateinit var favoriteCancel:Button
    private lateinit var favoriteAudioNotice:TextView
    private lateinit var favoriteNotice:TextView
    private lateinit var favoriteError:TextView
    private val favoriteObserver:(FavoriteTransfers.State?)->Unit={renderFavoriteTransfer(it)}
    private var page = "recents"
    private var displayedPage: String? = null
    private var savingOpenLocation = false
    private lateinit var collections: PlayCollections
    private var incoming: Intent? = null
    private var queuedIncoming: Intent? = null
    private lateinit var router: GamepadRouter

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        PlayDiagnostics.initialize(this)
        store = PlayStore(this)
        collections = PlayCollections(this)
        page = state?.getString("page") ?: "recents"
        system =
            runCatching { Console.valueOf(state?.getString("system") ?: "NES") }
                .getOrDefault(Console.NES)
        coreId = state?.getString("core") ?: "quicknes"
        pendingGame = state?.getString("pending")
        launchTrace = PlayDiagnostics.LaunchTrace.read(state)
        restorePendingLaunch = pendingGame != null
        if (restorePendingLaunch) progress.beginSelection()
        picking = state?.getString("picking") ?: "game"
        firmwareName = state?.getString("firmware") ?: ""
        requestedOrientation = store.orientation()
        router = GamepadRouter(this, { _, _, _ -> }, { _, _, _, _, _ -> }, {}, {})
        build()
        FavoriteTransfers.observe(favoriteObserver)
        if (state == null) handleIncoming(intent)
    }

    private fun build() {
        root =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(PlayUi.background)
                fitsSystemWindows = true
            }
        setContentView(root)
        loadingOverlay = LoadingOverlay(this)
        val top = LinearLayout(this)
        top.addView(
            PlayUi.button(this, "☰") { if (!busy) setupMenu() }
                .apply { contentDescription = "Setup menu" }
        )
        top.addView(PlayUi.label(this, "InfiniPlay", 24f), LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(org.infiniforge.bug.InfiniBug.button(this))
        root.addView(top)
        val tabs = LinearLayout(this)
        for ((id, label) in
            listOf("recents" to "Recents", "favorites" to "Favorites", "open" to "Open")) {
            tabs.addView(
                PlayUi.button(this, label) { if (!busy) showPage(id) },
                LinearLayout.LayoutParams(0, -2, 1f),
            )
        }
        root.addView(tabs)
        statusText = PlayUi.label(this, "")
        root.addView(statusText)
        favoriteBanner=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;visibility=View.GONE}
        root.addView(favoriteBanner)
        browser =
            EmbeddedFileBrowser(this).apply {
                mediaQueueEnabled = false
                selectLinkDocuments =
                    true // Play owns the system hint stored in its .iflink documents.
                onSelected = { if (progress.beginSelection()) openSelection(it) }
                fileActions = gameFileActions()
                onFileAction = { action, item -> if (!busy) handleGameFileAction(action, item) }
                onRequestOpen = {
                    if (!busy) {
                        picking = "game"
                        browse()
                    }
                }
                onError = { message("Storage", it) }
            }
        root.addView(browser, LinearLayout.LayoutParams(-1, 0, 1f))
        if (intent?.action !in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND)) showPage(page)
        else browser.open()
    }

    private fun setupMenu() {
        AlertDialog.Builder(this)
            .setTitle("Setup")
            .setItems(
                arrayOf(
                    "Core / firmware",
                    "Edit controller layouts",
                    "Display / controllers / about",
                    if (browser.breadcrumbsEnabled) "Hide breadcrumb trail"
                    else "Show breadcrumb trail",
                )
            ) { _, n ->
                when (n) {
                    0 -> setupSystem { coreSettings() }
                    1 -> setupSystem { editControls() }
                    2 -> settings()
                    3 -> {
                        browser.breadcrumbsEnabled = !browser.breadcrumbsEnabled
                    }
                }
            }
            .show()
    }

    private fun setupSystem(action: () -> Unit) {
        val systems = Console.values()
        AlertDialog.Builder(this)
            .setTitle("Configure system")
            .setItems(systems.map { it.title }.toTypedArray()) { _, i ->
                system = systems[i]
                coreId = store.preferredCore(system)
                action()
            }
            .show()
    }

    private fun showPage(next: String) {
        if (next == "open" && displayedPage == "open") {
            if (savingOpenLocation) return
            savingOpenLocation = true
            browser.rememberLocation("infiniplay.open") { saved ->
                savingOpenLocation = false
                if (!isDestroyed) Toast.makeText(this,
                    if (saved) "Open location and breadcrumb trail saved"
                    else "Could not save the Open location. Wait for the browser, then retry.",
                    Toast.LENGTH_SHORT).show()
            }
            return
        }
        page = next
        browser.selectArchivesAsFiles = next != "open"
        browser.fileActions = gameFileActions(next == "favorites",next == "recents")
        work({
            if (next == "open") null
            else {
                collections.initialize(store.games())
                collections.directory(next)
            }
        }) { directory ->
            browser.sortByModified = next == "recents"
            displayedPage = next
            if (next != "open" || !browser.openRememberedLocation("infiniplay.open")) {
                browser.open(
                    directory,
                    if (next == "open") "Virtual root" else next.replaceFirstChar { it.uppercase() },
                    lockToDirectory = next != "open",
                )
            }
        }
    }

    private fun gameFileActions(favorites: Boolean = page == "favorites", recents: Boolean = page == "recents") =
        listOf(
            SelectionAction("open_emulator", "Open in emulator"),
            SelectionAction("change_engine", "Change emulation engine…"),
            if (favorites) SelectionAction("remove_favorite", "Remove favorite")
            else SelectionAction("add_favorite", "Add to favorites"),
        ) + if(recents) listOf(SelectionAction("remove_recent", "Remove from Recents")) else emptyList()

    private fun handleGameFileAction(action: String?, item: SelectionItem) {
        when (action) {
            null,
            "open_emulator" -> if (progress.beginSelection()) openSelection(item)
            "change_engine" -> changeItemEngine(item)
            "add_favorite" -> changeFavorite(item, true)
            "remove_favorite" -> changeFavorite(item, false)
            "remove_recent" -> removeRecent(item)
        }
    }

    private fun refreshLibrary() {
        if(::favoriteLaunch.isInitialized)favoriteLaunch.isEnabled=!busy && FavoriteTransfers.state?.let {it.game!=null || it.target!=null}==true
        if (::statusText.isInitialized)
            statusText.text = if (progress.loading()) loadingLabel else ""
        if (::loadingOverlay.isInitialized) {
            loadingOverlay.cancellation(cancelWork)
            loadingOverlay.mediaName(loadingMediaName)
            if (resumed && progress.loading()) loadingOverlay.show(loadingLabel,loadingCompleted,loadingTotal)
            else loadingOverlay.hide()
        }
    }

    private fun readGameLink(item: SelectionItem): FileShortcut {
        val source=InfiniSelect.requireSelectedSource(this,item.contentUri,
            item.authoritativeUri.toString(),item.name,item.mimeType,item.sizeBytes)
        return FileShortcut.read(this,source.contentUri)
    }

    private data class Opened(
        val item: SelectionItem,
        val hint: com.infiniplay.core.Console?,
        val detected: com.infiniplay.core.Console?,
        val directory: FileShortcut? = null,
    )

    private fun listingsForOpening(): FolderStorage.ListingCache =
        openingListings ?: FolderStorage.ListingCache(this).also { openingListings = it }

    private fun clearOpeningListings() {
        openingListings?.close()
        openingListings = null
    }

    private fun openSelection(item: SelectionItem, route: String = page) {
        val trace = PlayDiagnostics.LaunchTrace.start(this, route)
        launchTrace = trace
        val listings = listingsForOpening()
        work(
            read@{
                var selected = item
                var hint: com.infiniplay.core.Console? = null
                val seen = hashSetOf<String>()
                repeat(8) {
                    if (
                        selected.name.endsWith(".iflink", true) ||
                            selected.mimeType == FileShortcut.MIME
                    ) {
                        check(seen.add(selected.authoritativeUri.toString())) { "Cyclic game link" }
                        val link = readGameLink(selected)
                        if (link.targetIsDirectory) return@read Opened(selected, null, null, link)
                        hint =
                            link.system?.let {
                                runCatching { com.infiniplay.core.Console.valueOf(it) }.getOrNull()
                            }
                        val source =
                            InfiniSelect.requireSource(
                                this,
                                link.targetUri,
                                // Resolve current source metadata rather than trusting old
                                // links that named an extracted archive member.
                            )
                        selected =
                            SelectionItem(
                                source.contentUri,
                                source.displayName ?: link.displayName,
                                source.mimeType ?: link.mimeType,
                                source.sizeBytes,
                                sourceReference = source.authoritativeUri.toString(),
                            )
                    }
                }
                require(!selected.name.endsWith(".iflink", true)) { "Too many nested game links" }
                trace?.event("debug.launch.resolved",
                    "links=${seen.size} source_id=${PlayDiagnostics.sourceFingerprint(selected.authoritativeUri.toString())} scheme=${selected.authoritativeUri.scheme} name=${selected.name}")
                val known = store.findGame(selected.authoritativeUri.toString())
                val importer=MediaImport(this, listings, ::preparationProgress)
                val detected=if(known!=null && !importer.needsPreparation(known))
                    MediaSystem.fromFilename(known.file,known.system) else importer.identify(selected)
                Opened(selected, store.successfulSystem(selected.authoritativeUri.toString()) ?: hint ?: known?.system, detected)
            },
            label = "Opening ${item.name}…", mediaName = item.name,
            cancellation = WorkCancellation(),
            onFailure = { clearOpeningListings(); false },
        ) { opened ->
            val directory = opened.directory
            if (directory != null) {
                clearOpeningListings()
                progress.release()
                page = "open"
                displayedPage = "open"
                browser.selectArchivesAsFiles = false
                browser.fileActions = gameFileActions(false,false)
                browser.sortByModified = false
                browser.open(Uri.parse(directory.targetUri), directory.displayName)
            } else {
                val detected = opened.detected ?: opened.hint
                if (detected != null) finishOpening(opened.item, detected)
                else {
                    val systems = com.infiniplay.core.Console.values()
                    AlertDialog.Builder(this)
                        .setTitle("System for ${opened.item.name}")
                        .setItems(systems.map { it.title }.toTypedArray()) { _, i ->
                            finishOpening(opened.item, systems[i])
                        }
                        .setNegativeButton("Cancel") { _, _ -> cancelOpening() }
                        .setOnCancelListener { cancelOpening() }
                        .show()
                }
            }
        }
    }

    private fun changeItemEngine(item: SelectionItem) {
        work({
            val link = if(item.name.endsWith(".iflink",true) || item.mimeType==FileShortcut.MIME)
                readGameLink(item) else null
            val source = link?.targetUri ?: item.authoritativeUri.toString()
            val known = store.findGame(source)
            val selected = known?.system ?: link?.system?.let { runCatching { Console.valueOf(it) }.getOrNull() }
                ?: if(link==null) MediaImport(this, progress = ::preparationProgress).identify(item) else null
            source to selected
        }) { (source, selected) ->
            fun choose(system: Console) {
                val cores=CoreCatalog.ALL.filter { it.system()==system }
                val current=store.itemCore(source,system)
                AlertDialog.Builder(this).setTitle("Emulation engine")
                    .setSingleChoiceItems(cores.map { it.title() }.toTypedArray(),cores.indexOfFirst { it.id()==current }) { dialog,index ->
                        store.itemCore(source,system,cores[index].id())
                        dialog.dismiss()
                    }.setNegativeButton("Cancel",null).show()
            }
            if(selected!=null) choose(selected) else {
                val systems=Console.values()
                AlertDialog.Builder(this).setTitle("System for ${item.name}")
                    .setItems(systems.map { it.title }.toTypedArray()) { _,index -> choose(systems[index]) }
                    .setNegativeButton("Cancel",null).show()
            }
        }
    }

    private fun removeRecent(item:SelectionItem) {
        work({
            val link=readGameLink(item)
            val selected=link.system?.let { runCatching { Console.valueOf(it) }.getOrNull() }
                ?: store.successfulSystem(link.targetUri)
                ?: store.findGame(link.targetUri)?.system
                ?: MediaSystem.identify(link.displayName,byteArrayOf())
                ?: error("The Recent item has no system metadata")
            collections.removeRecent(link,selected)
        }) {
            browser.refresh()
            Toast.makeText(this,"Removed from Recents",Toast.LENGTH_SHORT).show()
        }
    }

    private fun changeFavorite(item: SelectionItem, add: Boolean) {
        work({
            val link = if (item.name.endsWith(".iflink", true) || item.mimeType == FileShortcut.MIME)
                readGameLink(item)
            else FileShortcut(item.authoritativeUri.toString(), item.name, item.mimeType)
            val originalName = store.findGame(link.targetUri)?.sourceName
            if(originalName.isNullOrBlank()) link else link.copy(displayName=originalName)
        }) { link ->
            if (link.targetIsDirectory) {
                message("Favorites", "Choose a game file to add to Favorites")
                return@work
            }
            val selected =
                link.system?.let { runCatching { Console.valueOf(it) }.getOrNull() }
                    ?: MediaSystem.identify(link.displayName, byteArrayOf())
                    ?: store.findGame(link.targetUri)?.system
            fun apply(system: Console) {
                if(add) { addOfflineFavorite(link,system);return }
                work({
                    synchronized(PlayStore.favoriteLock) {
                    val offline=store.offlineFavorite(link.targetUri)
                    val target=offline?.let {FileShortcut(it.source,it.name,it.mime,it.system.name)} ?: link
                    collections.favorite(target, system, false)
                    store.removeOfflineFavorite(link.targetUri,system) {
                        FavoriteMedia(this) { _,_,_ -> }.removePersistent(it)
                    }
                    }
                }) {
                    browser.refresh()
                    Toast.makeText(
                            this,
                            if (add) "Added to favorites" else "Favorite removed",
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                }
            }
            if (selected != null) apply(selected)
            else {
                val systems = Console.values()
                AlertDialog.Builder(this)
                    .setTitle("System for ${link.displayName}")
                    .setItems(systems.map { it.title }.toTypedArray()) { _, i -> apply(systems[i]) }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
    }

    private fun addOfflineFavorite(link:FileShortcut,system:Console) {
        if(FavoriteTransfers.state?.running==true) {
            Toast.makeText(this,"A Favorite transfer is already running",Toast.LENGTH_SHORT).show();return
        }
        val copier=FavoriteMedia(this,::preparationProgress)
        val inspection=WorkCancellation()
        work({
            inspection.check()
            val original=store.originalSource(link.targetUri)
            val existing=store.offlineFavorite(original)
            val reusable=existing?.takeIf {
                system !in CdLoading.systems && runCatching {val resolved=InfiniSelect.requireSource(this,it.source)
                    StorageAccess.openRead(this,resolved.contentUri).use { _ -> }}.isSuccess
            }
            if(reusable!=null) Triple(reusable,null,false) else {
                val source=runCatching {InfiniSelect.requireSource(this,original)}.getOrElse {error ->
                    existing?.let {InfiniSelect.requireSource(this,it.source)} ?: throw error
                }
                val selected=SelectionItem(source.contentUri,source.displayName ?: link.displayName,
                    source.mimeType ?: link.mimeType,source.sizeBytes,sourceReference=source.authoritativeUri.toString())
                val prepared=copier.prepare(selected,system)
                try {inspection.check()} catch(error:Throwable){prepared.close();throw error}
                val convertible=prepared.convertible
                PlayDiagnostics.event("favorite.inspect","system=$system entry=${prepared.entry} archive=${prepared.archiveName!=null} positional=${prepared.rangeConversion} convertible=$convertible files=${prepared.files.take(24)}")
                Triple(null,prepared,convertible)
            }
        },label="Inspecting favorite media…",mediaName=link.displayName,cancellation=inspection,onAbandoned={it.second?.close()}) { (existing,prepared,convertible) ->
            fun finish(format:com.infinifolder.audio.encode.CdAudioEncoder.Format?) {
                runCatching {FavoriteTransfers.start(this,prepared,existing,system,link,format)}.onFailure {error ->
                    worker.execute {prepared?.close()}
                    message("Unable to start Favorite transfer",error.message ?: error.javaClass.simpleName)
                }
            }
            val needsChd=prepared?.subchannel!=null
            val formats=if(needsChd)listOf(null,com.infinifolder.audio.encode.CdAudioEncoder.Format.FLAC)
                else listOf(null,com.infinifolder.audio.encode.CdAudioEncoder.Format.MP3,com.infinifolder.audio.encode.CdAudioEncoder.Format.FLAC)
            val formatLabels=if(needsChd)arrayOf("Original","FLAC (CHD)") else arrayOf("Original","MP3","FLAC")
            if(convertible) AlertDialog.Builder(this).setTitle("Choose a format")
                .setItems(formatLabels) {_,choice -> finish(formats[choice]) }
                .setNegativeButton("Cancel") {_,_->worker.execute {prepared?.close()}}
                .setOnCancelListener {worker.execute {prepared?.close()}}.show()
            else finish(null)
        }
    }

    private fun renderFavoriteTransfer(state:FavoriteTransfers.State?) {
        if(!::favoriteBanner.isInitialized || isDestroyed)return
        favoriteBanner.visibility=if(state==null)View.GONE else View.VISIBLE
        if(state==null)return
        if(!::favoriteTitle.isInitialized) {
            favoriteTitle=PlayUi.label(this,"",18f);favoriteBanner.addView(favoriteTitle)
            favoriteStep=PlayUi.label(this,"");favoriteBanner.addView(favoriteStep)
            favoriteProgress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {max=1000}
            favoriteBanner.addView(favoriteProgress,LinearLayout.LayoutParams(-1,(6*resources.displayMetrics.density).toInt()))
            favoriteBytes=PlayUi.label(this,"");favoriteBanner.addView(favoriteBytes)
            val buttons=LinearLayout(this)
            favoriteLaunch=PlayUi.button(this,"Launch") {launchFavoriteTransfer()};buttons.addView(favoriteLaunch)
            favoriteCancel=PlayUi.button(this,"Cancel") {
                if(FavoriteTransfers.state?.running==true)FavoriteTransfers.cancel()
                else {FavoriteTransfers.dismiss();browser.refresh()}
            };buttons.addView(favoriteCancel);favoriteBanner.addView(buttons)
            favoriteAudioNotice=PlayUi.label(this,"Audio may be missing until the audio files are ready.")
            favoriteBanner.addView(favoriteAudioNotice)
            favoriteNotice=PlayUi.label(this,"");favoriteBanner.addView(favoriteNotice)
            favoriteError=PlayUi.label(this,"");favoriteBanner.addView(favoriteError)
        }
        favoriteTitle.text=state.name.substringBeforeLast('.')
        favoriteStep.text=state.step
        favoriteProgress.visibility=if(state.running)View.VISIBLE else View.GONE
        val measured=state.total!=null && state.done!=null && state.total>0
        favoriteProgress.isIndeterminate=!measured
        if(measured)favoriteProgress.progress=(checkNotNull(state.done).toDouble()/checkNotNull(state.total)*1000).toInt().coerceIn(0,1000)
        favoriteBytes.visibility=if(measured)View.VISIBLE else View.GONE
        if(measured)favoriteBytes.text="${android.text.format.Formatter.formatShortFileSize(this,checkNotNull(state.done))} / ${android.text.format.Formatter.formatShortFileSize(this,checkNotNull(state.total))}"
        val ready=state.game!=null || state.target!=null
        favoriteLaunch.isEnabled=ready && !busy
        favoriteCancel.text=if(state.running)"Cancel" else "Dismiss"
        favoriteCancel.isEnabled=state.step!="Canceling…"
        favoriteAudioNotice.visibility=if(ready && state.running)View.VISIBLE else View.GONE
        favoriteNotice.text=state.notice;favoriteNotice.visibility=if(state.notice==null)View.GONE else View.VISIBLE
        favoriteError.text=state.error;favoriteError.visibility=if(state.error==null)View.GONE else View.VISIBLE
    }

    private fun launchFavoriteTransfer() {
        val transfer=FavoriteTransfers.state ?: return
        transfer.game?.let {game ->
            if(!progress.beginSelection())return
            launchTrace = PlayDiagnostics.LaunchTrace.start(this, "favorite-transfer")?.apply {
                event("debug.launch.plan", "plan=transfer-ready game=${game.id} entry=${game.file} source_id=${PlayDiagnostics.sourceFingerprint(game.source)}")
            }
            system=game.system;coreId=store.itemCore(game.source,system)
            pendingGame=game.id;regionCheckedGame=null;pendingRegion=null
            launchPending();return
        }
        val target=transfer.target ?: return
        if(!progress.beginSelection())return
        launchTrace = PlayDiagnostics.LaunchTrace.start(this, "favorite-transfer")
        work({InfiniSelect.requireSource(this,target.targetUri)},label="Opening ${target.displayName}…",mediaName=target.displayName) {source ->
            finishOpening(SelectionItem(source.contentUri,source.displayName ?: target.displayName,source.mimeType ?: target.mimeType,
                source.sizeBytes,sourceReference=source.authoritativeUri.toString()),transfer.system)
        }
    }

    private fun finishOpening(
        item: SelectionItem,
        selected: com.infiniplay.core.Console,
        allowEstimatedDisc:Boolean=false,
    ) {
        val listings = listingsForOpening()
        val trace = launchTrace
        work(
            {
                val known=store.findGame(item.authoritativeUri.toString(),selected)
                val importer=MediaImport(this, listings, ::preparationProgress)
                val (game, plan) = when {
                    known==null -> importer.game(item,selected,allowEstimatedDisc).also {store.addGame(it)} to "import"
                    known.source != item.authoritativeUri.toString() ->
                        importer.refresh(item,known,store,allowEstimatedDisc) to "source-change"
                    importer.needsPreparation(known) -> importer.refresh(item,known,store,allowEstimatedDisc) to "refresh"
                    else -> known to "reuse"
                }
                trace?.event("debug.launch.plan",
                    "plan=$plan game=${game.id} entry=${game.file} source_id=${PlayDiagnostics.sourceFingerprint(game.source)}")
                game
            },
            label = "Opening ${item.name}…",mediaName=item.name,
            cancellation = WorkCancellation(),
            onFailure = { error ->
                if(error is MediaSources.EstimatedDisc) {
                    AlertDialog.Builder(this)
                        .setTitle("Numbered ISO/MP3 disc")
                        .setMessage("Found ${error.tracks.size} numbered tracks without a disc descriptor. Create an estimated layout with two-second gaps before audio tracks? Original track indices and gaps are unavailable, so timing may differ.\n\n"+error.tracks.take(8).joinToString("\n")+if(error.tracks.size>8)"\n…" else "")
                        .setPositiveButton("Use estimated layout") { _, _ -> finishOpening(item,selected,true) }
                        .setNegativeButton("Cancel") { _, _ -> cancelOpening() }
                        .setOnCancelListener { cancelOpening() }.show()
                    true
                } else {
                    clearOpeningListings()
                    false
                }
            },
        ) { game ->
            clearOpeningListings()
            system = game.system
            coreId = store.itemCore(game.source, system)
            incoming = null
            pendingGame = game.id
            regionCheckedGame = null
            pendingRegion = null
            launchPending()
        }
    }

    private fun handleIncoming(data: Intent?) {
        if(data?.hasExtra("favoriteLaunch")==true) {launchFavoriteTransfer();return}
        if (data?.action !in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND)) return
        incoming = data
        val uri =
            if (data?.action == Intent.ACTION_SEND) {
                @Suppress("DEPRECATION")
                data.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                    ?: data.clipData?.getItemAt(0)?.uri
            } else data?.data
        if (uri == null || !progress.beginSelection()) return
        val result = Intent(data).setData(uri)
        StorageAccess.persist(this, result)
        val route = if (data?.action == Intent.ACTION_SEND) "android-share" else "android-view"
        work({ InfiniSelect.readResult(this, result).items.single() }) { openSelection(it, route) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (busy) queuedIncoming = intent else handleIncoming(intent)
    }

    @Deprecated("Activity back bridge")
    override fun onBackPressed() {
        if (!browser.goBack()) super.onBackPressed()
    }

    private fun settings() {
        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setItems(
                arrayOf(
                    "Screen orientation",
                    "USB / Bluetooth controllers",
                    "Screen spacing",
                    "3D output modes",
                    "About / acknowledgments",
                )
            ) { _, n ->
                when (n) {
                    0 -> PlayUi.orientation(this)
                    1 -> PlayUi.controllerDialog(this, router)
                    2 ->
                        setupSystem {
                            if (system.dual())
                                PlayUi.gapDialog(
                                    this,
                                    PadView(this).apply { system = this@PlayActivity.system },
                                    store,
                                ) {}
                            else message("Screen spacing", "Screen spacing applies to DS and 3DS.")
                        }
                    3 -> message("3D output modes", "Virtual Boy, Master System and NES have an output-mode slider below the game screen. Each session starts in Flat mode. Select Anaglyph, Parallel, Cross-eye, Cardboard or Tilt during play. NES also has a per-game 3D source selector.")
                    4 -> {
                        val text =
                            PlayUi.label(
                                this,
                                assets.open("notices.txt").bufferedReader().use { it.readText() },
                            )
                        val scroll = ScrollView(this).apply { addView(text) }
                        AlertDialog.Builder(this)
                            .setTitle("InfiniPlay · Acknowledgments / licenses")
                            .setView(scroll)
                            .setPositiveButton("Done", null)
                            .show()
                    }
                }
            }
            .show()
    }

    private fun coreSettings() {
        val cores = CoreCatalog.ALL.filter { it.system() == system }
        AlertDialog.Builder(this)
            .setTitle("${system.title} core")
            .setSingleChoiceItems(
                cores
                    .map { it.title() + if (it.bundled()) " · built in" else " · import .so" }
                    .toTypedArray(),
                cores.indexOfFirst { it.id() == coreId },
            ) { d, n ->
                coreId = cores[n].id()
                store.preferredCore(system, coreId)
                d.dismiss()
                refreshLibrary()
                val core = CoreCatalog.get(coreId)
                val actions = mutableListOf("Use this core", "Import / replace core", "Firmware requirements")
                if (core.id() == "dolphin_wii") actions += "Import Wii NAND backup"
                AlertDialog.Builder(this)
                    .setTitle(core.title())
                    .setItems(actions.toTypedArray()) { _, action ->
                        when (action) {
                            1 ->
                                if (core.bundled())
                                    message(
                                        "Built-in core",
                                        "This core is compiled into InfiniPlay.",
                                    )
                                else {
                                    picking = "core"
                                    browse()
                                }
                            2 -> {
                                val req = Firmware.available(coreId)
                                message(
                                    "Firmware",
                                    if (req.isEmpty())
                                        "No mandatory firmware is declared for this core. Some games may need additional system files; see the core's own documentation."
                                    else
                                        req.joinToString("\n") {
                                            it.name() + " · " + it.description()
                                        },
                                )
                            }
                            3 -> importWiiNand()
                        }
                    }
                    .show()
            }
            .setNegativeButton("Done", null)
            .show()
    }

    private fun importWiiNand() {
        if (busy) return
        InfiniSelect.open(
            this,
            OpenRequest(
                clientId = "infiniplay.wii-nand",
                displayName = "Select BootMii nand.bin (and optional keys.bin)",
                allowMultiple = true,
                supportedExtensions = listOf("bin"),
                hideUnsupported = true,
            ),
            46,
        )
    }

    private fun editControls() {
        val dialog = Dialog(this, android.R.style.Theme_Material_NoActionBar)
        val box =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(PlayUi.background)
            }
        val preview =
            PadView(this).apply {
                system = this@PlayActivity.system
                editing = true
                onGeometry = {
                    val p =
                        resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
                    controls = store.layouts(system, p, defaults(p))
                    if (width > 0 && height > 0)
                        screens =
                            ScreenLayout.fitWithFooter(
                                system,
                                width.toDouble(),
                                height.toDouble(),
                                p,
                                store.gap(system),
                                screenFooter(p),
                            )
                    invalidate()
                }
                onChanged = {
                    val p = resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
                    store.saveLayout(system, p, controls, defaults(p))
                }
            }
        box.addView(
            PlayUi.label(this, "Drag a cluster to move. Pinch to resize; Size / position also has precise controls.")
        )
        val row = LinearLayout(this)
        box.addView(row)
        row.addView(
            PlayUi.button(this, "Size / position") { PlayUi.controlSettings(this, preview) },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        row.addView(
            PlayUi.button(this, "Reset") {
                preview.controls =
                    preview.defaults(
                        resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE,
                    )
                preview.onChanged()
                preview.invalidate()
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        row.addView(
            PlayUi.button(this, "Done") { dialog.dismiss() },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        box.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
        dialog.setContentView(box)
        dialog.show()
        dialog.window?.setLayout(-1, -1)
    }

    private fun browse() {
        InfiniSelect.open(
            this,
            OpenRequest(
                clientId = "infiniplay",
                fileActions =
                    when (picking) {
                        "game" -> gameFileActions(false,false)
                        "firmware" -> listOf(SelectionAction("use_firmware", "Use as firmware"))
                        else -> emptyList()
                    },
                displayName =
                    when (picking) {
                        "core" -> "Select Android arm64 Libretro core"
                        "firmware" -> "Select $firmwareName"
                        else -> "Select game or M3U disc set"
                    },
                supportedExtensions =
                    when (picking) {
                        "core" -> listOf("so")
                        "firmware" -> listOf("bin", "rom", "img", "pce", "zip")
                        else ->
                            listOf(
                                "vec", "j64", "jag", "abs", "cof",
                                "ch8", "c8", "hc8", "sc8", "xo8", "mc8",
                                "a26",
                                "a52",
                                "car",
                                "a78",
                                "lnx",
                                "lyx",
                                "sms",
                                "sg",
                                "gg",
                                "pce",
                                "sgx",
                                "32x",
                                "neo",
                                "vb",
                                "vboy",
                                "nes",
                                "fds",
                                "gb",
                                "gbc",
                                "sfc",
                                "smc",
                                "gba",
                                "agb",
                                "ngp",
                                "ngc",
                                "ngpc",
                                "ws",
                                "wsc",
                                "md",
                                "gen",
                                "z64",
                                "n64",
                                "v64",
                                "vms", "dci", "vmu", "gdi", "cdi", "gcm", "rvz", "gcz", "dol", "wad", "xiso",
                                "cue",
                                "chd",
                                "pbp",
                                "cso",
                                "elf",
                                "exe",
                                "3dsx",
                                "nrg",
                                "iso",
                                "zip",
                                "bin",
                                "rom",
                                "img",
                                "m3u",
                                "nds",
                                "3ds",
                                "cci",
                                "cxi",
                            ).plus(com.infinifolder.archive.ArchiveFormats.knownExtensions.filter {
                                MediaSources.isArchive("game.$it")
                            }).distinct()
                    },
            ),
            41,
        )
    }

    @Deprecated("Android activity result bridge")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (request == 43 || request==44) {
            PlayDiagnostics.event("launch.return","result=$result mode=${if(request==44)"compatibility" else "isolated"}")
            val session=sessionRequest
            session?.trace?.event("debug.launch.return", "result=$result mode=${if(request==44)"compatibility" else "isolated"}")
            val allowFallback=request==43 && result!=RESULT_OK && session!=null && SessionStartup.canFallback(this,session)
            val vmuResume=if(!allowFallback)VmuHandoff.resumeFor(this,session?.game?:data?.getStringExtra("finishedGame")) else null
            val restartGame = (if(result==RESULT_OK)data?.getStringExtra("launchVmu") else null)
                ?: (if (result == RESULT_OK) data?.getStringExtra("restartGame") else null) ?: vmuResume
            if (restartGame != null) {
                sessionRequest = null
                val game = store.games().firstOrNull { it.id == restartGame } ?: return
                if (progress.handingOff()) progress.release()
                if (!progress.beginSelection()) return
                system = game.system
                coreId = store.itemCore(game.source, system)
                pendingGame = game.id
                regionCheckedGame = null
                pendingRegion = null
                launchTrace = PlayDiagnostics.LaunchTrace.start(this, "reset")
                restorePendingLaunch = true
                resumePendingLaunch()
                return
            }
            if(request==43 && result!=RESULT_OK && session!=null && SessionStartup.canFallback(this,session)) {
                PlayDiagnostics.event("launch.compatibility","Android canceled isolated process startup before attachment; game=${session.game} core=${session.core}")
                SessionStartup.rememberCompatibility(this)
                startActivityForResult(SessionStartup.intent(this,session,true),44)
            } else {
                sessionRequest=null
                if(result!=RESULT_OK)message("Emulator stopped during startup",
                    "The emulator closed before returning normally. Offload debug information to capture the startup failure.")
            }
            return
        }
        if (request == 42) {
            if (result == RESULT_OK && data != null) {
                StorageAccess.persist(this, data)
                browser.open()
            }
            return
        }
        if (request == 46) {
            if (result != RESULT_OK || data == null) return
            StorageAccess.persist(this, data)
            val items = runCatching { InfiniSelect.readResult(this, data).items }.getOrElse { error ->
                message("Wii NAND", error.message ?: error.javaClass.simpleName)
                return
            }
            work({ WiiNandStore.importNand(this, items, ::preparationProgress) }, label = "Importing Wii NAND…") {
                message("Wii NAND imported", "The Dolphin Wii environment is ready. WiiWare WAD titles can now be launched.")
            }
            return
        }
        if (request != 41) return
        if (result != RESULT_OK || data == null) {
            cancelOpening()
            return
        }
        StorageAccess.persist(this, data)
        if (picking == "game") {
            if (!progress.beginSelection()) return
            work({ InfiniSelect.readResult(this, data) }) { selected ->
                when (selected.actionId) {
                    null,
                    "open_emulator" -> openSelection(selected.items.single(), "picker")
                    else -> {
                        progress.release()
                        handleGameFileAction(selected.actionId, selected.items.single())
                    }
                }
            }
            return
        }
        val kind = picking
        val selectedCore = coreId
        val expectedName = firmwareName
        work({
            val item = InfiniSelect.readResult(this, data).items.single()
            val importer = MediaImport(this, progress = ::preparationProgress)
            when (kind) {
                "core" -> {
                    val source =
                        InfiniSelect.requireSelectedSource(
                            this,
                            item.contentUri,
                            item.authoritativeUri.toString(),
                            item.name,
                            item.mimeType,
                            item.sizeBytes,
                        )
                    val path =
                        File(codeCacheDir, "cores/$selectedCore-${java.util.UUID.randomUUID()}.so")
                    importer.copy(source, path, 64 * 1024 * 1024L)
                    try {
                        validateCore(path)
                        check(path.setReadOnly()) { "Cannot protect imported core" }
                        store.corePath(selectedCore, path.absolutePath)
                    } catch (e: Exception) {
                        path.delete()
                        throw e
                    }
                    ""
                }
                else -> {
                    val req =
                        (Firmware.requirements(selectedCore,pendingRegion).firstOrNull {it.name()==expectedName}
                            ?: Firmware.available(selectedCore).single { it.name() == expectedName })
                    val source =
                        InfiniSelect.requireSelectedSource(
                            this,
                            item.contentUri,
                            item.authoritativeUri.toString(),
                            item.name,
                            item.mimeType,
                            item.sizeBytes,
                        )
                    val target = File(filesDir, "firmware/$selectedCore/${req.name()}")
                    val candidate = File(target.parentFile, "candidate.bin")
                    try {
                        importer.copy(source, candidate, 32 * 1024 * 1024L)
                        Firmware.validateFile(req, candidate)
                        java.nio.file.Files.move(
                            candidate.toPath(),
                            target.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        )
                    } finally {
                        candidate.delete()
                    }
                    ""
                }
            }
        }) {
            refreshLibrary()
            if (pendingGame != null) launchPending()
        }
    }

    private fun validateCore(file: File) {
        val b = ByteArray(20)
        file.inputStream().use { java.io.DataInputStream(it).readFully(b) }
        require(
            b.size == 20 &&
                b[0] == 0x7f.toByte() &&
                b[1] == 69.toByte() &&
                b[2] == 76.toByte() &&
                b[3] == 70.toByte() &&
                b[4] == 2.toByte() &&
                b[5] == 1.toByte() &&
                (b[18].toInt() and 255) == 183 &&
                b[19] == 0.toByte()
        ) {
            "Select an Android arm64 ELF Libretro .so core"
        }
    }

    private fun launchPending() {
        restorePendingLaunch = false
        val game =
            store.games().firstOrNull { it.id == pendingGame }
                ?: run {
                    cancelOpening()
                    return
                }
        if (MediaRegion.supported(game.system) && regionCheckedGame != game.id) {
            val forced = store.regionOverride(game.id)?.takeIf { it in MediaRegion.choices(game.system) }
            val saved = if (game.system in CdLoading.systems) store.detectedDiscRegion(game) else null
            if (forced != null || saved != null) {
                regionCheckedGame = game.id
                pendingRegion = forced ?: saved
                regionDetail = if (forced != null) "Manual override: ${forced.title}" else "Cached disc region: ${saved?.title}"
            } else {
                work({
                    val detected = MediaRegion.inspect(game.system, File(filesDir, "games/${game.id}"),
                        File(filesDir, "games/${game.file}")) { file, offset, bytes -> RemoteMedia.readFully(this, file, offset, bytes) }
                    if (game.system in CdLoading.systems) detected.region()?.let { store.rememberDetectedDiscRegion(game, it) }
                    detected
                }, label = "Reading disc header…", mediaName = game.sourceName.ifBlank { game.name }) { detected ->
                    regionCheckedGame = game.id
                    pendingRegion = detected.region() ?: store.mediaRegion(game.id)?.takeIf { it in MediaRegion.choices(game.system) }
                    regionDetail = detected.detail()
                    PlayDiagnostics.event("media.region", "game=${game.id} detected=${detected.region()} selected=$pendingRegion detail=$regionDetail")
                    launchPending()
                }
                return
            }
        }
        if (MediaRegion.requiresChoice(game.system) && pendingRegion == null) {
            val regions = MediaRegion.choices(game.system)
            AlertDialog.Builder(this)
                .setTitle("Region not detected: ${game.name}")
                .setItems(regions.map { it.title }.toTypedArray()) { _, n ->
                    pendingRegion = regions[n]
                    store.mediaRegion(game.id,regions[n])
                    launchPending()
                }
                .setNegativeButton("Cancel") { _, _ -> cancelOpening() }
                .setOnCancelListener { cancelOpening() }.show()
            return
        }
        coreId = MediaRegion.core(coreId,pendingRegion)
        val core = CoreCatalog.get(coreId)
        if (core.system() != game.system) {
            cancelOpening()
            message("Wrong core", "Choose a core for ${game.system.title}.")
            return
        }
        if (!core.bundled() && (store.corePath(coreId)?.let { File(it).isFile } != true)) {
            AlertDialog.Builder(this)
                .setTitle("Core required")
                .setMessage(
                    "Select a compatible Android arm64 Libretro ${core.title()} core. It will run inside InfiniPlay."
                )
                .setPositiveButton("Browse") { _, _ ->
                    picking = "core"
                    browse()
                }
                .setNegativeButton("Cancel") { _, _ -> cancelOpening() }
                .setOnCancelListener { cancelOpening() }
                .show()
            return
        }
        if (
            core.id() == "citra" &&
                getSystemService(ActivityManager::class.java)
                    .deviceConfigurationInfo
                    .reqGlEsVersion < 0x00030002
        ) {
            cancelOpening()
            message(
                "OpenGL ES 3.2 required",
                "This bundled 3DS core requires an OpenGL ES 3.2 device.",
            )
            return
        }
        PlayDiagnostics.snapshot("launch",mapOf("game" to game.id,"name" to game.name,"system" to game.system.name,"core" to coreId,"region" to (pendingRegion?.name ?: ""),"region_detail" to regionDetail,"entry" to game.file,"directory" to game.id))
        PlayDiagnostics.event("launch.request","game=${game.name} system=${game.system} core=$coreId entry=${game.file}")
        val firmwareDirectory = File(filesDir, "firmware/$coreId")
        val missing = Firmware.missing(coreId, firmwareDirectory, pendingRegion)
        if (missing.isNotEmpty()) {
            PlayDiagnostics.event("firmware.missing","core=$coreId missing=${missing.map {it.name()}}")
            val next = missing.first()
            val installed = File(firmwareDirectory, next.name())
            val mismatch = runCatching { Firmware.segaCdRegionMismatch(next, installed) }.getOrNull()
            if (mismatch != null) PlayDiagnostics.event("firmware.region_mismatch", "core=$coreId $mismatch")
            firmwareName = next.name()
            AlertDialog.Builder(this)
                .setTitle("${next.name()} required")
                .setMessage(
                    (pendingRegion?.let { "Media region: ${it.title}.\n\n" } ?: "") +
                    (mismatch?.let { "$it\n\n" } ?: "${next.description()} is missing or invalid. ") +
                    (if(next.entries().isNotEmpty()) "Required archive members: ${next.entries().joinToString()}.\n\n" else "") +
                    "Select your matching firmware file to continue launching ${game.name}."
                )
                .setPositiveButton("Browse") { _, _ ->
                    picking = "firmware"
                    browse()
                }
                .setNegativeButton("Cancel") { _, _ -> cancelOpening() }
                .setOnCancelListener { cancelOpening() }
                .show()
            return
        }
        work({ CoreAssets.prepare(this, coreId) }, label = "Preparing ${core.title()}…",mediaName=game.sourceName.ifBlank {game.name}) {
            progress.handOff()
            loadingLabel = "Starting ${game.name}…"
            loadingCompleted=null;loadingTotal=null
            refreshLibrary()
            store.coreAttempt(game.source, coreId)
            PlayDiagnostics.event("launch.dispatch","game=${game.id} core=$coreId")
            val session=SessionStartup.request(this,game.id,coreId,pendingRegion?.name,launchTrace)
            sessionRequest=session
            val compatibility = SessionStartup.preferCompatibility(this)
            if (compatibility) PlayDiagnostics.event("launch.compatibility.reuse", "game=${game.id}")
            startActivityForResult(SessionStartup.intent(this,session,compatibility), if (compatibility) 44 else 43)
            pendingGame = null
        }
    }

    private fun <T> work(action: () -> T, label: String = "Loading…", mediaName:String?=null, cancellation:WorkCancellation?=null, onAbandoned:((T)->Unit)?=null, onFailure:((Exception)->Boolean)?=null, done: (T) -> Unit) {
        PlayDiagnostics.event("operation.begin",label)
        val cancelAction:(()->Unit)?=cancellation?.let {task -> {
            if(task.request()) {loadingLabel="Canceling…";loadingCompleted=null;loadingTotal=null;refreshLibrary()}
        }}
        cancelWork=cancelAction;currentCancellation=cancellation
        progress.beginWork()
        loadingLabel = label
        loadingMediaName=mediaName
        loadingCompleted=null;loadingTotal=null
        refreshLibrary()
        worker.execute {
            val result = runCatching {if(cancellation==null)action() else cancellation.run(action)}.onFailure {PlayDiagnostics.failure("worker.failed label=$label",it)}
            runOnUiThread {
                if(isDestroyed)result.getOrNull()?.let {value ->runCatching {onAbandoned?.invoke(value)}.onFailure {PlayDiagnostics.failure("operation.abandoned.cleanup",it)}}
                else {
                    try {
                        result.getOrThrow().let(done)
                    } catch (error: Exception) {
                        if(cancellation?.cancelled==true && error !is FavoriteMedia.CleanupFailure) {
                            pendingGame=null;restorePendingLaunch=false;progress.release()
                            PlayDiagnostics.event("operation.cancelled",label)
                            clearOpeningListings()
                            launchTrace = null
                            Toast.makeText(this,"Operation canceled",Toast.LENGTH_SHORT).show()
                        } else if(onFailure?.invoke(error)!=true) {
                        pendingGame = null
                        restorePendingLaunch = false
                        progress.release()
                        PlayDiagnostics.failure("operation.failed",error)
                        message("Unable to import", error.message ?: error.javaClass.simpleName)
                        }
                    } finally {
                        PlayDiagnostics.event("operation.end",label)
                        progress.finishWork()
                        if(currentCancellation===cancellation) {cancelWork=null;currentCancellation=null}
                        resumePendingLaunch()
                        refreshLibrary()
                        drainIncoming()
                    }
                }
            }
        }
    }

    private fun cancelOpening() {
        clearOpeningListings()
        launchTrace = null
        restorePendingLaunch = false
        pendingGame = null
        regionCheckedGame = null
        pendingRegion = null
        progress.release()
        refreshLibrary()
        drainIncoming()
    }

    private fun resumePendingLaunch() {
        if (resumed && restorePendingLaunch && !progress.loading()) launchPending()
    }

    private fun drainIncoming() {
        if (resumed && !busy && queuedIncoming != null) {
            val next = queuedIncoming
            queuedIncoming = null
            handleIncoming(next)
        }
    }

    private fun message(title: String, text: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton("Done", null)
            .apply { if(org.infiniforge.bug.InfiniBug.enabled(this@PlayActivity))setNeutralButton("Offload debug information") {_,_->PlayDiagnostics.share(this@PlayActivity)} }
            .show()
    }

    override fun onStart() {
        super.onStart()
        router.start()
        refreshLibrary()
        if (::browser.isInitialized) browser.refresh()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (progress.handingOff()) progress.release()
        resumePendingLaunch()
        refreshLibrary()
        drainIncoming()
    }

    override fun onPause() {
        resumed = false
        loadingOverlay.hide()
        super.onPause()
    }

    override fun onStop() {
        loadingOverlay.hide()
        router.stop()
        super.onStop()
    }

    override fun onDestroy() {
        clearOpeningListings()
        FavoriteTransfers.unobserve(favoriteObserver)
        loadingOverlay.hide()
        currentCancellation?.request()
        // Queued Favorite actions must enter their finally blocks to release owned media.
        worker.shutdown()
        super.onDestroy()
    }

    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        refreshLibrary()
    }

    override fun dispatchKeyEvent(event: KeyEvent) =
        if (router.key(event)) true else super.dispatchKeyEvent(event)

    override fun onGenericMotionEvent(event: MotionEvent) =
        if (router.motion(event)) true else super.onGenericMotionEvent(event)

    override fun onSaveInstanceState(out: Bundle) {
        out.putString("page", page)
        out.putString("system", system.name)
        out.putString("core", coreId)
        out.putString("pending", pendingGame)
        out.putString("picking", picking)
        out.putString("firmware", firmwareName)
        launchTrace?.write(out)
        super.onSaveInstanceState(out)
    }
}
