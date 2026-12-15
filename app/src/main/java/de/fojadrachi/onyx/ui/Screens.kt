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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.fojadrachi.onyx.download.DownloadState
import de.fojadrachi.onyx.download.Downloaded
import de.fojadrachi.onyx.innertube.ArtistPage
import de.fojadrachi.onyx.innertube.CollectionPage
import de.fojadrachi.onyx.innertube.Section
import de.fojadrachi.onyx.innertube.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Was die Listen über Downloads und den laufenden Song wissen müssen. */
data class ListInfo(
    val downloaded: Map<String, Downloaded>,
    val active: Map<String, DownloadState>,
    val playingId: String?,
)

fun songActions(vm: MainViewModel, song: Song, list: List<Song>, index: Int, single: Boolean = false) = SongActions(
    play = { if (single) vm.play(listOf(song), radio = true) else vm.play(list, index) },
    playNext = { vm.playNext(song) },
    enqueue = { vm.enqueue(listOf(song)) },
    download = { vm.download(listOf(song)) },
    removeDownload = { vm.removeDownload(song.id) },
    radio = { vm.play(listOf(song), radio = true) },
    artist = song.artistId?.let { id -> { vm.push(Route.ArtistPage(id, song.artist)) } },
    album = song.albumId?.let { id -> { vm.push(Route.Collection(id, song.album.orEmpty())) } },
)

private fun LazyListScope.songList(vm: MainViewModel, songs: List<Song>, info: ListInfo, single: Boolean, numbered: Boolean = false, keyPrefix: String = "") {
    itemsIndexed(songs, key = { i, s -> "$keyPrefix$i-${s.id}" }) { i, s ->
        SongRow(
            s, songActions(vm, s, songs, i, single), info.downloaded.containsKey(s.id), info.active[s.id],
            playing = s.id == info.playingId, number = if (numbered) i + 1 else null,
        )
    }
}

/** Abschnitte: Songs als Liste, alles andere als Karussell. */
private fun LazyListScope.sections(vm: MainViewModel, sections: List<Section>, info: ListInfo) {
    sections.forEachIndexed { si, sec ->
        val songs = sec.items.filterIsInstance<Song>()
        if (songs.size == sec.items.size && sec.title != "Videos" && sec.title != "Top-Ergebnis") {
            item(key = "t$si") { SectionTitle(sec.title.ifEmpty { "Songs" }) }
            songList(vm, songs.take(20), info, single = true, keyPrefix = "s$si-")
        } else if (sec.title == "Top-Ergebnis") {
            item(key = "t$si") { SectionTitle(sec.title) }
            items(sec.items, key = { "top-" + keyOf(it) }) { it ->
                if (it is Song) SongRow(it, songActions(vm, it, listOf(it), 0, true), info.downloaded.containsKey(it.id), info.active[it.id], it.id == info.playingId)
                else ItemRow(it) { vm.open(it) }
            }
        } else {
            item(key = "c$si") { Carousel(sec) { vm.open(it) } }
        }
    }
}

@Composable
fun Header(title: String, vm: MainViewModel, logo: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title, color = Onyx.text, fontSize = 26.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).then(if (logo) Modifier.clickable { vm.logoTapped() } else Modifier),
        )
        HeaderButtons(vm)
    }
}

// ---------------------------------------------------------------------- Start

@Composable
fun HomeScreen(vm: MainViewModel, info: ListInfo, onLogin: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "h") { Header("Playtube Onyx", vm, logo = true) }
        if (!vm.loggedIn) item(key = "login") { LoginHint(onLogin) }
        when (val h = vm.home) {
            Load.Loading -> item(key = "l") { Loading() }
            is Load.Error -> item(key = "e") { ErrorBox(h.message, vm::loadHome) }
            is Load.Ready -> {
                if (h.value.isEmpty()) item(key = "empty") {
                    Centered { Text("Hier gibt es noch nichts. Melde dich an oder such nach Musik.", color = Onyx.textDim) }
                }
                sections(vm, h.value, info)
            }
        }
    }
}

@Composable
fun LoginHint(onLogin: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(16.dp).background(Onyx.surface, RoundedCornerShape(14.dp)).padding(16.dp),
    ) {
        Text("Mit Google anmelden", color = Onyx.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Spacer(Modifier.height(4.dp))
        Text("Für deine Bibliothek, Lieblingssongs und eine persönliche Startseite.", color = Onyx.textDim, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        Button(onClick = onLogin, colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Onyx.onAccent)) {
            Text("Anmelden")
        }
    }
}

// ---------------------------------------------------------------------- Suche

@Composable
fun SearchScreen(vm: MainViewModel, info: ListInfo) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "h") { Header("Suche", vm) }
        item(key = "field") {
            OutlinedTextField(
                value = vm.query,
                onValueChange = { vm.query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text("Songs, Alben, Künstler oder Sync-Link") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (vm.query.isNotEmpty()) IconButton(onClick = { vm.query = "" }) { Icon(Icons.Filled.Clear, "Leeren") }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.submitSearch() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent, unfocusedBorderColor = Onyx.line,
                    focusedContainerColor = Onyx.surface, unfocusedContainerColor = Onyx.surface,
                ),
            )
        }
        when (val s = vm.search) {
            null -> item(key = "hint") { Centered { Text("Nur Musik aus YouTube Music: Songs, Alben, Künstler und Playlists.", color = Onyx.textDim) } }
            Load.Loading -> item(key = "l") { Loading() }
            is Load.Error -> item(key = "e") { ErrorBox(s.message, vm::submitSearch) }
            is Load.Ready -> {
                if (s.value.isEmpty()) item(key = "none") { Centered { Text("Keine Treffer", color = Onyx.textDim) } }
                sections(vm, s.value, info)
            }
        }
    }
}

// ---------------------------------------------------------------------- Bibliothek

@Composable
fun LibraryScreen(vm: MainViewModel, onLogin: () -> Unit) {
    var filter by rememberSaveable { mutableStateOf(0) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "h") { Header("Bibliothek", vm) }
        if (!vm.loggedIn) {
            item(key = "login") { LoginHint(onLogin) }
            return@LazyColumn
        }
        item(key = "chips") {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Playlists", "Alben", "Künstler").forEachIndexed { i, t ->
                    FilterChip(
                        selected = filter == i, onClick = { filter = i }, label = { Text(t) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent, selectedLabelColor = Onyx.onAccent),
                    )
                }
            }
        }
        when (val l = vm.library) {
            Load.Loading -> item(key = "l") { Loading() }
            is Load.Error -> item(key = "e") { ErrorBox(l.message, vm::loadLibrary) }
            is Load.Ready -> when (filter) {
                0 -> {
                    item(key = "lm") {
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.push(Route.Collection("VLLM", "Lieblingssongs")) }
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                                Cover(null, 56.dp, icon = Icons.Filled.Favorite)
                            }
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text("Lieblingssongs", color = Onyx.text, fontWeight = FontWeight.Medium)
                                Text("Automatische Playlist", color = Onyx.textDim, fontSize = 13.sp)
                            }
                        }
                    }
                    items(l.value.playlists.filter { it.browseId != "VLLM" }, key = { "p" + it.browseId }) { ItemRow(it) { vm.open(it) } }
                }
                1 -> items(l.value.albums, key = { "a" + it.browseId }) { ItemRow(it) { vm.open(it) } }
                else -> items(l.value.artists, key = { "r" + it.browseId }) { ItemRow(it) { vm.open(it) } }
            }
        }
        item(key = "logout") {
            Centered { TextButton(onClick = vm::logout) { Text("Abmelden", color = Onyx.textDim) } }
        }
    }
}

// ---------------------------------------------------------------------- Downloads

@Composable
fun DownloadsScreen(vm: MainViewModel, info: ListInfo) {
    val songs = info.downloaded.values.sortedByDescending { it.addedAt }.map { it.song }
    val running = info.active.filterKeys { it !in info.downloaded }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "h") { Header("Downloads", vm) }
        item(key = "sum") {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${songs.size} Songs · ${formatBytes(info.downloaded.values.sumOf { it.size })}" +
                        if (running.isNotEmpty()) " · ${running.size} laden" else "",
                    color = Onyx.textDim, modifier = Modifier.weight(1f),
                )
                if (songs.isNotEmpty()) PlayButtons(onPlay = { vm.play(songs) }, onShuffle = { vm.play(songs, shuffle = true) })
            }
        }
        if (songs.isEmpty() && running.isEmpty()) item(key = "empty") {
            Centered { Text("Noch nichts heruntergeladen. Tipp bei einem Song auf ⋮ → Herunterladen.", color = Onyx.textDim) }
        }
        songList(vm, songs, info, single = false)
        if (running.isNotEmpty()) item(key = "rt") { SectionTitle("Wird geladen") }
        items(running.entries.toList(), key = { "r" + it.key }) { (id, st) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                DownloadBadge(false, st)
                Text(
                    when (st) {
                        is DownloadState.Running -> "$id · ${st.progress} %"
                        is DownloadState.Failed -> "$id · fehlgeschlagen: ${st.error}"
                        DownloadState.Queued -> "$id · wartet"
                    },
                    color = Onyx.textDim, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = { vm.removeDownload(id) }) { Icon(Icons.Filled.Clear, "Abbrechen", tint = Onyx.textDim) }
            }
        }
    }
}

@Composable
fun PlayButtons(onPlay: () -> Unit, onShuffle: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onShuffle) {
            Icon(Icons.Filled.Shuffle, null, Modifier.size(18.dp), tint = Onyx.text)
        }
        Button(onClick = onPlay, colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Onyx.onAccent)) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Abspielen")
        }
    }
}

// ---------------------------------------------------------------------- Album / Playlist

@Composable
fun CollectionScreen(vm: MainViewModel, route: Route.Collection, info: ListInfo) {
    val scope = rememberCoroutineScope()
    var page by remember(route.id) { mutableStateOf<Load<CollectionPage>>(Load.Loading) }
    var loadingMore by remember(route.id) { mutableStateOf(false) }
    var reload by remember(route.id) { mutableStateOf(0) }
    LaunchedEffect(route.id, reload) {
        page = Load.Loading
        page = try {
            Load.Ready(vm.app.innerTube.collection(route.id))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Error(MainViewModel.message(e))
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "bar") { BackBar(vm, route.title) }
        when (val p = page) {
            Load.Loading -> item(key = "l") { Loading() }
            is Load.Error -> item(key = "e") { ErrorBox(p.message) { reload++ } }
            is Load.Ready -> {
                val c = p.value
                item(key = "head") {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Cover(c.thumbnail, 200.dp, RoundedCornerShape(14.dp))
                        Spacer(Modifier.height(14.dp))
                        Text(c.title.ifEmpty { route.title }, color = Onyx.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        if (c.subtitle.isNotEmpty()) Text(c.subtitle, color = Onyx.textDim, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val allDone = c.songs.isNotEmpty() && c.songs.all { info.downloaded.containsKey(it.id) }
                            IconButton(onClick = {
                                // Alle Songs (auch noch nicht geladene Seiten) herunterladen
                                scope.launch {
                                    val all = if (c.continuation != null) runCatching { vm.app.innerTube.collectionAll(route.id).songs }.getOrDefault(c.songs) else c.songs
                                    vm.downloadPlaylist(route.id, all)
                                }
                            }) {
                                Icon(if (allDone) Icons.Filled.DownloadDone else Icons.Filled.Download, "Alle herunterladen", tint = if (allDone) accent else Onyx.text)
                            }
                            Spacer(Modifier.width(8.dp))
                            PlayButtons(
                                onPlay = { scope.launch { vm.play(fullList(vm, route, c)) } },
                                onShuffle = { scope.launch { vm.play(fullList(vm, route, c), shuffle = true) } },
                            )
                        }
                    }
                }
                songList(vm, c.songs, info, single = false, numbered = route.id.startsWith("MPREb"))
                if (c.continuation != null) item(key = "more") {
                    Centered {
                        if (loadingMore) Loading() else TextButton(onClick = {
                            loadingMore = true
                            scope.launch {
                                runCatching { vm.app.innerTube.collectionMore(c.continuation, c.thumbnail) }
                                    .onSuccess { (more, next) -> page = Load.Ready(c.copy(songs = (c.songs + more).distinctBy { it.id }, continuation = next)) }
                                    .onFailure { vm.app.events.tryEmit("Weitere Songs nicht geladen: ${it.message}") }
                                loadingMore = false
                            }
                        }) { Text("Mehr laden", color = accent) }
                    }
                }
            }
        }
    }
}

/** Ganze Playlist (mit allen Seiten) zum Abspielen. */
private suspend fun fullList(vm: MainViewModel, route: Route.Collection, c: CollectionPage): List<Song> =
    if (c.continuation == null) c.songs else runCatching { vm.app.innerTube.collectionAll(route.id).songs }.getOrDefault(c.songs)

@Composable
fun BackBar(vm: MainViewModel, title: String) {
    Row(Modifier.fillMaxWidth().padding(end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { vm.back() }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück")
        }
        Text(title, color = Onyx.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        HeaderButtons(vm)
    }
}

// ---------------------------------------------------------------------- Künstler

@Composable
fun ArtistScreen(vm: MainViewModel, route: Route.ArtistPage, info: ListInfo) {
    var reload by remember(route.id) { mutableStateOf(0) }
    val page by produceState<Load<ArtistPage>>(Load.Loading, route.id, reload) {
        value = Load.Loading
        value = try {
            Load.Ready(vm.app.innerTube.artist(route.id))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Error(MainViewModel.message(e))
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "bar") { BackBar(vm, route.name) }
        when (val p = page) {
            Load.Loading -> item(key = "l") { Loading() }
            is Load.Error -> item(key = "e") { ErrorBox(p.message) { reload++ } }
            is Load.Ready -> {
                val a = p.value
                item(key = "head") {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Cover(a.thumbnail, 180.dp, CircleShape, Icons.Filled.Person)
                        Spacer(Modifier.height(12.dp))
                        Text(a.name.ifEmpty { route.name }, color = Onyx.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        if (a.subtitle.isNotEmpty()) Text(a.subtitle, color = Onyx.textDim, fontSize = 13.sp)
                        val songs = a.sections.flatMap { it.items }.filterIsInstance<Song>()
                        if (songs.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            PlayButtons(onPlay = { vm.play(songs) }, onShuffle = { vm.play(songs, shuffle = true) })
                        }
                    }
                }
                sections(vm, a.sections, info)
            }
        }
    }
}
