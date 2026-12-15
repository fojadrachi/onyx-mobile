package de.fojadrachi.onyx

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.core.content.edit
import androidx.work.Configuration
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import de.fojadrachi.onyx.account.Account
import de.fojadrachi.onyx.account.AccountApi
import de.fojadrachi.onyx.account.PrefsAccountStorage
import de.fojadrachi.onyx.auth.AuthStore
import de.fojadrachi.onyx.diag.Diag
import de.fojadrachi.onyx.discord.DiscordPresence
import de.fojadrachi.onyx.discord.PresencePlan
import de.fojadrachi.onyx.download.Downloads
import de.fojadrachi.onyx.innertube.InnerTube
import de.fojadrachi.onyx.player.PlayerConnection
import de.fojadrachi.onyx.player.StreamCache
import de.fojadrachi.onyx.sync.SyncClient
import de.fojadrachi.onyx.sync.SyncManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Einstellungen der App. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("onyx_settings", Context.MODE_PRIVATE)

    /** Endet die Warteschlange, kommen passende Songs nach. */
    var autoplay: Boolean
        get() = prefs.getBoolean("autoplay", true)
        set(v) = prefs.edit { putBoolean("autoplay", v) }

    /** Easter Egg „Goldenes Onyx“ wie in Onyx Desktop: Violett wird Gold. */
    var gold: Boolean
        get() = prefs.getBoolean("gold", false)
        set(v) = prefs.edit { putBoolean("gold", v) }
}

class OnyxApplication : Application(), ImageLoaderFactory, Configuration.Provider {
    val scope = MainScope()
    /** Kurze Hinweise an die Oberfläche (Snackbar). */
    val events = MutableSharedFlow<String>(extraBufferCapacity = 16)

    lateinit var http: OkHttpClient
    lateinit var settings: Settings
    lateinit var auth: AuthStore
    lateinit var innerTube: InnerTube
    lateinit var streams: StreamCache
    lateinit var downloads: Downloads
    lateinit var player: PlayerConnection
    lateinit var sync: SyncManager
    lateinit var account: Account
    /** Onyx am PC im WLAN steuern (Geräteauswahl im Player) */
    lateinit var pc: de.fojadrachi.onyx.pc.PcRemote

    override fun onCreate() {
        super.onCreate()
        Diag.init(this)
        http = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .pingInterval(0, TimeUnit.SECONDS)
            .build()
        settings = Settings(this)
        auth = AuthStore(this)
        innerTube = InnerTube(http, cookie = { auth.cookie.value })
        streams = StreamCache(innerTube)
        downloads = Downloads(this)
        player = PlayerConnection(this, downloads.store)
        account = Account(AccountApi(http), PrefsAccountStorage(this), scope)
        pc = de.fojadrachi.onyx.pc.PcRemote(scope, events) {
            account.token?.let { AccountApi(http).call("POST", "/api/account/lan-ticket", it, null).getString("ticket") }
        }
        // Sync nur mit Playtube-Konto; der Name im Sync ist der Kontoname
        sync = SyncManager(this, scope, SyncClient(http), player, { account.user.value?.name ?: "Android" }, events) { account.token }
        account.onSignedOut = { message ->
            if (sync.active) sync.leave()
            message?.let { events.tryEmit(it) }
        }
        account.onRenamed = { sync.rename(it) }
        sync.restore()
        account.verify()
        // Fehlerdaten: kurz nach dem Start (dann steht ein Absturz vom letzten Mal im Log)
        scope.launch {
            delay(30_000)
            withContext(Dispatchers.IO) { Diag.sendIfDue(this@OnyxApplication, http, account.token) }
        }
        // Heruntergeladene Playlists: neue Songs nachladen (beim Start und alle 6 Stunden)
        if (downloads.followed.isNotEmpty()) {
            de.fojadrachi.onyx.download.PlaylistSyncWorker.schedule(androidx.work.WorkManager.getInstance(this))
            scope.launch {
                delay(15_000)
                val added = de.fojadrachi.onyx.download.PlaylistSyncWorker.sync(this@OnyxApplication)
                if (added > 0) events.tryEmit(if (added == 1) "1 neuer Song aus deinen Playlists wird heruntergeladen" else "$added neue Songs aus deinen Playlists werden heruntergeladen")
            }
        }
        // Discord-Status: bei jeder Änderung und alle 5 s (Spulen ändert den Zustand nicht)
        DiscordPresence.current = ::presence
        scope.launch { player.state.collect { DiscordPresence.update(presence()) } }
        scope.launch {
            while (true) {
                delay(5_000)
                DiscordPresence.update(presence())
            }
        }
    }

    private fun presence(): PresencePlan? {
        val st = player.state.value
        return PresencePlan.from(st.current, st.playing, player.positionMs, player.durationMs, System.currentTimeMillis())
    }

    /** WorkManager startet bei Bedarf mit dieser Konfiguration (nicht über den Startup-Provider). */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setMinimumLoggingLevel(android.util.Log.WARN).build()

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("covers")).maxSizeBytes(100L * 1024 * 1024).build() }
        .crossfade(true)
        .build()
}
