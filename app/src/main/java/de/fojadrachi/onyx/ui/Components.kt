package de.fojadrachi.onyx.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import de.fojadrachi.onyx.download.DownloadState
import de.fojadrachi.onyx.innertube.Album
import de.fojadrachi.onyx.innertube.Artist
import de.fojadrachi.onyx.innertube.MusicItem
import de.fojadrachi.onyx.innertube.PlaylistRef
import de.fojadrachi.onyx.innertube.Section
import de.fojadrachi.onyx.innertube.Song

fun formatTime(sec: Int): String {
    if (sec <= 0) return ""
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.0f MB".format(b / (1L shl 20).toDouble())
    else -> "%.0f KB".format(b / 1024.0)
}

@Composable
fun Cover(url: Any?, size: Dp, shape: Shape = RoundedCornerShape(8.dp), icon: ImageVector = Icons.Filled.MusicNote) {
    Box(Modifier.size(size).clip(shape).background(Onyx.surface), contentAlignment = Alignment.Center) {
        if (url == null) Icon(icon, null, tint = Onyx.textFaint)
        else AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** Aktionen an einem Song. */
class SongActions(
    val play: () -> Unit,
    val playNext: () -> Unit,
    val enqueue: () -> Unit,
    val download: () -> Unit,
    val removeDownload: () -> Unit,
    val radio: () -> Unit,
    val artist: (() -> Unit)?,
    val album: (() -> Unit)?,
)

@Composable
fun SongRow(
    song: Song,
    actions: SongActions,
    downloaded: Boolean,
    state: DownloadState?,
    playing: Boolean = false,
    number: Int? = null,
    note: String? = null,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = actions.play).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Text("$number", color = Onyx.textFaint, fontSize = 13.sp, modifier = Modifier.width(30.dp))
        }
        Cover(song.thumbnail, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title, color = if (playing) accent else Onyx.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (playing) FontWeight.SemiBold else FontWeight.Normal,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                DownloadBadge(downloaded, state)
                val sub = listOfNotNull(song.artist.ifEmpty { null }, note, formatTime(song.duration).ifEmpty { null }).joinToString(" · ")
                Text(sub, color = Onyx.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Mehr", tint = Onyx.textDim) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MenuItem("Als Nächstes spielen", Icons.AutoMirrored.Filled.QueueMusic) { menu = false; actions.playNext() }
                MenuItem("Zur Warteschlange", Icons.AutoMirrored.Filled.PlaylistAdd) { menu = false; actions.enqueue() }
                MenuItem("Radio starten", Icons.Filled.Radio) { menu = false; actions.radio() }
                if (downloaded) MenuItem("Download entfernen", Icons.Filled.Delete) { menu = false; actions.removeDownload() }
                else if (state == null || state is DownloadState.Failed) MenuItem("Herunterladen", Icons.Filled.Download) { menu = false; actions.download() }
                actions.artist?.let { a -> MenuItem("Zum Künstler", Icons.Filled.Person) { menu = false; a() } }
                actions.album?.let { a -> MenuItem("Zum Album", Icons.Filled.Album) { menu = false; a() } }
            }
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

@Composable
fun DownloadBadge(downloaded: Boolean, state: DownloadState?) {
    val mod = Modifier.padding(end = 4.dp).size(14.dp)
    when {
        downloaded -> Icon(Icons.Filled.CheckCircle, "Heruntergeladen", tint = accent, modifier = mod)
        state is DownloadState.Running -> CircularProgressIndicator(
            progress = { state.progress / 100f }, modifier = mod, strokeWidth = 2.dp, color = accent, trackColor = Onyx.track,
        )
        state is DownloadState.Queued -> CircularProgressIndicator(modifier = mod, strokeWidth = 2.dp, color = Onyx.textDim)
        state is DownloadState.Failed -> Icon(Icons.Filled.ErrorOutline, "Download fehlgeschlagen", tint = Onyx.textFaint, modifier = mod)
    }
}

@Composable
fun ItemCard(item: MusicItem, onClick: () -> Unit) {
    val round = item is Artist
    Column(Modifier.width(148.dp).clickable(onClick = onClick).padding(6.dp)) {
        Cover(
            item.thumbnail, 136.dp,
            shape = if (round) CircleShape else RoundedCornerShape(10.dp),
            icon = when (item) {
                is Artist -> Icons.Filled.Person
                is Album -> Icons.Filled.Album
                else -> Icons.Filled.MusicNote
            },
        )
        Spacer(Modifier.height(8.dp))
        Text(item.title, color = Onyx.text, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        val sub = when (item) {
            is Song -> item.artist
            is Album -> item.subtitle
            is Artist -> item.subtitle
            is PlaylistRef -> item.subtitle
        }
        if (sub.isNotEmpty()) Text(sub, color = Onyx.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
    }
}

/** Zeile für Alben, Künstler und Playlists in Listen. */
@Composable
fun ItemRow(item: MusicItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(
            item.thumbnail, 56.dp,
            shape = if (item is Artist) CircleShape else RoundedCornerShape(8.dp),
            icon = if (item is Artist) Icons.Filled.Person else Icons.Filled.Album,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, color = Onyx.text, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            val sub = when (item) {
                is Album -> item.subtitle
                is Artist -> item.subtitle
                is PlaylistRef -> item.subtitle
                is Song -> item.artist
            }
            if (sub.isNotEmpty()) Text(sub, color = Onyx.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun SectionTitle(title: String) {
    Text(
        title, color = Onyx.text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
fun Carousel(section: Section, onOpen: (MusicItem) -> Unit) {
    if (section.title.isNotEmpty()) SectionTitle(section.title)
    LazyRow(contentPadding = PaddingValues(horizontal = 10.dp)) {
        items(section.items, key = { keyOf(it) }) { ItemCard(it) { onOpen(it) } }
    }
}

fun keyOf(item: MusicItem): String = when (item) {
    is Song -> "s:" + item.id
    is Album -> "a:" + item.browseId
    is Artist -> "r:" + item.browseId
    is PlaylistRef -> "p:" + item.browseId
}

@Composable
fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { content() }
}

@Composable
fun Loading() = Centered { CircularProgressIndicator(color = accent) }

@Composable
fun ErrorBox(message: String, retry: () -> Unit) = Centered {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(message, color = Onyx.textDim)
        Button(onClick = retry, colors = ButtonDefaults.buttonColors(containerColor = Onyx.surfaceHover, contentColor = Onyx.text)) {
            Text("Nochmal versuchen")
        }
    }
}
