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
    companion object {private val gamesLock=Any()}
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

    fun orientation() =
        read("settings.json").optInt("orientation", ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR)

    fun orientation(value: Int) {
        update("settings.json") { it.put("orientation", value) }
    }

    fun layouts(system: Console, portrait: Boolean): List<PadLayout.Control> {
        val defaults = PadLayout.defaults(system, portrait)
        return runCatching {
                val data = read("controls/${system.name}.$portrait.json")
                defaults.map { c ->
                    data.optJSONObject(c.id())?.let {
                        c.move(it.getDouble("x"), it.getDouble("y")).resize(it.getDouble("size"))
                    } ?: c
                }
            }
            .getOrDefault(defaults)
    }

    fun saveLayout(system: Console, portrait: Boolean, controls: List<PadLayout.Control>) {
        val data = JSONObject()
        controls.forEach {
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

    data class OfflineFavorite(val source:String,val name:String,val mime:String,val system:Console)
    fun originalSource(source:String):String {
        read("source-aliases.json").optString(source).takeIf {it.isNotBlank()}?.let {return it}
        val saved=read("offline-favorites.json")
        return saved.keys().asSequence().firstOrNull { saved.optJSONObject(it)?.optString("source")==source } ?: source
    }
    fun offlineFavorite(source:String):OfflineFavorite? = runCatching {
        val value=read("offline-favorites.json").getJSONObject(originalSource(source))
        OfflineFavorite(value.getString("source"),value.getString("name"),value.getString("mime"),Console.valueOf(value.getString("system")))
    }.getOrNull()
    fun offlineFavorite(original:String,value:OfflineFavorite) {
        val canonical=originalSource(original)
        update("source-aliases.json") {it.put(value.source,canonical)}
        update("offline-favorites.json") {it.put(canonical,JSONObject().put("source",value.source).put("name",value.name).put("mime",value.mime).put("system",value.system.name))}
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
