package de.fojadrachi.onyx.player

import de.fojadrachi.onyx.innertube.AudioStream
import de.fojadrachi.onyx.innertube.InnerTube
import java.util.concurrent.ConcurrentHashMap

/**
 * Merkt sich Stream-Adressen bis kurz vor ihrem Ablauf. Lehnt googlevideo eine Adresse beim Abspielen ab
 * (403), wird der Client für diesen Song gesperrt und beim nächsten Holen der nächste genommen.
 */
class StreamCache(private val innerTube: InnerTube, private val now: () -> Long = { System.currentTimeMillis() / 1000 }) {
    private val cache = ConcurrentHashMap<String, AudioStream>()
    private val rejected = ConcurrentHashMap<String, Set<String>>()

    suspend fun get(id: String): AudioStream {
        cache[id]?.let { s -> if (s.expiresAt == 0L || s.expiresAt - now() > 120) return s }
        return innerTube.stream(id, rejected[id].orEmpty()).also { cache[id] = it }
    }

    /** Adresse verwerfen; [rejectedByServer] = googlevideo hat sie abgelehnt (403/410). */
    fun invalidate(id: String, rejectedByServer: Boolean = false) {
        val old = cache.remove(id)
        if (rejectedByServer && old != null && old.client.isNotEmpty()) {
            rejected.merge(id, setOf(old.client)) { a, b -> a + b }
        }
    }
}
