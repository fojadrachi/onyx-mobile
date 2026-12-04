package de.fojadrachi.onyx.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.fojadrachi.onyx.data.Channel
import de.fojadrachi.onyx.data.Playlist
import de.fojadrachi.onyx.data.Track
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ScreensTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val log = mutableListOf<String>()
    private val state = mutableStateOf(UiState())

    private val actions = object : Actions {
        override fun signIn() { log += "signIn" }
        override fun signOut() { log += "signOut" }
        override fun refresh() { log += "refresh" }
        override fun open(p: Playlist) {
            log += "open:${p.id}"
            state.value = state.value.copy(open = p, tracks = tracks)
        }
        override fun openLikes() { log += "likes" }
        override fun close() {
            log += "close"
            state.value = state.value.copy(open = null)
        }
        override fun dismissError() { state.value = state.value.copy(error = null) }
        override fun play(track: Track?, playlist: Playlist) { log += "play:${track?.videoId}:${playlist.id}" }
    }

    private val playlists = listOf(
        Playlist("PL1", "Autofahrt", "", null, 12, "private"),
        Playlist("PL2", "Gaming", "", null, 3, "public"),
    )
    private val tracks = listOf(
        Track("v1", "Erster Song", "Künstler A", null, true),
        Track("v2", "Deleted video", "", null, false),
    )

    private fun show() = rule.setContent { OnyxTheme { OnyxApp(state.value, actions) } }

    @Test
    fun loginScreen() {
        show()
        rule.onNodeWithText("Mit Google anmelden").assertIsDisplayed().performClick()
        assertEquals(listOf("signIn"), log)
    }

    @Test
    fun libraryOpenAndPlay() {
        state.value = UiState(
            signedIn = true,
            channel = Channel("UC1", "Mein Kanal", null, "LL"),
            playlists = playlists,
        )
        show()
        rule.onNodeWithText("Mein Kanal").assertIsDisplayed()
        rule.onNodeWithText("Videos, die ich mag").assertIsDisplayed()
        rule.onNodeWithText("12 Songs · Privat").assertIsDisplayed()
        rule.onNodeWithText("Autofahrt").performClick()
        rule.onNodeWithText("2 Songs").assertIsDisplayed()
        rule.onNodeWithText("Nicht verfügbar").assertIsDisplayed()
        rule.onNodeWithText("Erster Song").performClick()
        rule.onNodeWithText("Deleted video").performClick() // gesperrt, darf nichts tun
        rule.onNodeWithText("In YouTube Music abspielen").performClick()
        rule.onNodeWithContentDescription("Zurück").performClick()
        rule.onNodeWithText("Gaming").assertIsDisplayed()
        rule.onNodeWithContentDescription("Abmelden").performClick()
        assertEquals(listOf("open:PL1", "play:v1:PL1", "play:null:PL1", "close", "signOut"), log)
    }

    @Test
    fun emptyPlaylistCannotPlay() {
        state.value = UiState(signedIn = true, open = playlists[1], tracks = emptyList())
        show()
        rule.onNodeWithText("Diese Playlist ist leer.").assertIsDisplayed()
        rule.onNodeWithText("In YouTube Music abspielen").assertIsNotEnabled()
    }

    @Test
    fun errorShowsSnackbar() {
        state.value = UiState(signedIn = true, error = "Kontingent aufgebraucht")
        show()
        rule.onNodeWithText("Kontingent aufgebraucht").assertIsDisplayed()
    }
}
