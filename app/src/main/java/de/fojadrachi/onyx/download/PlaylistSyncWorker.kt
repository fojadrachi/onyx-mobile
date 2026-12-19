package de.fojadrachi.onyx.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.fojadrachi.onyx.OnyxApplication
import de.fojadrachi.onyx.diag.Diag
import java.util.concurrent.TimeUnit

/**
 * Heruntergeladene Playlists aktuell halten: holt alle 6 Stunden (und beim App-Start) die Songs
 * jeder gemerkten Playlist und lädt neue herunter.
 */
class PlaylistSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as OnyxApplication
        sync(app)
        return Result.success()
    }

    companion object {
        private const val NAME = "playlist-sync"

        fun schedule(work: WorkManager) {
            val req = PeriodicWorkRequestBuilder<PlaylistSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        /** Neue Songs aller gemerkten Playlists herunterladen. Ergebnis: Anzahl neuer Songs. */
        suspend fun sync(app: OnyxApplication): Int {
            var added = 0
            for (id in app.downloads.followed) {
                try {
                    val songs = app.innerTube.collectionAll(id).songs
                    val missing = songs.filter { !app.downloads.store.has(it.id) }
                    app.downloads.enqueue(missing)
                    added += missing.size
                } catch (e: Exception) {
                    if (DownloadWorker.classify(e) == DownloadWorker.Failure.Offline) continue // kein Netz: kein Fehler
                    Diag.line("Playlist-Abgleich $id fehlgeschlagen: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
            return added
        }
    }
}
