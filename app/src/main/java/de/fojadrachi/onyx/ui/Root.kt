package de.fojadrachi.onyx.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.app.Activity
import androidx.compose.ui.platform.LocalContext
import de.fojadrachi.onyx.BuildConfig
import de.fojadrachi.onyx.diag.Diag
import de.fojadrachi.onyx.discord.DiscordPresence
import de.fojadrachi.onyx.sync.SyncLogic

@Composable
fun HeaderButtons(vm: MainViewModel) {
    val syncUi by vm.sync.ui.collectAsState()
    val pcDevice by vm.app.pc.selected.collectAsState()
    // Geräte: dieses Handy oder Onyx am PC steuern (wie bei Spotify)
    IconButton(onClick = { vm.devicesOpen = true }) {
        Icon(if (pcDevice != null) Icons.Filled.Computer else Icons.Filled.Devices, "Geräte", tint = if (pcDevice != null) accent else Onyx.text)
    }
    IconButton(onClick = { vm.syncOpen = true }) { Icon(Icons.Filled.Groups, "Sync", tint = if (syncUi != null) accent else Onyx.text) }
    IconButton(onClick = { vm.settingsOpen = true }) { Icon(Icons.Filled.Settings, "Einstellungen", tint = Onyx.text) }
}

@Composable
fun OnyxRoot(vm: MainViewModel, onLogin: () -> Unit, onShare: (String) -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.app.events.collect { snackbar.showSnackbar(it) } }
    val downloaded by vm.app.downloads.store.items.collectAsState()
    val active by vm.app.downloads.active.collectAsState(initial = emptyMap())
    val ps by vm.player.state.collectAsState()
    val info = ListInfo(downloaded, active, ps.current?.id)
    BackHandler(enabled = vm.playerOpen || vm.stack.isNotEmpty() || vm.tab != Tab.HOME) { vm.back() }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Onyx.bg,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                Column {
                    val pcDevice by vm.app.pc.selected.collectAsState()
                    val pcState by vm.app.pc.state.collectAsState()
                    pcDevice?.let { PcMiniPlayer(vm, it, pcState) } ?: MiniPlayer(vm)
                    NavigationBar(containerColor = Onyx.panel) {
                        val colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Onyx.onAccent, indicatorColor = accent,
                            unselectedIconColor = Onyx.textDim, selectedTextColor = Onyx.text, unselectedTextColor = Onyx.textDim,
                        )
                        listOf(
                            Triple(Tab.HOME, "Start", Icons.Filled.Home),
                            Triple(Tab.SEARCH, "Suche", Icons.Filled.Search),
                            Triple(Tab.LIBRARY, "Bibliothek", Icons.Filled.LibraryMusic),
                            Triple(Tab.DOWNLOADS, "Downloads", Icons.Filled.Download),
                        ).forEach { (t, label, icon) ->
                            NavigationBarItem(
                                selected = vm.tab == t && vm.stack.isEmpty(), onClick = { vm.select(t) },
                                icon = { Icon(icon, null) }, label = { Text(label) }, colors = colors,
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when (val r = vm.stack.lastOrNull()) {
                    is Route.Collection -> CollectionScreen(vm, r, info)
                    is Route.ArtistPage -> ArtistScreen(vm, r, info)
                    null -> when (vm.tab) {
                        Tab.HOME -> HomeScreen(vm, info, onLogin)
                        Tab.SEARCH -> SearchScreen(vm, info)
                        Tab.LIBRARY -> LibraryScreen(vm, onLogin)
                        Tab.DOWNLOADS -> DownloadsScreen(vm, info)
                    }
                }
            }
        }
        AnimatedVisibility(vm.playerOpen, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            val pcDevice by vm.app.pc.selected.collectAsState()
            val pcState by vm.app.pc.state.collectAsState()
            pcDevice?.let { PcFullPlayer(vm, it, pcState) } ?: FullPlayer(vm, info)
        }
        if (vm.devicesOpen) DevicesSheet(vm)
        if (vm.syncOpen) SyncSheet(vm, onShare)
        if (vm.settingsOpen) SettingsSheet(vm, onLogin)
        if (vm.accountOpen) AccountSheet(vm)
        if (vm.diagAsk) DiagQuestion(vm)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncSheet(vm: MainViewModel, onShare: (String) -> Unit) {
    val syncUi by vm.sync.ui.collectAsState()
    val busy by vm.sync.busy.collectAsState()
    ModalBottomSheet(onDismissRequest = { vm.syncOpen = false }, containerColor = Onyx.panel) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("Sync", color = Onyx.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Gemeinsam hören mit Onyx, Playtube PC, Android und Web.", color = Onyx.textDim, fontSize = 14.sp)
            Spacer(Modifier.height(16.dp))
            val ui = syncUi
            val user by vm.app.account.user.collectAsState()
            if (ui == null && user == null) {
                // Sync nur mit Playtube-Konto
                Text(
                    "Für den Sync brauchst du ein Playtube-Konto – dasselbe wie in Playtube PC und Onyx. " +
                        "Im Sync sehen die anderen dann deinen Kontonamen.",
                    color = Onyx.text, fontSize = 15.sp,
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { vm.openAccount(AccountMode.LOGIN, afterSync = true) }, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Onyx.onAccent),
                ) { Text("Mit Playtube-Konto anmelden") }
                OutlinedButton(onClick = { vm.openAccount(AccountMode.REGISTER, afterSync = true) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Konto erstellen")
                }
            } else if (ui == null) {
                var code by rememberSaveable { mutableStateOf("") }
                Text("Du bist als ${user?.name} dabei.", color = Onyx.textDim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                AccountRow(vm)
                Button(
                    onClick = vm::startSync, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Onyx.onAccent),
                ) { Text(if (busy) "Einen Moment …" else "Sync starten") }
                Spacer(Modifier.height(16.dp))
                Text("Oder beitreten", color = Onyx.textDim, fontSize = 13.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = code, onValueChange = { code = it }, singleLine = true, modifier = Modifier.weight(1f),
                        placeholder = { Text("Code oder Link") },
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accent, unfocusedBorderColor = Onyx.line),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { vm.joinSync(code) }, enabled = !busy && SyncLogic.normalizeCode(code) != null) { Text("Beitreten") }
                }
            } else {
                val st = ui.state
                Text(SyncLogic.prettyCode(ui.code), color = accent, fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                Text(
                    if (ui.connected) "Verbunden" else "Verbinde …", color = Onyx.textDim, fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onShare("Hör mit mir in Playtube: ${SyncLogic.inviteUrl(ui.code)}") }, modifier = Modifier.weight(1f)) {
                        Text("Einladen")
                    }
                    if (st?.isHost == true) OutlinedButton(onClick = { vm.sync.end(); vm.syncOpen = false }, modifier = Modifier.weight(1f)) { Text("Beenden") }
                    else OutlinedButton(onClick = { vm.sync.leave(); vm.syncOpen = false }, modifier = Modifier.weight(1f)) { Text("Verlassen") }
                }
                if (st != null) {
                    if (st.isHost) Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Alle dürfen steuern", color = Onyx.text, modifier = Modifier.weight(1f))
                        Switch(st.allControl, onCheckedChange = vm.sync::setAllControl, colors = SwitchDefaults.colors(checkedTrackColor = accent))
                    } else if (!st.canControl) {
                        Text("Nur der Host steuert. Songs hinzufügen geht immer.", color = Onyx.textDim, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("${st.members.count { it.online }} von ${st.members.size} online", color = Onyx.textDim, fontSize = 13.sp)
                    LazyColumn(Modifier.fillMaxWidth().height((st.members.size.coerceAtMost(6) * 40).dp)) {
                        items(st.members, key = { it.id }) { m ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (m.host) Icon(Icons.Filled.Star, "Host", tint = accent, modifier = Modifier.padding(end = 6.dp))
                                Text(
                                    m.name + if (m.id == st.you) " (du)" else "",
                                    color = if (m.online) Onyx.text else Onyx.textFaint, modifier = Modifier.weight(1f),
                                )
                                Text(
                                    when (m.client) { "android" -> "Android"; "pc" -> "PC"; "web" -> "Web"; else -> m.client } +
                                        if (m.cantPlay) " · kann nicht abspielen" else "",
                                    color = Onyx.textDim, fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(vm: MainViewModel, onLogin: () -> Unit) {
    ModalBottomSheet(onDismissRequest = { vm.settingsOpen = false }, containerColor = Onyx.panel) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Einstellungen", color = Onyx.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)

            Column(Modifier.fillMaxWidth().padding(0.dp)) {
                Text("YouTube Music", color = Onyx.textDim, fontSize = 13.sp)
                if (vm.loggedIn) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Bei YouTube Music angemeldet", color = Onyx.text, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.logout(); vm.settingsOpen = false }) { Text("Abmelden", color = accent) }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Nicht angemeldet", color = Onyx.text, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.settingsOpen = false; onLogin() }) { Text("Mit Google anmelden", color = accent) }
                    }
                }
            }

            val user by vm.app.account.user.collectAsState()
            Column(Modifier.fillMaxWidth()) {
                Text("Playtube-Konto (für den Sync)", color = Onyx.textDim, fontSize = 13.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(user?.let { "Angemeldet als ${it.name}" } ?: "Nicht angemeldet", color = Onyx.text, modifier = Modifier.weight(1f))
                    if (user != null) TextButton(onClick = { vm.accountLogout() }) { Text("Abmelden", color = accent) }
                    else TextButton(onClick = { vm.openAccount(AccountMode.LOGIN, afterSync = false) }) { Text("Anmelden", color = accent) }
                }
                if (user != null) TextButton(onClick = { vm.openAccount(AccountMode.DELETE, afterSync = false) }) {
                    Text("Konto löschen", color = Onyx.error)
                }
            }

            var autoplay by remember { mutableStateOf(vm.app.settings.autoplay) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Automatisch weiterspielen", color = Onyx.text)
                    Text("Am Ende der Warteschlange passende Songs anhängen", color = Onyx.textDim, fontSize = 13.sp)
                }
                Switch(autoplay, onCheckedChange = { autoplay = it; vm.setAutoplay(it) }, colors = SwitchDefaults.colors(checkedTrackColor = accent))
            }

            var diag by remember { mutableStateOf(Diag.isEnabled(vm.app)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Fehlerdaten senden", color = Onyx.text)
                    Text("Fehlermeldungen an den Playtube-Server, damit Fehler behoben werden. Ohne Cookies, Passwörter und Songtitel; angemeldet mit Playtube-Konto auch dein Kontoname. 30 Tage gespeichert.", color = Onyx.textDim, fontSize = 13.sp)
                    TextButton(onClick = { vm.sendDiagNow() }) { Text("Jetzt senden", color = accent) }
                }
                Switch(diag, onCheckedChange = { diag = it; Diag.setEnabled(vm.app, it) }, colors = SwitchDefaults.colors(checkedTrackColor = accent))
            }

            val activity = LocalContext.current as? Activity
            var discord by remember { mutableStateOf(DiscordPresence.isEnabled(vm.app)) }
            var linked by remember { mutableStateOf(DiscordPresence.isLinked(vm.app)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Discord-Status", color = Onyx.text)
                    Text("Zeigt in Discord, was du hörst. Geht an die Discord-App auf diesem Handy (installiert und angemeldet). Klappt das nicht: Discord-Konto verknüpfen.", color = Onyx.textDim, fontSize = 13.sp)
                    if (discord && activity != null) {
                        if (linked) TextButton(onClick = { DiscordPresence.unlink(vm.app); linked = false }) { Text("Discord-Verknüpfung lösen", color = accent) }
                        else TextButton(onClick = { DiscordPresence.link(activity) }) { Text("Discord-Konto verknüpfen", color = accent) }
                    }
                }
                Switch(discord, onCheckedChange = { on ->
                    discord = on
                    activity?.let { DiscordPresence.setEnabled(it, on) }
                }, colors = SwitchDefaults.colors(checkedTrackColor = accent))
            }

            val count = vm.app.downloads.store.items.collectAsState().value.size
            Text("Downloads: $count Songs, ${formatBytes(vm.app.downloads.store.totalBytes())}", color = Onyx.textDim, fontSize = 13.sp)
            Text("Playtube Onyx ${BuildConfig.VERSION_NAME} · nicht verbunden mit Google oder YouTube", color = Onyx.textFaint, fontSize = 12.sp)
        }
    }
}

/** Playtube-Konto im Sync-Bereich: Abmelden und Konto löschen. */
@Composable
private fun AccountRow(vm: MainViewModel) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Playtube-Konto", color = Onyx.textDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = { vm.accountLogout() }) { Text("Abmelden", color = accent, fontSize = 13.sp) }
        TextButton(onClick = { vm.openAccount(AccountMode.DELETE, afterSync = true) }) { Text("Konto löschen", color = Onyx.error, fontSize = 13.sp) }
    }
}

/** Frage beim ersten Start (wie Onyx Desktop): vorher wird nichts gesendet. */
@Composable
private fun DiagQuestion(vm: MainViewModel) {
    AlertDialog(
        onDismissRequest = {},
        containerColor = Onyx.panel,
        title = { Text("Fehlerdaten senden?", color = Onyx.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Onyx kann Fehlermeldungen an den Playtube-Server schicken, damit Abstürze und Fehler schneller behoben werden.", color = Onyx.text)
                Text(
                    "Gesendet werden: Fehlermeldungen, App-Version, Android-Version, Gerätemodell und eine zufällige Installations-Nummer. " +
                        "Bist du mit einem Playtube-Konto angemeldet, auch dein Kontoname.\n" +
                        "Nicht gesendet: Cookies, Passwörter, E-Mail-Adressen, Songtitel, Video-IDs.\n" +
                        "Berichte werden nach 30 Tagen gelöscht. Ändern kannst du es jederzeit in den Einstellungen.",
                    color = Onyx.textDim, fontSize = 13.sp,
                )
            }
        },
        confirmButton = { TextButton(onClick = { vm.answerDiag(true) }) { Text("Senden erlauben", color = accent) } },
        dismissButton = { TextButton(onClick = { vm.answerDiag(false) }) { Text("Nicht senden", color = Onyx.textDim) } },
    )
}
