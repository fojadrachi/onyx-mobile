package de.fojadrachi.onyx.auth

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import de.fojadrachi.onyx.OnyxApplication

/**
 * Google-Login wie in Onyx Desktop (src/login.rs): Google-Anmeldung im Browserfenster. Sobald
 * YouTube Music angemeldet geladen ist, übernimmt Onyx die Cookies, löscht sie aus dem WebView und
 * schließt das Fenster. So benutzt nur noch Onyx diese Sitzung.
 */
class LoginActivity : ComponentActivity() {

    private lateinit var web: WebView
    private var done = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cookies = CookieManager.getInstance()
        cookies.removeAllCookies(null)
        cookies.setAcceptCookie(true)
        web = WebView(this)
        cookies.setAcceptThirdPartyCookies(web, true)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        // Ohne „wv“-Kennung, sonst lehnt Google die Anmeldung in eingebetteten Browsern teils ab
        web.settings.userAgentString = web.settings.userAgentString.replace("; wv", "")
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = check(url)
            override fun onPageFinished(view: WebView, url: String) = check(url)
        }
        setContentView(web)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })
        web.loadUrl(LOGIN_URL)
    }

    private fun check(url: String) {
        if (done || !url.startsWith("https://music.youtube.com")) return
        val cookie = CookieManager.getInstance().getCookie("https://music.youtube.com") ?: return
        if (!isLoggedIn(cookie)) return
        done = true
        (application as OnyxApplication).auth.save(cookie)
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        setResult(RESULT_OK)
        finish()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    companion object {
        const val LOGIN_URL =
            "https://accounts.google.com/ServiceLogin?service=youtube&passive=true&continue=https%3A%2F%2Fmusic.youtube.com%2F"

        /** Gleiche Prüfung wie in Onyx Desktop: SAPISID und LOGIN_INFO müssen da sein. */
        fun isLoggedIn(cookie: String): Boolean {
            val names = cookie.split(";").map { it.trim().substringBefore("=") }.toSet()
            return ("SAPISID" in names || "__Secure-3PAPISID" in names) && "LOGIN_INFO" in names
        }
    }
}
