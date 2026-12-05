package de.fojadrachi.onyx.player

import de.fojadrachi.onyx.innertube.AudioStream
import de.fojadrachi.onyx.innertube.InnerTube
import java.util.concurrent.ConcurrentHashMap

/** Merkt sich Stream-Adressen bis kurz vor ihrem Ablauf. */
class StreamCache(private val innerTube: InnerTube, private val now: () -> Long = { System.currentTimeMillis() / 1000 }) {
    private val cache = ConcurrentHashMap<String, AudioStream>()

    suspend fun get(id: String): AudioStream {
        cache[id]?.let { s -> if (s.expiresAt == 0L || s.expiresAt - now() > 120) return s }
        return innerTube.stream(id).also { cache[id] = it }
    }

    fun invalidate(id: String) {
        cache.remove(id)
    }
}
