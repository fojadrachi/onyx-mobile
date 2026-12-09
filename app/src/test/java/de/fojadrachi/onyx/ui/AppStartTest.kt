package de.fojadrachi.onyx.ui

import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import de.fojadrachi.onyx.MainActivity
import android.app.Application
import android.content.ComponentName
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import de.fojadrachi.onyx.player.PlaybackService
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.robolectric.Shadows.shadowOf
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Startet die App in Robolectric (ohne Netz) und geht durch die Reiter. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppStartTest {
    /** Robolectric kann die Media3-Session nicht binden: Dienst als nicht bindbar melden (App muss das aushalten). */
    @get:Rule(order = 0) val noService = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app).declareComponentUnbindable(ComponentName(app, PlaybackService::class.java))
        }
    }

    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun tabsRender() {
        rule.onNodeWithText("Bibliothek").performClick()
        rule.onNodeWithText("Mit Google anmelden").assertIsDisplayed()
        rule.onNodeWithText("Downloads").performClick()
        rule.onNodeWithText("Noch nichts heruntergeladen", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Suche").performClick()
    }

    @Test
    fun syncNeedsPlaytubeAccount() {
        rule.onNodeWithContentDescription("Sync").performClick()
        rule.onNodeWithText("Für den Sync brauchst du ein Playtube-Konto", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Sync starten").assertDoesNotExist()
        rule.onNodeWithText("Mit Playtube-Konto anmelden").performClick()
        rule.onNodeWithText("Benutzername oder E-Mail").assertIsDisplayed()
        rule.onNodeWithText("Noch kein Konto? Konto erstellen").performClick()
        rule.onNodeWithText("Passwort wiederholen").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun inviteLinkWithoutAccountAsksForLogin() {
        rule.runOnUiThread { ViewModelProvider(rule.activity)[MainViewModel::class.java].joinSync("ABC234") }
        rule.onNodeWithText("um dem Sync beizutreten", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Benutzername oder E-Mail").assertIsDisplayed()
    }

    /** Anmeldefelder sind fürs automatische Ausfüllen markiert (Passwortmanager, geteilt mit sync.fojadrachi.de). */
    @Test
    fun loginFieldsSupportAutofill() {
        rule.onNodeWithContentDescription("Sync").performClick()
        rule.onNodeWithText("Mit Playtube-Konto anmelden").performClick()
        fun field(label: String) = rule.onNode(hasText(label) and hasSetTextAction())
        fun type(t: ContentType) = SemanticsMatcher.expectValue(SemanticsProperties.ContentType, t)
        field("Benutzername oder E-Mail").assert(type(LoginIdContent))
        field("Passwort").assert(type(ContentType.Password))
        rule.onNodeWithText("Noch kein Konto? Konto erstellen").performClick()
        field("Benutzername (3–20 Zeichen)").assert(type(ContentType.NewUsername))
        field("E-Mail").assert(type(ContentType.EmailAddress))
        field("Passwort wiederholen").assert(type(ContentType.NewPassword))
    }

    /** App Links: nur Einladungen (/CODE) öffnen die App, /konto und andere Seiten bleiben im Browser. */
    @Test
    fun onlyInviteLinksOpenTheApp() {
        val pm = rule.activity.packageManager
        fun target(url: String) = pm.queryIntentActivities(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE), 0,
        ).firstOrNull { it.activityInfo.packageName == rule.activity.packageName }?.activityInfo?.name
        val main = MainActivity::class.java.name
        assertEquals(main, target("https://sync.fojadrachi.de/ABC234"))
        assertEquals(main, target("https://jam.fojadrachi.de/ABC234/"))
        assertNull(target("https://sync.fojadrachi.de/konto"))
        assertNull(target("https://sync.fojadrachi.de/reset"))
        assertNull(target("https://sync.fojadrachi.de/"))
        assertNull(target("https://sync.fojadrachi.de/.well-known/assetlinks.json"))
    }
}
