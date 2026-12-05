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
import de.fojadrachi.onyx.download.Downloads
import de.fojadrachi.onyx.innertube.InnerTube
import de.fojadrachi.onyx.player.PlayerConnection
import de.fojadrachi.onyx.player.StreamCache
import de.fojadrachi.onyx.sync.SyncClient
import de.fojadrachi.onyx.sync.SyncManager
import kotlinx.coroutines.MainScope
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

    override fun onCreate() {
        super.onCreate()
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
        // Sync nur mit Playtube-Konto; der Name im Sync ist der Kontoname
        sync = SyncManager(this, scope, SyncClient(http), player, { account.user.value?.name ?: "Android" }, events) { account.token }
        account.onSignedOut = { message ->
            if (sync.active) sync.leave()
            message?.let { events.tryEmit(it) }
        }
        account.onRenamed = { sync.rename(it) }
        sync.restore()
        account.verify()
    }

    /** WorkManager startet bei Bedarf mit dieser Konfiguration (nicht über den Startup-Provider). */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setMinimumLoggingLevel(android.util.Log.WARN).build()

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("covers")).maxSizeBytes(100L * 1024 * 1024).build() }
        .crossfade(true)
        .build()
}
