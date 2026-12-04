package de.fojadrachi.onyx

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Startet die echte Activity samt ViewModel und Google-Client: ohne Anmeldung muss der Login erscheinen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MainActivityTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun startsOnLoginScreen() {
        rule.onNodeWithText("Playtube Onyx").assertIsDisplayed()
        rule.onNodeWithText("Mit Google anmelden").assertIsDisplayed()
    }
}
