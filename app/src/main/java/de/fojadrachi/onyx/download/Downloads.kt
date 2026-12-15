package de.fojadrachi.onyx.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import de.fojadrachi.onyx.innertube.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

/** Zustand eines Songs beim Herunterladen. */
sealed interface DownloadState {
    data object Queued : DownloadState
    data class Running(val progress: Int) : DownloadState
    data class Failed(val error: String) : DownloadState
}

/** Herunterladen starten, beobachten und löschen. */
class Downloads(context: Context) {
    val store = DownloadStore(File(context.filesDir, "downloads"))
    private val work = WorkManager.getInstance(context)
    private val prefs = context.getSharedPreferences("onyx_downloads", Context.MODE_PRIVATE)

    /** Heruntergeladene Playlists: neue Songs darin lädt [PlaylistSyncWorker] automatisch nach. */
    val followed: Set<String> get() = prefs.getStringSet(KEY_FOLLOWED, emptySet()).orEmpty()

    fun follow(playlistId: String) {
        prefs.edit().putStringSet(KEY_FOLLOWED, followed + playlistId).apply()
        PlaylistSyncWorker.schedule(work)
    }

    fun unfollow(playlistId: String) {
        prefs.edit().putStringSet(KEY_FOLLOWED, followed - playlistId).apply()
    }

    /** Laufende, wartende und fehlgeschlagene Downloads je Song. */
    val active: Flow<Map<String, DownloadState>> = work.getWorkInfosByTagFlow(TAG).map { infos ->
        infos.mapNotNull { info ->
            val id = info.tags.firstOrNull { it.startsWith(ID_TAG) }?.removePrefix(ID_TAG) ?: return@mapNotNull null
            val state = when (info.state) {
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> DownloadState.Queued
                WorkInfo.State.RUNNING -> DownloadState.Running(info.progress.getInt(DownloadWorker.KEY_PROGRESS, 0))
                WorkInfo.State.FAILED -> DownloadState.Failed(info.outputData.getString(DownloadWorker.KEY_ERROR) ?: "Fehler")
                else -> return@mapNotNull null
            }
            id to state
        }.toMap()
    }

    fun enqueue(songs: List<Song>) {
        for (song in songs) {
            if (store.has(song.id)) continue
            val req = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(DownloadWorker.input(song))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .addTag(TAG)
                .addTag(ID_TAG + song.id)
                .build()
            work.enqueueUniqueWork(name(song.id), ExistingWorkPolicy.KEEP, req)
        }
    }

    fun remove(id: String) {
        work.cancelUniqueWork(name(id))
        store.remove(id)
    }

    fun clearFailed() = work.pruneWork()

    private fun name(id: String) = "download-$id"

    companion object {
        private const val TAG = "download"
        private const val ID_TAG = "song:"
        private const val KEY_FOLLOWED = "followed_playlists"
    }
}
