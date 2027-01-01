package com.infiniplay

import android.content.Context
import android.content.pm.ActivityInfo
import com.infiniplay.core.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import org.json.*

/** Fresh atomic file reads keep launcher and emulator process settings consistent. */
class PlayStore(private val context: Context) {
    companion object {private val gamesLock=Any(); internal val favoriteLock=Any()}
    data class Game(
        val id: String,
        val name: String,
        val system: Console,
        val file: String,
        val source: String,
        val sourceName: String = "",
    )

    private fun read(name: String) =
        runCatching {
                JSONObject(File(context.filesDir, name).takeIf { it.isFile }?.readText() ?: "{}")
            }
            .getOrElse { JSONObject() }

    private fun write(name: String, json: JSONObject) {
        val target = File(context.filesDir, name)
        target.parentFile!!.mkdirs()
        val temp = File(target.parentFile, target.name + ".next")
        temp.writeText(json.toString())
        Files.move(temp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    private fun update(name: String, edit: (JSONObject) -> Unit) {
        val json = read(name)
        edit(json)
        write(name, json)
    }

    fun chip8Speed(gameId: String, coreId: String): Int? =
        read("settings.json").optInt("chip8Speed.$gameId.$coreId",0).takeIf { it in Chip8Speed.MIN..Chip8Speed.MAX }

    fun chip8Speed(gameId: String, coreId: String, ips: Int?) = update("settings.json") {
        val key="chip8Speed.$gameId.$coreId"
        if(ips==null) it.remove(key) else it.put(key,Chip8Speed.clamp(ips))
    }
    fun chip8AutoEnabled(romHash: String, coreId: String) =
        read("settings.json").optBoolean("chip8Auto.$romHash.$coreId", true)

    fun chip8AutoEnabled(romHash: String, coreId: String, enabled: Boolean) = update("settings.json") {
        it.put("chip8Auto.$romHash.$coreId", enabled)
    }

    fun chip8ManualSpeed(romHash: String, coreId: String): Int? =
        read("settings.json").optInt("chip8Manual.$romHash.$coreId", 0)
            .takeIf { it in Chip8Speed.MIN..Chip8Speed.MAX }

    fun chip8ManualSpeed(romHash: String, coreId: String, ips: Int) = update("settings.json") {
        it.put("chip8Manual.$romHash.$coreId", Chip8Speed.clamp(ips))
    }

    fun chip8AutomaticSpeed(romHash: String, coreId: String): Int? =
        read("settings.json").optInt("chip8Automatic.$romHash.$coreId", 0)
            .takeIf { it in Chip8Speed.MIN..Chip8Speed.MAX }

    fun chip8AutomaticSpeed(romHash: String, coreId: String, ips: Int) = update("settings.json") {
        it.put("chip8Automatic.$romHash.$coreId", Chip8Speed.clamp(ips))
    }

    fun showFrameRate() = read("settings.json").optBoolean("showFrameRate", false)
    fun showFrameRate(value: Boolean) = update("settings.json") { it.put("showFrameRate", value) }

    fun virtualBoyDisplay() =
        read("settings.json").optString("virtualBoyDisplay", "red & cyan").takeIf {
            it in listOf("disabled", "red & cyan", "red & blue")
        } ?: "red & cyan"

    fun virtualBoyDisplay(value: String) {
        update("settings.json") { it.put("virtualBoyDisplay", value) }
    }

    fun n64Deinterlace(gameId: String) =
        read("settings.json").optBoolean("n64Deinterlace.$gameId", false)

    fun n64Deinterlace(gameId: String, enabled: Boolean) {
        update("settings.json") { it.put("n64Deinterlace.$gameId", enabled) }
    }

    fun pceCdTrimBottom(gameId: String) =
        read("settings.json").optBoolean("pceCdTrimBottom.$gameId", true)

    fun pceCdTrimBottom(gameId: String, enabled: Boolean) {
        update("settings.json") { it.put("pceCdTrimBottom.$gameId", enabled) }
    }

    fun orientation() =
        read("settings.json").optInt("orientation", ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR)

    fun orientation(value: Int) {
        update("settings.json") { it.put("orientation", value) }
    }

    fun touchController(): TouchController.Settings {
        val data = read("touch-controller.json")
        val fallback = TouchController.Settings.defaults()
        val mode = TouchController.Mode.values().firstOrNull { it.name == data.optString("mode") }
        val curve = TouchController.Curve.values().firstOrNull { it.name == data.optString("curve") }
        return TouchController.Settings(
            mode ?: fallback.mode(),
            data.optBoolean("analogSimulation", fallback.analogSimulation()),
            data.optInt("deadZone", fallback.deadZone()),
            data.optInt("sensitivity", fallback.sensitivity()),
            curve ?: fallback.curve(),
        )
    }

    fun touchController(settings: TouchController.Settings) {
        write("touch-controller.json", JSONObject()
            .put("mode", settings.mode().name)
            .put("analogSimulation", settings.analogSimulation())
            .put("deadZone", settings.deadZone())
            .put("sensitivity", settings.sensitivity())
            .put("curve", settings.curve().name))
    }

    fun touchButtonStates(gameId: String): Map<String, TouchController.ButtonState> {
        val saved = read("touch-buttons.json").optJSONObject(gameId) ?: return emptyMap()
        return saved.keys().asSequence().mapNotNull { id ->
            val button = saved.optJSONObject(id) ?: return@mapNotNull null
            id to TouchController.ButtonState(false, button.optBoolean("latched"), button.optInt("rate"))
        }.toMap()
    }

    fun touchButtonState(gameId: String, controlId: String, state: TouchController.ButtonState) {
        update("touch-buttons.json") { root ->
            val saved = root.optJSONObject(gameId) ?: JSONObject().also { root.put(gameId, it) }
            if (!state.latched() && state.rate() == 0) saved.remove(controlId)
            else saved.put(controlId, JSONObject().put("latched", state.latched()).put("rate", state.rate()))
        }
    }

    fun hasDirectionOverride(system: Console, control: String, game: String) =
        read("directional-controls.json").has("game:$game:${system.name}:$control")

    fun direction(system: Console, control: String, game: String? = null): DirectionalGate.Config {
        val root = read("directional-controls.json")
        val key = "${system.name}:$control"
        val value = game?.let { root.optJSONObject("game:$it:$key") } ?: root.optJSONObject(key)
        return runCatching {
            val v = value ?: return DirectionalGate.Config.standard(false)
            val w = v.getJSONArray("widths")
            DirectionalGate.Config(v.getBoolean("fourWay"), v.getDouble("offset"),
                DoubleArray(8) { w.getDouble(it) }, v.getDouble("deadZone"),
                v.getDouble("hysteresis"), v.getBoolean("symmetry"))
        }.getOrElse { DirectionalGate.Config.standard(false) }
    }

    fun direction(system: Console, control: String, game: String?, config: DirectionalGate.Config?) {
        val key = (game?.let { "game:$it:" } ?: "") + "${system.name}:$control"
        update("directional-controls.json") {
            if (config == null) it.remove(key) else it.put(key, JSONObject()
                .put("fourWay", config.fourWay()).put("offset", config.offset())
                .put("widths", JSONArray(config.widths().toList())).put("deadZone", config.deadZone())
                .put("hysteresis", config.hysteresis()).put("symmetry", config.symmetry()))
        }
    }

    fun layouts(
        system: Console, portrait: Boolean, defaults: List<PadLayout.Control>,
    ): List<PadLayout.Control> {
        return runCatching {
                val data = read("controls/${system.name}.$portrait.json")
                defaults.map { c ->
                    data.optJSONObject(c.id())?.let {
                        c.move(it.getDouble("x"), it.getDouble("y")).withSize(it.getDouble("size"))
                    } ?: c
                }
            }
            .getOrDefault(defaults)
    }

    fun saveLayout(
        system: Console, portrait: Boolean, controls: List<PadLayout.Control>,
        defaults: List<PadLayout.Control>,
    ) {
        val baseline = defaults.associateBy { it.id() }
        val data = JSONObject()
        controls.filter { it != baseline[it.id()] }.forEach {
            data.put(it.id(), JSONObject().put("x", it.x()).put("y", it.y()).put("size", it.size()))
        }
        write("controls/${system.name}.$portrait.json", data)
    }

    fun gap(system: Console) =
        read("settings.json").optDouble("gap.${system.name}", system.defaultGap).takeIf {
            it.isFinite() && it in 0.0..300.0
        } ?: system.defaultGap

    fun gap(system: Console, value: Double) {
        require(value.isFinite() && value in 0.0..300.0)
        update("settings.json") { it.put("gap.${system.name}", value) }
    }

    data class OfflineFavorite(val source:String,val name:String,val mime:String,val system:Console,
        val contentHash:String="", val mediaSession:String="", val originalName:String="", val originalMime:String="")
    fun originalSource(source:String):String {
        read("source-aliases.json").optString(source).takeIf {it.isNotBlank()}?.let {return it}
        val saved=read("offline-favorites.json")
        return saved.keys().asSequence().firstOrNull { saved.optJSONObject(it)?.optString("source")==source } ?: source
    }
    fun offlineFavorite(source:String):OfflineFavorite? = runCatching {
        val value=read("offline-favorites.json").getJSONObject(originalSource(source))
        OfflineFavorite(value.getString("source"),value.getString("name"),value.getString("mime"),Console.valueOf(value.getString("system")),
            value.optString("contentHash"),value.optString("mediaSession"),value.optString("originalName"),value.optString("originalMime"))
    }.getOrNull()
    fun offlineFavorite(original:String,value:OfflineFavorite) {
        val canonical=originalSource(original)
        update("source-aliases.json") {it.put(value.source,canonical)}
        update("offline-favorites.json") {it.put(canonical,JSONObject().put("source",value.source).put("name",value.name).put("mime",value.mime).put("system",value.system.name)
            .put("contentHash",value.contentHash).put("mediaSession",value.mediaSession)
            .put("originalName",value.originalName).put("originalMime",value.originalMime))}
    }

    fun matchingOfflineFavorite(hash:String):OfflineFavorite? {
        val records=read("offline-favorites.json")
        return records.keys().asSequence().mapNotNull { original ->
            offlineFavorite(original)?.takeIf { it.contentHash==hash }
        }.firstOrNull()
    }

    fun favoriteReferenced(source:String):Boolean {
        val records=read("offline-favorites.json")
        return records.keys().asSequence().any { records.optJSONObject(it)?.optString("source")==source }
    }

    /** A collection link is unique by local target and system, even when several sources share it. */
    fun removeOfflineFavorite(source:String, system:Console, release:(OfflineFavorite)->Unit={}):OfflineFavorite? {
        val favorite=offlineFavorite(source) ?: return null
        update("offline-favorites.json") { records ->
            val removed=records.keys().asSequence().filter { key ->
                records.optJSONObject(key)?.let { it.optString("source")==favorite.source &&
                    it.optString("system")==system.name }==true
            }.toSet()
            val retained=records.keys().asSequence().any { key ->
                key !in removed && records.optJSONObject(key)?.optString("source")==favorite.source
            }
            if(!retained)release(favorite)
            removed.forEach(records::remove)
        }
        return favorite.takeUnless { favoriteReferenced(it.source) }
    }

    fun itemCore(source: String, system: Console): String =
        read("item-cores.json").optString(originalSource(source)).takeIf { id ->
            CoreCatalog.ALL.any { it.id() == id && it.system() == system }
        } ?: read("successful-cores.json").optString(originalSource(source)).takeIf { id ->
            CoreCatalog.ALL.any { it.id() == id && it.system() == system }
        } ?: preferredCore(system)

    fun successfulSystem(source: String): Console? = read("successful-cores.json")
        .optString(originalSource(source)).let { id -> CoreCatalog.ALL.firstOrNull { it.id() == id }?.system() }

    fun coreAttempt(source: String, id: String) {
        CoreCatalog.get(id) // The actual core may be a region-compatible replacement.
        update("item-cores.json") { it.remove(originalSource(source)) }
    }

    fun coreSucceeded(source: String, system: Console, id: String) {
        require(CoreCatalog.get(id).system() == system)
        update("successful-cores.json") { it.put(originalSource(source), id) }
    }

    fun itemCore(source: String, system: Console, id: String) {
        require(CoreCatalog.get(id).system() == system)
        update("item-cores.json") { it.put(originalSource(source), id) }
    }

    fun preferredCore(system: Console): String =
        read("settings.json").optString("core.${system.name}").takeIf { id ->
            CoreCatalog.ALL.any { it.id() == id && it.system() == system }
        } ?: CoreCatalog.ALL.first { it.system() == system }.id()

    fun preferredCore(system: Console, id: String) {
        require(CoreCatalog.get(id).system() == system)
        update("settings.json") { it.put("core.${system.name}", id) }
    }

    fun mediaRegion(gameId: String): MediaRegion.Region? =
        runCatching { MediaRegion.Region.valueOf(read("settings.json").optString("mediaRegion.$gameId")) }.getOrNull()

    fun mediaRegion(gameId: String, region: MediaRegion.Region) {
        update("settings.json") { it.put("mediaRegion.$gameId", region.name) }
    }

    fun regionOverride(gameId: String): MediaRegion.Region? =
        runCatching { MediaRegion.Region.valueOf(read("settings.json").optString("regionOverride.$gameId")) }.getOrNull()

    fun regionOverride(gameId: String, region: MediaRegion.Region?) {
        update("settings.json") { json ->
            if(region==null) { json.remove("regionOverride.$gameId");json.remove("mediaRegion.$gameId") }
            else json.put("regionOverride.$gameId",region.name)
        }
    }

    fun segaCdVideoStandard(gameId: String): CoreSettings.SegaCdVideoStandard {
        val saved = read("settings.json").optString("segaCdVideoStandard.$gameId")
        return CoreSettings.SegaCdVideoStandard.values().firstOrNull { it.name == saved }
            ?: CoreSettings.SegaCdVideoStandard.AUTO
    }

    fun segaCdVideoStandard(gameId: String, standard: CoreSettings.SegaCdVideoStandard) {
        update("settings.json") { it.put("segaCdVideoStandard.$gameId", standard.name) }
    }

    fun corePath(id: String): String? =
        read("cores.json")
            .optString(id)
            .takeIf { it.isNotBlank() }
            ?.takeIf {
                runCatching {
                        val root = File(context.codeCacheDir, "cores").canonicalPath
                        File(it).canonicalPath.startsWith(root + "/")
                    }
                    .getOrDefault(false)
            }

    fun corePath(id: String, path: String) {
        update("cores.json") { it.put(id, path) }
    }

    fun controllerPort(descriptor: String, fallback: Int) =
        read("controllers.json").optInt(descriptor, fallback).coerceIn(0, 3)

    fun controllerPort(descriptor: String, port: Int, save: Boolean) {
        if (save) update("controllers.json") { it.put(descriptor, port.coerceIn(0, 3)) }
    }

    fun games(): List<Game> =
        runCatching {
                val data =
                    JSONArray(
                        File(context.filesDir, "games.json").takeIf { it.isFile }?.readText()
                            ?: "[]"
                    )
                (0 until data.length())
                    .map {
                        val g = data.getJSONObject(it)
                        Game(
                            g.getString("id"),
                            g.getString("name"),
                            MediaSystem.fromFilename(
                                g.getString("file"),
                                Console.valueOf(g.getString("system")),
                            ),
                            g.getString("file"),
                            g.optString("source"),
                            g.optString("sourceName"),
                        )
                    }
                    .filter {
                        it.id.matches(Regex("[a-f0-9-]{36}")) &&
                            it.file.startsWith(it.id + "/") &&
                            runCatching { MediaManifest.path(it.file) == it.file }
                                .getOrDefault(false) &&
                            File(context.filesDir, "games/${it.file}").isFile
                    }
            }
            .getOrDefault(emptyList())

    fun findGame(source:String,system:Console?=null):Game? {
        val aliases=linkedMapOf<String,String>()
        val offline=read("offline-favorites.json")
        offline.keys().forEach {original -> offline.optJSONObject(original)?.optString("source")?.takeIf {it.isNotBlank()}?.let {aliases[it]=original}}
        val saved=read("source-aliases.json")
        saved.keys().forEach {alias -> saved.optString(alias).takeIf {it.isNotBlank()}?.let {aliases[alias]=it}}
        val canonical=aliases[source] ?: source
        return games().firstOrNull {(system==null || it.system==system) && (aliases[it.source] ?: it.source)==canonical}
    }

    internal fun preparedDisc(game: Game, source: String): Game? {
        val record = read("games/${game.id}/.prepared-sources.json").optJSONObject(source) ?: return null
        val file = record.optString("file")
        if (!file.startsWith("${game.id}/") || runCatching { MediaManifest.path(file) }.getOrNull() != file ||
            !File(context.filesDir, "games/$file").isFile) return null
        return game.copy(file = file, source = source, sourceName = record.optString("name"))
    }

    internal fun rememberPreparedDisc(game: Game) = synchronized(gamesLock) {
        update("games/${game.id}/.prepared-sources.json") { entries ->
            entries.put(game.source, JSONObject().put("file", game.file).put("name", game.sourceName))
        }
    }

    internal fun detectedDiscRegion(game: Game): MediaRegion.Region? {
        val record = read("detected-disc-regions.json").optJSONObject(game.id) ?: return null
        return record.takeIf { it.optString("file") == game.file }
            ?.let { runCatching { MediaRegion.Region.valueOf(it.optString("region")) }.getOrNull() }
    }

    internal fun rememberDetectedDiscRegion(game: Game, region: MediaRegion.Region) {
        update("detected-disc-regions.json") {
            it.put(game.id, JSONObject().put("file", game.file).put("region", region.name))
        }
    }

    fun addGame(game: Game) = synchronized(gamesLock) {writeGames(games().filter {it.id!=game.id}+game)}

    fun restoreGame(expected:Game,previous:Game?)=synchronized(gamesLock) {
        val current=games()
        if(current.firstOrNull {it.id==expected.id}?.file?.let {it!=expected.file}!=true)
            writeGames(current.filter {it.id!=expected.id}+listOfNotNull(previous))
    }

    private fun writeGames(games:List<Game>) {
        val data = JSONArray()
        games.forEach {
            data.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("system", it.system.name)
                    .put("file", it.file)
                    .put("source", it.source)
                    .put("sourceName", it.sourceName)
            )
        }
        val tmp = File(context.filesDir, "games.next")
        tmp.writeText(data.toString())
        Files.move(
            tmp.toPath(),
            File(context.filesDir, "games.json").toPath(),
            ATOMIC_MOVE,
            REPLACE_EXISTING,
        )
    }
}
