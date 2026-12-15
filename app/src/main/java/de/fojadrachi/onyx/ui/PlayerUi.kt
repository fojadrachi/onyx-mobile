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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import de.fojadrachi.onyx.innertube.Song
import kotlinx.coroutines.delay

/** Position und Länge des laufenden Songs, alle 0,5 s aktualisiert. */
@Composable
private fun rememberProgress(vm: MainViewModel): Pair<Long, Long> {
    var pos by remember { mutableLongStateOf(0) }
    var dur by remember { mutableLongStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            pos = vm.player.positionMs
            dur = vm.player.durationMs
            delay(500)
        }
    }
    return pos to dur
}

@Composable
fun MiniPlayer(vm: MainViewModel) {
    val st by vm.player.state.collectAsState()
    val song = st.current ?: return
    val (pos, dur) = rememberProgress(vm)
    Column(Modifier.fillMaxWidth().background(Onyx.surface).clickable { vm.playerOpen = true }) {
        LinearProgressIndicator(
            progress = { if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(2.dp), color = accent, trackColor = Onyx.track,
        )
        Row(Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(song.thumbnail, 44.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, color = Onyx.text, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                Text(song.artist, color = Onyx.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (vm.sync.ui.collectAsState().value != null) Icon(Icons.Filled.Groups, "Im Sync", tint = accent, modifier = Modifier.padding(end = 4.dp))
            PlayPause(st.playing, st.buffering, 44, vm::toggle)
            IconButton(onClick = vm::next) { Icon(Icons.Filled.SkipNext, "Weiter", tint = Onyx.text) }
        }
    }
}

@Composable
private fun PlayPause(playing: Boolean, buffering: Boolean, size: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(if (size > 50) accent else Onyx.surface).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (size > 50) Onyx.onAccent else Onyx.text
        if (buffering) CircularProgressIndicator(Modifier.size((size * 0.5).dp), color = tint, strokeWidth = 2.dp)
        else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Abspielen", tint = tint, modifier = Modifier.size((size * 0.55).dp))
    }
}

@Composable
fun FullPlayer(vm: MainViewModel, info: ListInfo) {
    val st by vm.player.state.collectAsState()
    val syncUi by vm.sync.ui.collectAsState()
    val song = st.current
    var showQueue by remember { mutableStateOf(false) }
    val (pos, dur) = rememberProgress(vm)
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }

    Column(Modifier.fillMaxSize().background(Onyx.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.playerOpen = false }) { Icon(Icons.Filled.KeyboardArrowDown, "Schließen", tint = Onyx.text) }
            Text(
                if (syncUi != null) "Sync ${syncUi?.code?.let { de.fojadrachi.onyx.sync.SyncLogic.prettyCode(it) }}" else "Wird gespielt",
                color = Onyx.textDim, fontSize = 13.sp, modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { vm.devicesOpen = true }) { Icon(Icons.Filled.Devices, "Geräte (PC steuern)", tint = Onyx.text) }
            IconButton(onClick = { vm.syncOpen = true }) { Icon(Icons.Filled.Groups, "Sync", tint = if (syncUi != null) accent else Onyx.text) }
            IconButton(onClick = { showQueue = !showQueue }) {
                Icon(if (showQueue) Icons.Filled.KeyboardArrowUp else Icons.AutoMirrored.Filled.QueueMusic, "Warteschlange", tint = if (showQueue) accent else Onyx.text)
            }
        }
        if (song == null) {
            Centered { Text("Nichts in der Warteschlange", color = Onyx.textDim) }
            return@Column
        }
        if (showQueue) {
            QueueList(vm, info, Modifier.weight(1f))
        } else {
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                    coil.compose.AsyncImage(
                        info.downloaded[song.id]?.let { vm.app.downloads.store.cover(song.id) } ?: song.thumbnail?.let(::bigCover), null,
                        Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(Onyx.surface),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                }
            }
        }
        Column(Modifier.padding(horizontal = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(song.title, color = Onyx.text, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, color = Onyx.textDim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val isLiked = song.id in vm.liked
                IconButton(onClick = { vm.toggleLike(song) }) {
                    Icon(
                        if (isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        if (isLiked) "Aus Lieblingssongs entfernen" else "Zu Lieblingssongs hinzufügen",
                        tint = if (isLiked) accent else Onyx.text,
                    )
                }
                val done = info.downloaded.containsKey(song.id)
                IconButton(onClick = { if (done) vm.removeDownload(song.id) else vm.download(listOf(song)) }) {
                    if (!done && info.active[song.id] != null) DownloadBadge(false, info.active[song.id])
                    else Icon(if (done) Icons.Filled.DownloadDone else Icons.Filled.Download, if (done) "Download entfernen" else "Herunterladen", tint = if (done) accent else Onyx.text)
                }
            }
            Slider(
                value = if (dragging) dragValue else if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
                onValueChange = { dragging = true; dragValue = it },
                onValueChangeFinished = { vm.seekTo((dragValue * dur).toLong()); dragging = false },
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Onyx.track),
            )
            Row {
                Text(formatTime(((if (dragging) dragValue * dur else pos.toFloat()) / 1000).toInt()).ifEmpty { "0:00" }, color = Onyx.textDim, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text(formatTime((dur / 1000).toInt()), color = Onyx.textDim, fontSize = 12.sp)
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
            ) {
                val inSync = syncUi != null
                IconButton(onClick = { vm.player.setShuffle(!st.shuffle) }, enabled = !inSync) {
                    Icon(Icons.Filled.Shuffle, "Zufall", tint = if (st.shuffle && !inSync) accent else Onyx.textDim)
                }
                IconButton(onClick = vm::previous) { Icon(Icons.Filled.SkipPrevious, "Zurück", tint = Onyx.text, modifier = Modifier.size(36.dp)) }
                PlayPause(st.playing, st.buffering, 68, vm::toggle)
                IconButton(onClick = vm::next) { Icon(Icons.Filled.SkipNext, "Weiter", tint = Onyx.text, modifier = Modifier.size(36.dp)) }
                IconButton(onClick = vm.player::cycleRepeat, enabled = !inSync) {
                    Icon(
                        if (st.repeat == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat, "Wiederholen",
                        tint = if (st.repeat != Player.REPEAT_MODE_OFF && !inSync) accent else Onyx.textDim,
                    )
                }
            }
            Spacer(Modifier.height(72.dp))
        }
    }
}

/** Google-Bilder in großer Auflösung, YouTube-Vorschaubilder unverändert. */
fun bigCover(url: String): String = url.replace(Regex("""=w\d+-h\d+"""), "=w1080-h1080")

@Composable
private fun QueueList(vm: MainViewModel, info: ListInfo, modifier: Modifier) {
    val st by vm.player.state.collectAsState()
    val syncUi by vm.sync.ui.collectAsState()
    val entries: List<Pair<Song, String?>> = if (syncUi != null) vm.syncSongs().map { (s, by) -> s to by.ifEmpty { null }?.let { "von $it" } }
    else st.queue.map { it to null }
    val current = if (syncUi != null) 0 else st.index
    LazyColumn(modifier) {
        itemsIndexed(entries, key = { i, e -> "$i-${e.first.id}" }) { i, (s, note) ->
            Row(
                Modifier.fillMaxWidth().clickable { vm.queueJump(i) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(s.thumbnail, 44.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.title, color = if (i == current) accent else Onyx.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (i == current) FontWeight.SemiBold else FontWeight.Normal)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DownloadBadge(info.downloaded.containsKey(s.id), info.active[s.id])
                        Text(listOfNotNull(s.artist, note).joinToString(" · "), color = Onyx.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (i > current) {
                    IconButton(onClick = { vm.queueMove(i, i - 1) }, enabled = i - 1 > current) {
                        Icon(Icons.Filled.KeyboardArrowUp, "Nach oben", tint = Onyx.textDim)
                    }
                }
                if (i != current) IconButton(onClick = { vm.queueRemove(i) }) { Icon(Icons.Filled.Close, "Entfernen", tint = Onyx.textDim) }
            }
        }
    }
}
