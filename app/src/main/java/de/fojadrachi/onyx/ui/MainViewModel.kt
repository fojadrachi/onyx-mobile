package de.fojadrachi.onyx.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.fojadrachi.onyx.OnyxApplication
import de.fojadrachi.onyx.account.AccountApi
import de.fojadrachi.onyx.account.AccountException
import de.fojadrachi.onyx.diag.Diag
import de.fojadrachi.onyx.innertube.Album
import de.fojadrachi.onyx.innertube.Artist
import de.fojadrachi.onyx.innertube.MusicItem
import de.fojadrachi.onyx.innertube.PlaylistRef
import de.fojadrachi.onyx.innertube.Section
import de.fojadrachi.onyx.innertube.Song
import de.fojadrachi.onyx.sync.SyncLogic
import de.fojadrachi.onyx.sync.SyncManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** Ladezustand einer Seite. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Error(val message: String) : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}

enum class Tab { HOME, SEARCH, LIBRARY, DOWNLOADS }

enum class AccountMode { LOGIN, REGISTER, RESET, DELETE }

sealed interface Route {
    data class Collection(val id: String, val title: String) : Route
    data class ArtistPage(val id: String, val name: String) : Route
}

data class Library(
    val playlists: List<PlaylistRef>,
    val albums: List<Album>,
    val artists: List<Artist>,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    val app = application as OnyxApplication
    val player get() = app.player
    val sync get() = app.sync

    var tab by mutableStateOf(Tab.HOME)
        private set
    var stack by mutableStateOf<List<Route>>(emptyList())
        private set
    var playerOpen by mutableStateOf(false)
    /** Geräteauswahl (dieses Handy oder Onyx am PC) */
    var devicesOpen by mutableStateOf(false)
    var syncOpen by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)

    // Playtube-Konto (für den Sync nötig)
    var accountOpen by mutableStateOf(false)
    var accountMode by mutableStateOf(AccountMode.LOGIN)
    var accountBusy by mutableStateOf(false)
        private set
    var accountError by mutableStateOf<String?>(null)
        private set
    var accountInfo by mutableStateOf<String?>(null)
        private set
    /** Nach der Anmeldung: diesem Sync beitreten bzw. den Sync-Bereich wieder öffnen */
    private var pendingJoin: String? = null
    private var reopenSync = false
    var gold by mutableStateOf(app.settings.gold)
    /** IDs der Lieblingssongs (Herz im Player), geladen nach der Anmeldung. */
    var liked by mutableStateOf<Set<String>>(emptySet())
    /** Frage beim ersten Start: Fehlerdaten senden? */
    var diagAsk by mutableStateOf(!Diag.asked(app))
        private set

    var home by mutableStateOf<Load<List<Section>>>(Load.Loading)
        private set
    private var homeContinuation: String? = null
    var library by mutableStateOf<Load<Library>>(Load.Loading)
        private set
    var query by mutableStateOf("")
    var search by mutableStateOf<Load<List<Section>>?>(null)
        private set
    private var searchJob: Job? = null

    init {
        loadHome()
        if (app.auth.loggedIn) {
            loadLibrary()
            loadLiked()
        }
    }

    private fun loadLiked() {
        viewModelScope.launch {
            runCatching { app.innerTube.likedIds() }
                .onSuccess { liked = it }
                .onFailure { Diag.line("Lieblingssongs laden fehlgeschlagen: ${it.message}") }
        }
    }

    /** Herz: Song zu den Lieblingssongs hinzufügen oder daraus entfernen. */
    fun toggleLike(song: Song) {
        if (!loggedIn) {
            app.events.tryEmit("Für Lieblingssongs zuerst bei YouTube Music anmelden (Einstellungen)")
            return
        }
        val on = song.id !in liked
        liked = if (on) liked + song.id else liked - song.id
        viewModelScope.launch {
            try {
                app.innerTube.like(song.id, on)
                app.events.tryEmit(if (on) "Zu Lieblingssongs hinzugefügt" else "Aus Lieblingssongs entfernt")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                liked = if (on) liked - song.id else liked + song.id
                app.events.tryEmit("Lieblingssongs: ${message(e)}")
            }
        }
    }

    val loggedIn: Boolean get() = app.auth.loggedIn

    // ------------------------------------------------------------------ Navigation

    fun select(t: Tab) {
        if (t == tab) stack = emptyList()
        tab = t
        stack = emptyList()
        if (t == Tab.LIBRARY && library is Load.Error) loadLibrary()
    }

    fun open(item: MusicItem) {
        when (item) {
            is Song -> play(listOf(item), 0, radio = true)
            is Album -> push(Route.Collection(item.browseId, item.title))
            is PlaylistRef -> push(Route.Collection(item.browseId, item.title))
            is Artist -> push(Route.ArtistPage(item.browseId, item.title))
        }
    }

    fun push(r: Route) {
        stack = stack + r
    }

    /** Zurück: true, wenn etwas geschlossen wurde. */
    fun back(): Boolean = when {
        playerOpen -> { playerOpen = false; true }
        stack.isNotEmpty() -> { stack = stack.dropLast(1); true }
        tab != Tab.HOME -> { tab = Tab.HOME; true }
        else -> false
    }

    // ------------------------------------------------------------------ Laden

    fun loadHome() {
        home = Load.Loading
        viewModelScope.launch {
            home = try {
                var (sections, cont) = app.innerTube.home()
                // Die erste Antwort enthält nur wenige Abschnitte; zwei Fortsetzungen nachladen
                repeat(2) {
                    val t = cont ?: return@repeat
                    val (more, next) = app.innerTube.homeMore(t)
                    sections = sections + more
                    cont = next
                }
                homeContinuation = cont
                Load.Ready(sections.filter { it.items.isNotEmpty() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Load.Error(message(e))
            }
        }
    }

    fun loadLibrary() {
        if (!app.auth.loggedIn) return
        library = Load.Loading
        viewModelScope.launch {
            library = try {
                val pl = async { app.innerTube.libraryPlaylists() }
                val al = async { runCatching { app.innerTube.libraryAlbums() }.getOrDefault(emptyList()) }
                val ar = async { runCatching { app.innerTube.libraryArtists() }.getOrDefault(emptyList()) }
                Load.Ready(Library(pl.await(), al.await(), ar.await()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Load.Error(message(e))
            }
        }
    }

    fun submitSearch() {
        val q = query.trim()
        if (q.isEmpty()) return
        // Sync-Einladungslink im Suchfeld: beitreten (wie Onyx Desktop)
        SyncLogic.inviteLinkCode(q)?.let {
            joinSync(it)
            query = ""
            return
        }
        searchJob?.cancel()
        search = Load.Loading
        searchJob = viewModelScope.launch {
            search = try {
                Load.Ready(app.innerTube.search(q).sections)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Load.Error(message(e))
            }
        }
    }

    fun onLoggedIn() {
        app.events.tryEmit("Bei YouTube Music angemeldet")
        loadHome()
        loadLibrary()
        loadLiked()
    }

    fun logout() {
        app.auth.clear()
        liked = emptySet()
        library = Load.Loading
        loadHome()
        app.events.tryEmit("Abgemeldet")
    }

    // ------------------------------------------------------------------ Abspielen (im Sync über den Server)

    fun play(songs: List<Song>, start: Int = 0, shuffle: Boolean = false, radio: Boolean = false) {
        if (songs.isEmpty()) return
        if (sync.active) {
            sync.add(if (shuffle) songs.shuffled() else songs.drop(start))
            return
        }
        player.play(songs, start, shuffle)
        // Einzelner Song: Radio dazu (wie Onyx Desktop: Song aus der Suche = Song + Radio)
        if (radio && songs.size == 1) {
            viewModelScope.launch {
                runCatching { app.innerTube.next(songs[0].id).songs.filter { it.id != songs[0].id }.take(49) }
                    .onSuccess { if (player.state.value.current?.id == songs[0].id) player.enqueue(it) }
            }
        }
    }

    fun playNext(song: Song) {
        if (sync.active) sync.add(listOf(song)) else {
            player.playNext(song)
            app.events.tryEmit("„${song.title}“ spielt als Nächstes")
        }
    }

    fun enqueue(songs: List<Song>) {
        if (sync.active) sync.add(songs) else {
            player.enqueue(songs)
            app.events.tryEmit(if (songs.size == 1) "„${songs[0].title}“ zur Warteschlange hinzugefügt" else "${songs.size} Songs zur Warteschlange hinzugefügt")
        }
    }

    fun toggle() = if (sync.active) sync.toggle() else player.toggle()

    /** Vor dem Wechsel auf den PC: Musik auf dem Handy anhalten (wie bei Spotify). */
    fun pausePhone() = player.pause()
    fun next() = if (sync.active) sync.skip() else player.next()
    fun previous() = if (sync.active) sync.previous() else player.previous()
    fun seekTo(ms: Long) = if (sync.active) sync.seek(ms / 1000.0) else player.seekTo(ms)

    /** Warteschlange: im Sync ist Platz 0 der laufende Song, der Rest die Sync-Warteschlange. */
    fun queueJump(index: Int) {
        if (!sync.active) return player.skipTo(index)
        val q = sync.ui.value?.state?.queue ?: return
        q.getOrNull(index - 1)?.let { sync.jump(it.id) }
    }

    fun queueRemove(index: Int) {
        if (!sync.active) return player.remove(index)
        if (index == 0) return sync.skip()
        sync.ui.value?.state?.queue?.getOrNull(index - 1)?.let { sync.remove(it.id) }
    }

    fun queueMove(from: Int, to: Int) {
        if (!sync.active) return player.move(from, to)
        if (from == 0 || to == 0) return
        sync.ui.value?.state?.queue?.getOrNull(from - 1)?.let { sync.move(it.id, to - 1) }
    }

    // ------------------------------------------------------------------ Downloads

    fun download(songs: List<Song>) {
        val missing = songs.filter { !app.downloads.store.has(it.id) }
        app.downloads.enqueue(missing)
        if (missing.isNotEmpty()) app.events.tryEmit(if (missing.size == 1) "„${missing[0].title}“ wird heruntergeladen" else "${missing.size} Songs werden heruntergeladen")
    }

    fun removeDownload(id: String) = app.downloads.remove(id)

    /** Ganze Playlist herunterladen und merken: neue Songs darin kommen später automatisch dazu. */
    fun downloadPlaylist(id: String, songs: List<Song>) {
        download(songs)
        // Alben ändern sich nicht, nur Playlists merken
        if (!id.startsWith("MPREb")) app.downloads.follow(id)
    }

    // ------------------------------------------------------------------ Sync und Einstellungen

    fun startSync() {
        if (!app.account.signedIn) return askAccount(null)
        sync.start()
    }

    fun joinSync(code: String) {
        if (!app.account.signedIn) return askAccount(code)
        syncOpen = true
        sync.join(code)
    }

    /** Sync ohne Konto: Anmeldung zeigen und danach weitermachen. */
    private fun askAccount(code: String?) {
        pendingJoin = code
        openAccount(AccountMode.LOGIN, afterSync = true)
        accountInfo = SyncManager.NEED_ACCOUNT + (if (code != null) ", um dem Sync beizutreten." else ".")
    }

    fun openAccount(mode: AccountMode, afterSync: Boolean = syncOpen) {
        reopenSync = afterSync
        syncOpen = false
        settingsOpen = false
        accountMode = mode
        accountError = null
        accountInfo = null
        accountOpen = true
    }

    fun closeAccount() {
        accountOpen = false
        pendingJoin = null
        reopenSync = false
    }

    private fun accountTask(block: suspend () -> Unit) {
        if (accountBusy) return
        accountBusy = true
        accountError = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: AccountException) {
                accountError = e.message
            } catch (e: Exception) {
                accountError = AccountApi.errorText("failed")
            } finally {
                accountBusy = false
            }
        }
    }

    /** [saved] kommt nach erfolgreicher Anmeldung, bevor das Fenster zugeht (Autofill: Passwort speichern). */
    fun accountLogin(login: String, password: String, saved: () -> Unit = {}) = accountTask {
        app.account.login(login, password)
        saved()
        signedIn()
    }

    fun accountRegister(name: String, email: String, password: String, password2: String, saved: () -> Unit = {}) = accountTask {
        app.account.register(name, email, password, password2)
        saved()
        signedIn()
    }

    fun accountReset(email: String) = accountTask {
        app.account.resetRequest(email)
        accountInfo = "Falls es ein Konto mit dieser E-Mail gibt, ist der Link unterwegs."
    }

    fun accountDelete(password: String) = accountTask {
        app.account.delete(password)
        closeAccount()
        app.events.tryEmit("Dein Playtube-Konto ist gelöscht")
    }

    fun accountLogout() {
        app.account.logout()
        app.events.tryEmit("Vom Playtube-Konto abgemeldet")
    }

    private fun signedIn() {
        val code = pendingJoin
        val reopen = reopenSync
        closeAccount()
        app.events.tryEmit("Angemeldet als ${app.account.user.value?.name}")
        when {
            code != null -> joinSync(code)
            reopen -> syncOpen = true
        }
    }

    fun setAutoplay(on: Boolean) {
        app.settings.autoplay = on
    }

    fun answerDiag(allow: Boolean) {
        Diag.setEnabled(app, allow)
        // ohne das Wort „Fehler“, sonst zählt der Bericht die Zeile als Fehler
        Diag.line("Diagnose senden: ${if (allow) "erlaubt" else "abgelehnt"}")
        diagAsk = false
        if (allow) viewModelScope.launch { withContext(Dispatchers.IO) { Diag.send(app, app.http, app.account.token, manual = false) } }
    }

    fun sendDiagNow() {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { Diag.send(app, app.http, app.account.token, manual = true) }
            app.events.tryEmit(if (ok == true) "Fehlerdaten gesendet – danke!" else "Senden fehlgeschlagen")
        }
    }

    /** Easter Egg „Goldenes Onyx“: Logo fünfmal schnell antippen. */
    private var logoTaps = mutableListOf<Long>()
    fun logoTapped() {
        val now = System.currentTimeMillis()
        if (logoTaps.isNotEmpty() && now - logoTaps.last() > 1500) logoTaps.clear()
        logoTaps.add(now)
        if (logoTaps.size >= 5) {
            logoTaps.clear()
            gold = !gold
            app.settings.gold = gold
            app.events.tryEmit(if (gold) "Goldenes Onyx ✨" else "Onyx ist wieder violett")
        }
    }

    fun syncSongs(): List<Pair<Song, String>> {
        val st = sync.ui.value?.state ?: return emptyList()
        return (listOfNotNull(st.current) + st.queue).map { SyncManager.song(it) to it.byName }
    }

    companion object {
        fun message(e: Exception): String {
            Diag.line("Laden fehlgeschlagen: ${e.javaClass.simpleName}: ${e.message}")
            return when (e) {
                is java.net.UnknownHostException -> "Keine Internetverbindung"
                is java.net.SocketTimeoutException -> "Zeitüberschreitung, bitte nochmal versuchen"
                else -> e.message ?: e.javaClass.simpleName
            }
        }
    }
}
