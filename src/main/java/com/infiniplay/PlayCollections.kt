package com.infiniplay

import android.content.Context
import android.net.Uri
import com.infiniplay.core.Console
import io.github.gretchycat.infiniselect.FileShortcut
import io.github.gretchycat.infiniselect.ShortcutCollections
import java.io.File

/** Shared links reference original sources; imported cores/saves remain private. */
class PlayCollections(private val context: Context) {
    private fun profile(system: Console): String = if (system == Console.THREEDO) "3DO" else system.name.lowercase(java.util.Locale.ROOT)
    private val storage = ShortcutCollections(context, "infiniplay")

    private fun sourceName(game: PlayStore.Game): String = game.sourceName.ifBlank {
        // Legacy imports stored the prepared member name, which is not the
        // archive's filename. Ask the storage owner for the actual source name.
        runCatching {
            io.github.gretchycat.infiniselect.InfiniSelect.requireSource(context, game.source).displayName
        }.getOrNull() ?: game.name
    }

    fun directory(kind: String, system: Console? = null): Uri {
        require(kind in listOf("recents", "favorites"))
        return storage.directory(kind, system?.let(::profile))
    }

    /** Preserve the old private library as recent links during the first shared-library setup. */
    fun initialize(games: List<PlayStore.Game>) {
        for (kind in listOf("recents", "favorites")) storage.migrateProfile(kind,"threedo","3DO")
        val marker =
            File(context.filesDir, "collections-v2-" + if (storage.relayed) "relay" else "private")
        if (marker.exists()) return
        directory("recents")
        directory("favorites")
        games
            .filter { it.source.isNotBlank() }
            .forEach { game ->
                storage.put(
                    "recents",
                    profile(game.system),
                    FileShortcut(game.source, sourceName(game), system = (PlayStore(context).successfulSystem(game.source) ?: game.system).name),
                )
                directory("favorites", game.system)
            }
        marker.writeText("1")
    }

    fun link(kind: String, game: PlayStore.Game): Uri =
        storage.put(
            kind,
            profile(game.system),
            FileShortcut(game.source, sourceName(game), system = (PlayStore(context).successfulSystem(game.source) ?: game.system).name),
            touch = kind == "recents",
        )

    fun favorite(link: FileShortcut, system: Console, add: Boolean) {
        val profile = profile(system)
        if (add) storage.put("favorites", profile, link.copy(system = system.name))
        else storage.remove("favorites", profile, link)
    }

    fun removeRecent(link:FileShortcut, system:Console) {
        storage.remove("recents",profile(system),link)
    }

    /** Refresh system metadata only after the core has rendered successfully. */
    fun successful(game: PlayStore.Game) {
        link("recents", game)
        val offline = PlayStore(context).offlineFavorite(game.source) ?: return
        storage.updateExisting("favorites", profile(offline.system),
            FileShortcut(offline.source, offline.name, offline.mime, game.system.name))
    }

    fun removeFavorite(game: PlayStore.Game) =
        favorite(
            FileShortcut(game.source, sourceName(game), system = (PlayStore(context).successfulSystem(game.source) ?: game.system).name),
            game.system,
            false,
        )
}
