package de.fojadrachi.onyx.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.fojadrachi.onyx.pc.PcDevice
import de.fojadrachi.onyx.pc.PcProtocol
import de.fojadrachi.onyx.pc.PcState

/** Mini-Player, während der PC gesteuert wird. */
@Composable
fun PcMiniPlayer(vm: MainViewModel, device: PcDevice, st: PcState?) {
    Column(Modifier.fillMaxWidth().background(Onyx.surface).clickable { vm.playerOpen = true }) {
        LinearProgressIndicator(
            progress = { if (st != null && st.duration > 0) (st.position / st.duration).toFloat().coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(2.dp), color = accent, trackColor = Onyx.track,
        )
        Row(Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(st?.thumbnail?.ifEmpty { null }, 44.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(st?.title?.ifEmpty { null } ?: "Nichts läuft", color = Onyx.text, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Computer, null, tint = accent, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(device.name, color = accent, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = { vm.app.pc.command("play_pause") }) {
                Icon(if (st?.playing == true) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Abspielen/Pause", tint = Onyx.text)
            }
            IconButton(onClick = { vm.app.pc.command("next") }) { Icon(Icons.Filled.SkipNext, "Weiter", tint = Onyx.text) }
        }
    }
}

/** Großer Player, während der PC gesteuert wird: Titel, Cover, Fortschritt und Lautstärke des PCs. */
@Composable
fun PcFullPlayer(vm: MainViewModel, device: PcDevice, st: PcState?) {
    val pc = vm.app.pc
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var volDragging by remember { mutableStateOf(false) }
    var volValue by remember { mutableFloatStateOf(0f) }
    Column(Modifier.fillMaxSize().background(Onyx.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.playerOpen = false }) { Icon(Icons.Filled.KeyboardArrowDown, "Schließen", tint = Onyx.text) }
            Text("Steuert ${device.name}", color = accent, fontSize = 13.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = { vm.devicesOpen = true }) { Icon(Icons.Filled.Devices, "Geräte", tint = accent) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                coil.compose.AsyncImage(
                    st?.thumbnail?.ifEmpty { null }, null,
                    Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(Onyx.surface),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            }
        }
        Column(Modifier.padding(horizontal = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(st?.title?.ifEmpty { null } ?: "Am PC läuft nichts", color = Onyx.text, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(st?.artist.orEmpty(), color = Onyx.textDim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { pc.command("like") }, enabled = st?.hasTrack == true) {
                    Icon(if (st?.liked == true) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Lieblingssong am PC", tint = if (st?.liked == true) accent else Onyx.text)
                }
            }
            val dur = st?.duration ?: 0.0
            val pos = st?.position ?: 0.0
            Slider(
                value = if (dragging) dragValue else if (dur > 0) (pos / dur).toFloat().coerceIn(0f, 1f) else 0f,
                onValueChange = { dragging = true; dragValue = it },
                onValueChangeFinished = { pc.seekTo(dragValue * dur); dragging = false },
                enabled = dur > 0,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Onyx.track),
            )
            Row {
                Text(formatTime((if (dragging) dragValue * dur else pos).toInt()).ifEmpty { "0:00" }, color = Onyx.textDim, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text(formatTime(dur.toInt()), color = Onyx.textDim, fontSize = 12.sp)
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { pc.command("shuffle") }) {
                    Icon(Icons.Filled.Shuffle, "Zufall", tint = if ((st?.shuffleMode ?: 0) > 0) accent else Onyx.textDim)
                }
                IconButton(onClick = { pc.command("previous") }) { Icon(Icons.Filled.SkipPrevious, "Zurück", tint = Onyx.text, modifier = Modifier.size(36.dp)) }
                Box(
                    Modifier.size(68.dp).clip(CircleShape).background(accent).clickable { pc.command("play_pause") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (st?.playing == true) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Abspielen/Pause", tint = Onyx.onAccent, modifier = Modifier.size(38.dp))
                }
                IconButton(onClick = { pc.command("next") }) { Icon(Icons.Filled.SkipNext, "Weiter", tint = Onyx.text, modifier = Modifier.size(36.dp)) }
                IconButton(onClick = { pc.command("repeat") }) {
                    Icon(
                        if (st?.repeatMode == "ONE") Icons.Filled.RepeatOne else Icons.Filled.Repeat, "Wiederholen",
                        tint = if ((st?.repeatMode ?: "NONE") != "NONE") accent else Onyx.textDim,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.VolumeDown, null, tint = Onyx.textDim)
                Slider(
                    value = if (volDragging) volValue else (st?.volume ?: 0) / 100f,
                    onValueChange = { volDragging = true; volValue = it },
                    onValueChangeFinished = { pc.setVolume((volValue * 100).toInt()); volDragging = false },
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Onyx.track),
                )
                Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = Onyx.textDim)
            }
            Spacer(Modifier.height(48.dp))
        }
    }
}

/** Geräteauswahl wie bei Spotify: dieses Handy oder ein Onyx-PC im WLAN. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesSheet(vm: MainViewModel) {
    val pc = vm.app.pc
    val selected by pc.selected.collectAsState()
    val found by pc.found.collectAsState()
    val scanning by pc.scanning.collectAsState()
    var manualIp by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { pc.scan() }

    ModalBottomSheet(onDismissRequest = { vm.devicesOpen = false }, containerColor = Onyx.panel) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Geräte", color = Onyx.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (scanning) CircularProgressIndicator(Modifier.size(20.dp), color = accent, strokeWidth = 2.dp)
                else TextButton(onClick = { pc.scan() }) { Text("Suchen", color = accent) }
            }
            DeviceRow(Icons.Filled.PhoneAndroid, "Dieses Handy", null, selected == null) {
                pc.disconnect()
                vm.devicesOpen = false
            }
            for (d in found) {
                DeviceRow(Icons.Filled.Computer, d.name, d.host, selected?.name == d.name) { choosePc(vm, d) }
            }
            if (!scanning && found.isEmpty()) {
                Text(
                    "Kein PC gefunden. Am PC in Onyx unter Einstellungen › Handy-Steuerung einschalten. Handy und PC müssen im selben WLAN und mit demselben Playtube-Konto angemeldet sein.",
                    color = Onyx.textDim, fontSize = 13.sp,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    manualIp, { manualIp = it.trim() }, Modifier.weight(1f), singleLine = true,
                    label = { Text("IP-Adresse des PCs (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                TextButton(onClick = {
                    choosePc(vm, PcDevice(manualIp, manualIp, PcProtocol.DEFAULT_PORT))
                }, enabled = manualIp.isNotEmpty()) { Text("Verbinden", color = accent) }
            }
        }
    }
}

/** PC wählen; ohne Playtube-Konto erst die Anmeldung öffnen (der PC lässt nur dasselbe Konto zu). */
private fun choosePc(vm: MainViewModel, device: PcDevice) {
    vm.devicesOpen = false
    if (!vm.app.account.signedIn) {
        vm.app.events.tryEmit(de.fojadrachi.onyx.pc.PcRemote.NEED_ACCOUNT)
        vm.openAccount(AccountMode.LOGIN, afterSync = false)
        return
    }
    vm.pausePhone()
    vm.app.pc.select(device)
}

@Composable
private fun DeviceRow(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, info: String?, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).background(if (active) Onyx.surface else Onyx.panel).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (active) accent else Onyx.text)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = if (active) accent else Onyx.text, fontWeight = FontWeight.Medium)
            if (info != null) Text(info, color = Onyx.textDim, fontSize = 12.sp)
        }
    }
}
