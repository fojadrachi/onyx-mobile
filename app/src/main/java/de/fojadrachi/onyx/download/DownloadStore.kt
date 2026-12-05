package de.fojadrachi.onyx.download

import de.fojadrachi.onyx.innertube.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Ein offline gespeicherter Song. */
data class Downloaded(
    val song: Song,
    val fileName: String,
    val size: Long,
    val addedAt: Long,
)

/**
 * Heruntergeladene Songs wie in Onyx Desktop: Audio als `downloads/<id>.<ext>`, Cover als
 * `downloads/<id>.jpg`, Liste in `downloads/index.json`.
 */
class DownloadStore(val dir: File) {
    private val index = File(dir, "index.json")
    private val lock = Any()
    private val _items = MutableStateFlow(load())
    val items: StateFlow<Map<String, Downloaded>> = _items.asStateFlow()

    init {
        dir.mkdirs()
    }

    /** Datei des Songs, falls vollständig heruntergeladen. */
    fun file(id: String): File? = _items.value[id]?.let { File(dir, it.fileName) }?.takeIf { it.isFile && it.length() > 0 }

    fun cover(id: String): File? = File(dir, "$id.jpg").takeIf { it.isFile }

    fun has(id: String) = file(id) != null

    fun add(entry: Downloaded) = synchronized(lock) {
        _items.value = _items.value + (entry.song.id to entry)
        save()
    }

    fun remove(id: String) = synchronized(lock) {
        _items.value[id]?.let { File(dir, it.fileName).delete() }
        File(dir, "$id.jpg").delete()
        File(dir, "$id.part").delete()
        _items.value = _items.value - id
        save()
    }

    fun totalBytes(): Long = _items.value.values.sumOf { it.size }

    private fun save() {
        val arr = JSONArray()
        for (d in _items.value.values.sortedBy { it.addedAt }) {
            arr.put(
                JSONObject()
                    .put("id", d.song.id).put("title", d.song.title).put("artist", d.song.artist)
                    .put("thumb", d.song.thumbnail ?: "").put("dur", d.song.duration)
                    .put("album", d.song.album ?: "").put("albumId", d.song.albumId ?: "")
                    .put("artistId", d.song.artistId ?: "")
                    .put("file", d.fileName).put("size", d.size).put("added", d.addedAt)
            )
        }
        val tmp = File(dir, "index.json.tmp")
        tmp.writeText(JSONObject().put("songs", arr).toString())
        tmp.renameTo(index)
    }

    private fun load(): Map<String, Downloaded> {
        if (!index.isFile) return emptyMap()
        val arr = runCatching { JSONObject(index.readText()).optJSONArray("songs") }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, Downloaded>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").ifEmpty { continue }
            val song = Song(
                id = id,
                title = o.optString("title"),
                artist = o.optString("artist"),
                thumbnail = o.optString("thumb").ifEmpty { null },
                duration = o.optInt("dur"),
                album = o.optString("album").ifEmpty { null },
                albumId = o.optString("albumId").ifEmpty { null },
                artistId = o.optString("artistId").ifEmpty { null },
            )
            out[id] = Downloaded(song, o.optString("file"), o.optLong("size"), o.optLong("added"))
        }
        return out
    }
}
