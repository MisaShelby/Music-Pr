package fr.offlinetune.library

import fr.offlinetune.core.net.LenientJson
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File

/** Favourite songs: uri → when it was added (ms). Saved in `favorites.json` at each change. Thread-safe. */
class FavoritesStore(private val file: File) {
    private val map: MutableMap<String, Long> = runCatching {
        LenientJson.decodeFromString(MapSerializer(String.serializer(), Long.serializer()), file.readText()).toMutableMap()
    }.getOrDefault(mutableMapOf())

    val all: Map<String, Long> @Synchronized get() = map.toMap()

    @Synchronized fun isFavorite(uri: String) = uri in map

    /** Adds or removes [uri]; returns whether it is a favourite now. */
    @Synchronized fun toggle(uri: String, now: Long = System.currentTimeMillis()): Boolean {
        val added = if (uri in map) { map.remove(uri); false } else { map[uri] = now; true }
        runCatching { file.writeText(LenientJson.encodeToString(MapSerializer(String.serializer(), Long.serializer()), map)) }
        return added
    }
}
