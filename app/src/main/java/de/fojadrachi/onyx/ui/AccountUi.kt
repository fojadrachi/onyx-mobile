package de.fojadrachi.onyx.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Anmelden, Konto erstellen und Passwort zurücksetzen beim Playtube-Konto (wie in Playtube PC).
 * Die Felder sind fürs automatische Ausfüllen markiert (Google Passwortmanager & Co.). Über
 * assetlinks.json auf sync.fojadrachi.de teilt Android die Anmeldedaten mit der Website.
 */
/** Anmeldefeld: Benutzername oder E-Mail (der Server nimmt beides). */
internal val LoginIdContent: ContentType = ContentType.Username + ContentType.EmailAddress

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheet(vm: MainViewModel) {
    ModalBottomSheet(onDismissRequest = vm::closeAccount, containerColor = Onyx.panel) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
                .padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                when (vm.accountMode) {
                    AccountMode.LOGIN -> "Playtube-Konto"
                    AccountMode.REGISTER -> "Konto erstellen"
                    AccountMode.RESET -> "Passwort vergessen"
                    AccountMode.DELETE -> "Konto löschen"
                },
                color = Onyx.text, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            )
            if (vm.accountMode != AccountMode.DELETE) Text(
                "Dasselbe Konto wie in Playtube PC, Onyx und im Web. Es ist unabhängig von deinem Google-Login.",
                color = Onyx.textDim, fontSize = 14.sp,
            )
            vm.accountInfo?.let { Text(it, color = accent, fontSize = 14.sp) }

            var login by rememberSaveable { mutableStateOf("") }
            var name by rememberSaveable { mutableStateOf("") }
            var email by rememberSaveable { mutableStateOf("") }
            var password by rememberSaveable { mutableStateOf("") }
            var password2 by rememberSaveable { mutableStateOf("") }
            // Nach erfolgreicher Anmeldung: Autofill-Dienst bietet an, die Daten zu speichern
            val autofill = LocalAutofillManager.current
            val save = { autofill?.commit() ?: Unit }

            when (vm.accountMode) {
                AccountMode.LOGIN -> {
                    Field(login, { login = it }, "Benutzername oder E-Mail", KeyboardType.Email, autofill = LoginIdContent)
                    Field(password, { password = it }, "Passwort", KeyboardType.Password, secret = true, autofill = ContentType.Password)
                    Primary("Anmelden", vm.accountBusy, login.isNotBlank() && password.isNotEmpty()) { vm.accountLogin(login, password, save) }
                    TextButton(onClick = { vm.accountMode = AccountMode.REGISTER }) { Text("Noch kein Konto? Konto erstellen", color = accent) }
                    TextButton(onClick = { vm.accountMode = AccountMode.RESET }) { Text("Passwort vergessen?", color = Onyx.textDim) }
                }
                AccountMode.REGISTER -> {
                    Field(name, { name = it }, "Benutzername (3–20 Zeichen)", KeyboardType.Text, autofill = ContentType.NewUsername)
                    Field(email, { email = it }, "E-Mail", KeyboardType.Email, autofill = ContentType.EmailAddress)
                    Field(password, { password = it }, "Passwort (mindestens 8 Zeichen)", KeyboardType.Password, secret = true, autofill = ContentType.NewPassword)
                    Field(password2, { password2 = it }, "Passwort wiederholen", KeyboardType.Password, secret = true, autofill = ContentType.NewPassword)
                    Primary("Konto erstellen", vm.accountBusy, name.isNotBlank() && email.isNotBlank() && password.isNotEmpty() && password2.isNotEmpty()) {
                        vm.accountRegister(name, email, password, password2, save)
                    }
                    TextButton(onClick = { vm.accountMode = AccountMode.LOGIN }) { Text("Schon ein Konto? Anmelden", color = accent) }
                }
                AccountMode.DELETE -> {
                    val user by vm.app.account.user.collectAsState()
                    Text(
                        "Löscht dein Konto „${user?.name.orEmpty()}“ mit allen Freundschaften und Anfragen sofort und endgültig. " +
                            "Das gilt auch für Playtube PC, Onyx und das Web. Zur Bestätigung dein Passwort:",
                        color = Onyx.text, fontSize = 14.sp,
                    )
                    Field(password, { password = it }, "Passwort", KeyboardType.Password, secret = true, autofill = ContentType.Password)
                    Button(
                        onClick = { vm.accountDelete(password) }, enabled = password.isNotEmpty() && !vm.accountBusy,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Onyx.error, contentColor = Onyx.onAccent),
                    ) { Text(if (vm.accountBusy) "Einen Moment …" else "Endgültig löschen") }
                    TextButton(onClick = vm::closeAccount) { Text("Abbrechen", color = Onyx.textDim) }
                }
                AccountMode.RESET -> {
                    Field(email, { email = it }, "E-Mail deines Kontos", KeyboardType.Email, autofill = ContentType.EmailAddress)
                    Primary("Link zum Zurücksetzen schicken", vm.accountBusy, email.isNotBlank()) { vm.accountReset(email) }
                    TextButton(onClick = { vm.accountMode = AccountMode.LOGIN }) { Text("Zurück zur Anmeldung", color = accent) }
                }
            }
            vm.accountError?.let { Text(it, color = Onyx.error, fontSize = 14.sp) }
        }
    }
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    type: KeyboardType,
    secret: Boolean = false,
    autofill: ContentType? = null,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        modifier = Modifier.fillMaxWidth().then(if (autofill != null) Modifier.semantics { contentType = autofill } else Modifier),
        label = { Text(label) },
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Next, autoCorrectEnabled = false),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accent, unfocusedBorderColor = Onyx.line, focusedLabelColor = accent),
    )
}

@Composable
private fun Primary(text: String, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled && !busy, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Onyx.onAccent),
    ) { Text(if (busy) "Einen Moment …" else text) }
}
