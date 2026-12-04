package de.fojadrachi.onyx.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import de.fojadrachi.onyx.data.Playlist
import de.fojadrachi.onyx.data.Track

/** Aktionen, die die Oberfläche auslöst; die Activity setzt sie um. */
interface Actions {
    fun signIn()
    fun signOut()
    fun refresh()
    fun open(p: Playlist)
    fun openLikes()
    fun close()
    fun dismissError()
    fun play(track: Track?, playlist: Playlist)
}

@Composable
fun OnyxApp(state: UiState, actions: Actions) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.error) {
        val msg = state.error ?: return@LaunchedEffect
        snackbar.showSnackbar(msg)
        actions.dismissError()
    }
    Scaffold(
        containerColor = Onyx.bg,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                !state.signedIn -> LoginScreen(state.busy, actions)
                state.open != null -> PlaylistScreen(state, state.open, actions)
                else -> LibraryScreen(state, actions)
            }
        }
    }
}

@Composable
private fun LoginScreen(busy: Boolean, actions: Actions) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(96.dp).clip(RoundedCornerShape(24.dp)).background(Onyx.surface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.MusicNote, null, tint = Onyx.accent, modifier = Modifier.size(52.dp))
        }
        Spacer(Modifier.height(24.dp))
        Text("Playtube Onyx", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Onyx.text)
        Spacer(Modifier.height(8.dp))
        Text(
            "Melde dich mit Google an, um deine Playlists aus YouTube Music zu sehen.",
            color = Onyx.textDim,
            fontSize = 15.sp,
        )
        Spacer(Modifier.height(32.dp))
        Button(
            onClick = actions::signIn,
            enabled = !busy,
            colors = ButtonDefaults.buttonColors(containerColor = Onyx.accent, contentColor = Onyx.onAccent),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Onyx.onAccent, strokeWidth = 2.dp)
            else Text("Mit Google anmelden", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryScreen(state: UiState, actions: Actions) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text("Deine Playlists", fontWeight = FontWeight.Bold)
                    val who = state.channel?.title ?: state.email
                    if (who != null) Text(who, fontSize = 13.sp, color = Onyx.textDim)
                }
            },
            navigationIcon = {
                val avatar = state.channel?.thumbnail
                if (avatar != null) {
                    AsyncImage(
                        avatar, null,
                        Modifier.padding(start = 12.dp, end = 4.dp).size(36.dp).clip(CircleShape),
                    )
                }
            },
            actions = {
                IconButton(onClick = actions::refresh) { Icon(Icons.Filled.Refresh, "Neu laden") }
                IconButton(onClick = actions::signOut) { Icon(Icons.AutoMirrored.Filled.Logout, "Abmelden") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Onyx.bg),
        )
        PullToRefreshBox(
            isRefreshing = state.loadingPlaylists,
            onRefresh = actions::refresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (state.channel?.likesPlaylistId != null) {
                    item(key = "likes") {
                        Row(
                            Modifier.fillMaxWidth().clickable(onClick = actions::openLikes)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconTile(Icons.Filled.Favorite)
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text("Videos, die ich mag", color = Onyx.text, fontWeight = FontWeight.Medium)
                                Text("Automatische Playlist", color = Onyx.textDim, fontSize = 13.sp)
                            }
                        }
                    }
                }
                items(state.playlists, key = { it.id }) { p -> PlaylistRow(p) { actions.open(p) } }
                if (!state.loadingPlaylists && state.playlists.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            "Keine Playlists gefunden.",
                            color = Onyx.textDim,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IconTile(icon: ImageVector) {
    Box(
        Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).background(Onyx.surface),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Onyx.accent) }
}

@Composable
private fun Cover(url: String?, size: Int = 56) {
    if (url == null) {
        Box(
            Modifier.size(size.dp).clip(RoundedCornerShape(10.dp)).background(Onyx.surface),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.MusicNote, null, tint = Onyx.textFaint) }
    } else {
        AsyncImage(
            url, null,
            Modifier.size(size.dp).clip(RoundedCornerShape(10.dp)).background(Onyx.surface),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun PlaylistRow(p: Playlist, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(p.thumbnail)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, color = Onyx.text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${p.itemCount} Songs · ${privacyLabel(p.privacy)}",
                color = Onyx.textDim, fontSize = 13.sp, maxLines = 1,
            )
        }
    }
}

private fun privacyLabel(p: String) = when (p) {
    "public" -> "Öffentlich"
    "unlisted" -> "Nicht gelistet"
    "private" -> "Privat"
    else -> "Playlist"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistScreen(state: UiState, playlist: Playlist, actions: Actions) {
    BackHandler(onBack = actions::close)
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(playlist.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = actions::close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Onyx.bg),
        )
        if (state.loadingTracks) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Onyx.accent)
            }
            return
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "header") {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(playlist.thumbnail ?: state.tracks.firstOrNull { it.available }?.thumbnail, 96)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${state.tracks.size} Songs", color = Onyx.textDim)
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { actions.play(null, playlist) },
                            enabled = state.tracks.any { it.available },
                            colors = ButtonDefaults.buttonColors(containerColor = Onyx.accent, contentColor = Onyx.onAccent),
                        ) {
                            Icon(Icons.Filled.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text("In YouTube Music abspielen")
                        }
                    }
                }
            }
            itemsIndexed(state.tracks, key = { i, t -> "$i-${t.videoId}" }) { i, t ->
                TrackRow(i + 1, t) { actions.play(t, playlist) }
            }
            if (state.tracks.isEmpty()) {
                item(key = "empty") {
                    Text("Diese Playlist ist leer.", color = Onyx.textDim, modifier = Modifier.padding(24.dp))
                }
            }
        }
    }
}

@Composable
private fun TrackRow(number: Int, t: Track, onClick: () -> Unit) {
    val alpha = if (t.available) 1f else 0.4f
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = t.available, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$number", color = Onyx.textFaint.copy(alpha = alpha), fontSize = 13.sp,
            modifier = Modifier.width(32.dp),
        )
        Cover(t.thumbnail, 48)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.title, color = Onyx.text.copy(alpha = alpha), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (t.available) t.artist else "Nicht verfügbar",
                color = Onyx.textDim.copy(alpha = alpha), fontSize = 13.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
