package de.fojadrachi.onyx.ui

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.fojadrachi.onyx.auth.GoogleAuth
import de.fojadrachi.onyx.data.ApiException
import de.fojadrachi.onyx.data.Channel
import de.fojadrachi.onyx.data.Playlist
import de.fojadrachi.onyx.data.Track
import de.fojadrachi.onyx.data.YouTubeApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val signedIn: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val email: String? = null,
    val channel: Channel? = null,
    val playlists: List<Playlist> = emptyList(),
    val loadingPlaylists: Boolean = false,
    /** Geöffnete Playlist, null = Übersicht. */
    val open: Playlist? = null,
    val tracks: List<Track> = emptyList(),
    val loadingTracks: Boolean = false,
    /** Google möchte eine Bestätigung sehen; die Activity startet diesen Dialog. */
    val consent: PendingIntent? = null,
)

/** Wird geworfen, wenn ein Token nur mit Zustimmung des Nutzers zu bekommen ist. */
private class ConsentRequired(val intent: PendingIntent) : Exception("Anmeldung erforderlich")

class OnyxViewModel(app: Application) : AndroidViewModel(app) {

    private val auth = GoogleAuth(app)
    private var accessToken: String? = null
    private var tracksJob: Job? = null

    private val _state = MutableStateFlow(UiState(signedIn = auth.signedIn, email = auth.email))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val api = YouTubeApi(
        token = { accessToken ?: fetchToken() },
        refresh = { old ->
            auth.clearToken(old)
            accessToken = null
            fetchToken()
        },
    )

    init {
        // Angemeldet geblieben: Token still holen und Playlists laden.
        if (auth.signedIn) loadLibrary()
    }

    private suspend fun fetchToken(): String = when (val r = auth.authorize()) {
        is GoogleAuth.Outcome.Token -> {
            accessToken = r.accessToken
            _state.update { it.copy(email = r.email) }
            r.accessToken
        }
        is GoogleAuth.Outcome.NeedsConsent -> throw ConsentRequired(r.intent)
    }

    fun signIn() {
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                fetchToken()
                _state.update { it.copy(signedIn = true, busy = false) }
                loadLibrary()
            } catch (e: ConsentRequired) {
                _state.update { it.copy(busy = false, consent = e.intent) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = describe(e)) }
            }
        }
    }

    /** Die Activity hat den Dialog gestartet. */
    fun consentLaunched() = _state.update { it.copy(consent = null) }

    /** Ergebnis des Google-Dialogs. resultOk = false heißt: Nutzer hat abgebrochen. */
    fun onConsentResult(resultOk: Boolean, data: Intent?) {
        if (!resultOk) {
            _state.update { it.copy(busy = false, error = "Anmeldung abgebrochen.") }
            return
        }
        try {
            when (val r = auth.fromIntent(data)) {
                is GoogleAuth.Outcome.Token -> {
                    accessToken = r.accessToken
                    _state.update { it.copy(signedIn = true, busy = false, email = r.email, error = null) }
                    loadLibrary()
                }
                is GoogleAuth.Outcome.NeedsConsent -> _state.update { it.copy(consent = r.intent) }
            }
        } catch (e: Exception) {
            _state.update { it.copy(busy = false, error = describe(e)) }
        }
    }

    fun loadLibrary() {
        if (_state.value.loadingPlaylists) return
        _state.update { it.copy(loadingPlaylists = true, error = null, signedIn = true) }
        viewModelScope.launch {
            try {
                val channel = api.myChannel()
                val lists = api.myPlaylists()
                _state.update { it.copy(channel = channel, playlists = lists, loadingPlaylists = false) }
            } catch (e: ConsentRequired) {
                _state.update { it.copy(loadingPlaylists = false, consent = e.intent) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingPlaylists = false, error = describe(e)) }
            }
        }
    }

    fun openPlaylist(p: Playlist) {
        tracksJob?.cancel()
        _state.update { it.copy(open = p, tracks = emptyList(), loadingTracks = true, error = null) }
        tracksJob = viewModelScope.launch {
            try {
                val tracks = api.playlistTracks(p.id)
                _state.update { if (it.open?.id == p.id) it.copy(tracks = tracks, loadingTracks = false) else it }
            } catch (e: ConsentRequired) {
                _state.update { it.copy(loadingTracks = false, consent = e.intent) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingTracks = false, error = describe(e)) }
            }
        }
    }

    /** Playlist „Mag ich“ des Kanals als Pseudo-Playlist öffnen. */
    fun openLikes() {
        val id = _state.value.channel?.likesPlaylistId ?: return
        openPlaylist(Playlist(id, "Videos, die ich mag", "", null, 0, "private"))
    }

    fun closePlaylist() {
        tracksJob?.cancel()
        _state.update { it.copy(open = null, tracks = emptyList(), loadingTracks = false) }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun signOut() {
        val token = accessToken
        accessToken = null
        tracksJob?.cancel()
        _state.value = UiState()
        viewModelScope.launch { auth.signOut(token) }
    }

    private fun describe(e: Exception): String = when {
        e is ApiException && e.reason == "accessNotConfigured" || e is ApiException && e.reason == "SERVICE_DISABLED" ->
            "Die YouTube Data API v3 ist im Google-Cloud-Projekt nicht aktiviert."
        e is ApiException && e.reason == "quotaExceeded" ->
            "Das Tageskontingent der YouTube-API ist aufgebraucht. Morgen geht es wieder."
        e is ApiException && e.reason == "youtubeSignupRequired" ->
            "Dieses Google-Konto hat noch keinen YouTube-Kanal."
        e is ApiException && e.reason == "playlistNotFound" ->
            "Die Playlist wurde nicht gefunden oder ist nicht abrufbar."
        e is ApiException && e.code == 403 ->
            "Kein Zugriff (403): ${e.message}"
        e is ApiException -> "YouTube-Fehler ${e.code}: ${e.message}"
        e is com.google.android.gms.common.api.ApiException && e.statusCode == 10 ->
            "Google-Anmeldung falsch eingerichtet (Fehler 10): Paketname und SHA-1 müssen in der " +
                "Google Cloud Console als Android-OAuth-Client eingetragen sein."
        e is com.google.android.gms.common.api.ApiException ->
            "Google-Anmeldung fehlgeschlagen (Code ${e.statusCode})."
        e is java.io.IOException -> "Keine Verbindung: ${e.message ?: e.javaClass.simpleName}"
        else -> e.message ?: e.javaClass.simpleName
    }
}
