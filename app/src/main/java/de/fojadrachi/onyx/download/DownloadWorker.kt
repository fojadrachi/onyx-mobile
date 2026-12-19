package de.fojadrachi.onyx.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import de.fojadrachi.onyx.OnyxApplication
import de.fojadrachi.onyx.innertube.AudioStream
import de.fojadrachi.onyx.innertube.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile

/** Lädt einen Song herunter: Audio in Stücken (HTTP Range), danach das Cover. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as OnyxApplication
        val song = songFrom(inputData) ?: return Result.failure()
        val store = app.downloads.store
        if (store.has(song.id)) return Result.success()
        return try {
            val part = File(store.dir, "${song.id}.part")
            // Lehnt googlevideo die Adresse ab (403), den nächsten Player-Client nehmen
            var skip = emptySet<String>()
            var got: Pair<AudioStream, Long>? = null
            while (got == null) {
                val stream = app.innerTube.stream(song.id, skip)
                try {
                    got = stream to withContext(Dispatchers.IO) { fetch(app, stream.url, stream.userAgent, stream.contentLength, part) }
                } catch (e: Rejected) {
                    if (stream.client.isEmpty() || stream.client in skip) throw e
                    skip = skip + stream.client
                }
            }
            val (stream, size) = got
            val target = File(store.dir, "${song.id}.${stream.extension}")
            if (!part.renameTo(target)) error("Datei konnte nicht gespeichert werden")
            withContext(Dispatchers.IO) { fetchCover(app, song) }
            val withDuration = if (song.duration > 0) song else song.copy(duration = stream.durationSec)
            store.add(Downloaded(withDuration, target.name, size, System.currentTimeMillis()))
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            File(store.dir, "${song.id}.part").delete()
            throw e
        } catch (e: Exception) {
            when (val kind = classify(e)) {
                // Kein Netz: später nochmal (WorkManager wartet auf Verbindung), kein Fehler fürs Log
                Failure.Offline -> Result.retry()
                // Altersgrenze, Premium, Anmeldung: wird auch beim nächsten Versuch nicht gehen
                is Failure.Permanent -> {
                    de.fojadrachi.onyx.diag.Diag.line("Download ${song.id} nicht möglich: ${e.message}")
                    Result.failure(workDataOf(KEY_ERROR to kind.text))
                }
                Failure.Other -> {
                    de.fojadrachi.onyx.diag.Diag.line("Download ${song.id} fehlgeschlagen (Versuch $runAttemptCount): ${e.javaClass.simpleName}: ${e.message}")
                    if (runAttemptCount < 2) Result.retry()
                    else Result.failure(workDataOf(KEY_ERROR to (e.message ?: e.javaClass.simpleName)))
                }
            }
        }
    }

    private suspend fun fetch(app: OnyxApplication, url: String, ua: String, knownLength: Long, out: File): Long {
        var total = knownLength
        var done = 0L
        RandomAccessFile(out, "rw").use { raf ->
            raf.setLength(0)
            while (total < 0 || done < total) {
                currentCoroutineContext().ensureActive()
                val end = done + CHUNK - 1
                val req = Request.Builder().url(url).header("User-Agent", ua).header("Range", "bytes=$done-$end").build()
                app.http.newCall(req).execute().use { res ->
                    if (res.code == 403 || res.code == 410) throw Rejected(res.code)
                    if (res.code != 206 && res.code != 200) error("Download fehlgeschlagen (HTTP ${res.code})")
                    if (total < 0) {
                        total = res.header("Content-Range")?.substringAfter("/")?.toLongOrNull()
                            ?: res.body?.contentLength()?.takeIf { res.code == 200 } ?: -1
                    }
                    val body = res.body ?: error("Leere Antwort")
                    val buf = ByteArray(64 * 1024)
                    body.byteStream().use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            raf.write(buf, 0, n)
                            done += n
                        }
                    }
                    if (res.code == 200) total = done
                }
                if (total > 0) setProgress(workDataOf(KEY_PROGRESS to (done * 100 / total).toInt()))
            }
        }
        return done
    }

    private fun fetchCover(app: OnyxApplication, song: Song) {
        val url = song.thumbnail ?: return
        runCatching {
            app.http.newCall(Request.Builder().url(url).build()).execute().use { res ->
                if (res.isSuccessful) res.body?.bytes()?.let { File(app.downloads.store.dir, "${song.id}.jpg").writeBytes(it) }
            }
        }
    }

    sealed interface Failure {
        data object Offline : Failure
        data class Permanent(val text: String) : Failure
        data object Other : Failure
    }

    companion object {
        /** Fehler einordnen: kein Netz, dauerhaft (nicht nochmal versuchen) oder sonstiger. */
        fun classify(e: Throwable): Failure {
            if (e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException) return Failure.Offline
            val msg = e.message.orEmpty()
            val low = msg.lowercase()
            return when {
                "unable to resolve host" in low || "failed to connect" in low -> Failure.Offline
                "unangemessen" in low || "inappropriate" in low || "age-restricted" in low || "confirm your age" in low ->
                    Failure.Permanent("Altersbeschränkt – YouTube gibt den Song ohne Altersnachweis nicht frei")
                "premium" in low -> Failure.Permanent("Nur mit YouTube Music Premium verfügbar")
                "melde dich an" in low || "sign in" in low -> Failure.Permanent("YouTube verlangt eine Anmeldung – in den Einstellungen mit Google anmelden")
                else -> Failure.Other
            }
        }

        const val KEY_PROGRESS = "progress"
        const val KEY_ERROR = "error"
        private const val CHUNK = 1L shl 20

        fun input(song: Song): Data = workDataOf(
            "id" to song.id, "title" to song.title, "artist" to song.artist,
            "thumb" to song.thumbnail, "dur" to song.duration, "album" to song.album,
            "albumId" to song.albumId, "artistId" to song.artistId,
        )

        fun songFrom(d: Data): Song? {
            val id = d.getString("id") ?: return null
            return Song(
                id = id,
                title = d.getString("title").orEmpty(),
                artist = d.getString("artist").orEmpty(),
                thumbnail = d.getString("thumb"),
                duration = d.getInt("dur", 0),
                album = d.getString("album"),
                albumId = d.getString("albumId"),
                artistId = d.getString("artistId"),
            )
        }
    }
}

/** googlevideo lehnt die Adresse ab. */
private class Rejected(code: Int) : Exception("Download vom Audio-Server abgelehnt (HTTP $code)")
