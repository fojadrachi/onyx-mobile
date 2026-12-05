package de.fojadrachi.onyx.innertube

import org.json.JSONArray
import org.json.JSONObject

/**
 * Liest Antworten der YouTube-Music-Schnittstelle (InnerTube, Client WEB_REMIX).
 * Es werden nur Musik-Inhalte übernommen: Songs, Alben, Künstler, Playlists.
 * Podcasts, Folgen und Nutzerprofile fallen weg, wie in Onyx Desktop.
 */
object MusicParser {

    private val DURATION = Regex("""^\d{1,2}(:\d{2}){1,2}$""")
    private val TYPE_LABELS = setOf("Song", "Titel", "Video", "Album", "Single", "EP", "Playlist", "Künstler", "Artist", "Folge", "Episode")
    private val NON_MUSIC_PAGES = setOf(
        "MUSIC_PAGE_TYPE_USER_CHANNEL",
        "MUSIC_PAGE_TYPE_PODCAST_SHOW_DETAIL_PAGE",
        "MUSIC_PAGE_TYPE_NON_MUSIC_AUDIO_TRACK_PAGE",
    )
    const val PODCAST_EPISODE = "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"
    /** Nur diese Arten zählen in der Suche als Musik (ohne Uploads und Ausschnitte). */
    val MUSIC_VIDEO_TYPES = setOf("MUSIC_VIDEO_TYPE_ATV", "MUSIC_VIDEO_TYPE_OMV", "MUSIC_VIDEO_TYPE_OFFICIAL_SOURCE_MUSIC")

    // ------------------------------------------------------------------ Hilfen

    fun text(o: JSONObject?): String {
        o ?: return ""
        o.optString("simpleText").takeIf { it.isNotEmpty() }?.let { return it }
        val runs = o.optJSONArray("runs") ?: return ""
        return buildString { for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text").orEmpty()) }
    }

    private fun runs(o: JSONObject?): List<JSONObject> = o?.optJSONArray("runs").objects()

    fun JSONArray?.objects(): List<JSONObject> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optJSONObject(it) }
    }

    /** Wert über einen Pfad lesen, z. B. path(o, "a", "b", 0, "c"). */
    fun path(o: Any?, vararg keys: Any): Any? {
        var cur = o
        for (k in keys) {
            cur = when {
                cur is JSONObject && k is String -> cur.opt(k)
                cur is JSONArray && k is Int -> cur.opt(k)
                else -> return null
            }
        }
        return cur
    }

    fun obj(o: Any?, vararg keys: Any): JSONObject? = path(o, *keys) as? JSONObject
    fun arr(o: Any?, vararg keys: Any): JSONArray? = path(o, *keys) as? JSONArray
    fun str(o: Any?, vararg keys: Any): String? = (path(o, *keys) as? String)?.ifEmpty { null }

    /** Alle Werte zu [key], egal wie tief (Tiefensuche). */
    fun findAll(o: Any?, key: String, out: MutableList<Any> = mutableListOf()): MutableList<Any> {
        when (o) {
            is JSONObject -> for (k in o.keys()) {
                val v = o.opt(k)
                if (k == key && v != null) out += v
                findAll(v, key, out)
            }
            is JSONArray -> for (i in 0 until o.length()) findAll(o.opt(i), key, out)
        }
        return out
    }

    fun findFirst(o: Any?, key: String): Any? {
        when (o) {
            is JSONObject -> {
                if (o.has(key)) return o.opt(key)
                for (k in o.keys()) findFirst(o.opt(k), key)?.let { return it }
            }
            is JSONArray -> for (i in 0 until o.length()) findFirst(o.opt(i), key)?.let { return it }
        }
        return null
    }

    /** Größtes Vorschaubild; Google-Bilder werden auf 544 px hochgesetzt. */
    fun thumbnail(o: Any?): String? {
        val list = (findFirst(o, "thumbnails") as? JSONArray).objects()
        val url = list.lastOrNull()?.optString("url")?.ifEmpty { null } ?: return null
        val full = if (url.startsWith("//")) "https:$url" else url
        return if (full.contains("googleusercontent.com") || full.contains("ggpht.com")) {
            full.replace(Regex("""=w\d+-h\d+"""), "=w544-h544").replace(Regex("""=s\d+"""), "=s544")
        } else full
    }

    fun parseDuration(s: String?): Int {
        val t = s?.trim().orEmpty()
        if (!DURATION.matches(t)) return 0
        return t.split(":").fold(0) { acc, p -> acc * 60 + p.toInt() }
    }

    private fun pageType(endpoint: JSONObject?): String? =
        str(endpoint, "browseEndpoint", "browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig", "pageType")

    private fun videoType(o: Any?): String? = findFirst(o, "musicVideoType") as? String

    /** Künstlernamen aus Läufen mit Verweis auf eine Künstlerseite. */
    private fun linkedArtists(runs: List<JSONObject>): Pair<String, String?>? {
        val artists = runs.filter {
            val pt = pageType(it.optJSONObject("navigationEndpoint"))
            pt == "MUSIC_PAGE_TYPE_ARTIST" || pt == "MUSIC_PAGE_TYPE_USER_CHANNEL"
        }
        if (artists.isEmpty()) return null
        val id = str(artists.first(), "navigationEndpoint", "browseEndpoint", "browseId")
        return artists.joinToString(", ") { it.optString("text") } to id
    }

    /** „Song • Künstler • Album • 3:45“ → Teile ohne Trenner. */
    private fun segments(s: String): List<String> = s.split(" • ", " · ").map { it.trim() }.filter { it.isNotEmpty() }

    private fun isStat(s: String): Boolean {
        val l = s.lowercase()
        return DURATION.matches(s) || l.contains("aufrufe") || l.contains("views") || l.contains("wiedergaben") ||
            l.contains("plays") || l.contains("zuschauer") || l.contains("likes") || l.contains("abonnent") ||
            Regex("""^\d{4}$""").matches(s)
    }

    /** Künstler aus einer Untertitel-Zeile, wenn nichts verlinkt ist. */
    private fun artistFromSubtitle(s: String): String {
        val parts = segments(s).toMutableList()
        if (parts.isNotEmpty() && parts.first() in TYPE_LABELS) parts.removeAt(0)
        return parts.firstOrNull { !isStat(it) }.orEmpty()
    }

    // ------------------------------------------------------------------ Einträge

    /** Eine Listenzeile (Suche, Playlist, Album, Bibliothek). */
    fun responsiveItem(r: JSONObject): MusicItem? {
        val cols = arr(r, "flexColumns").objects().map { obj(it, "musicResponsiveListItemFlexColumnRenderer", "text") }
        val title = text(cols.getOrNull(0)).ifEmpty { return null }
        val thumb = thumbnail(r.optJSONObject("thumbnail"))
        val nav = r.optJSONObject("navigationEndpoint")
        val vType = videoType(r)
        val videoId = str(r, "playlistItemData", "videoId")
            ?: str(runs(cols.getOrNull(0)).firstOrNull(), "navigationEndpoint", "watchEndpoint", "videoId")
            ?: str(r, "overlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer",
                "playNavigationEndpoint", "watchEndpoint", "videoId")
            ?: str(nav, "watchEndpoint", "videoId")

        val restRuns = cols.drop(1).flatMap { runs(it) }
        val subtitle = cols.drop(1).joinToString(" • ") { text(it) }.let { segments(it).joinToString(" • ") }

        val pt = pageType(nav)
        if (videoId != null && pt == null) {
            if (vType == PODCAST_EPISODE) return null
            val linked = linkedArtists(restRuns)
            val albumRun = restRuns.firstOrNull { pageType(it.optJSONObject("navigationEndpoint")) == "MUSIC_PAGE_TYPE_ALBUM" }
            val fixed = arr(r, "fixedColumns").objects().map { text(obj(it, "musicResponsiveListItemFixedColumnRenderer", "text")) }
            val duration = (fixed + segments(subtitle)).map { parseDuration(it) }.firstOrNull { it > 0 } ?: 0
            return Song(
                id = videoId,
                title = title,
                artist = linked?.first ?: artistFromSubtitle(text(cols.getOrNull(1))),
                thumbnail = thumb,
                duration = duration,
                album = albumRun?.optString("text"),
                albumId = str(albumRun, "navigationEndpoint", "browseEndpoint", "browseId"),
                artistId = linked?.second,
                videoType = vType,
            )
        }
        val browseId = str(nav, "browseEndpoint", "browseId") ?: return null
        return browseItem(pt, browseId, title, subtitle, thumb)
    }

    private fun browseItem(pt: String?, browseId: String, title: String, subtitle: String, thumb: String?): MusicItem? {
        if (pt in NON_MUSIC_PAGES) return null
        return when (pt) {
            "MUSIC_PAGE_TYPE_ALBUM", "MUSIC_PAGE_TYPE_AUDIOBOOK" -> Album(browseId, title, subtitle, thumb)
            "MUSIC_PAGE_TYPE_ARTIST", "MUSIC_PAGE_TYPE_LIBRARY_ARTIST" -> Artist(browseId, title, subtitle, thumb)
            "MUSIC_PAGE_TYPE_PLAYLIST" -> PlaylistRef(browseId, title, subtitle, thumb)
            else -> when {
                browseId.startsWith("MPREb") -> Album(browseId, title, subtitle, thumb)
                browseId.startsWith("UC") -> Artist(browseId, title, subtitle, thumb)
                browseId.startsWith("VL") -> PlaylistRef(browseId, title, subtitle, thumb)
                else -> null
            }
        }
    }

    /** Kachel in einem Karussell (Startseite, Künstlerseite, Bibliothek). */
    fun twoRowItem(r: JSONObject): MusicItem? {
        val title = text(r.optJSONObject("title")).ifEmpty { return null }
        val subtitleObj = r.optJSONObject("subtitle")
        val subtitle = text(subtitleObj)
        val thumb = thumbnail(r.optJSONObject("thumbnailRenderer"))
        val nav = r.optJSONObject("navigationEndpoint")
        val videoId = str(nav, "watchEndpoint", "videoId")
        if (videoId != null) {
            val vType = videoType(nav)
            if (vType == PODCAST_EPISODE) return null
            val linked = linkedArtists(runs(subtitleObj))
            return Song(videoId, title, linked?.first ?: artistFromSubtitle(subtitle), thumb, 0, artistId = linked?.second, videoType = vType)
        }
        val browseId = str(nav, "browseEndpoint", "browseId") ?: return null
        return browseItem(pageType(nav), browseId, title, subtitle, thumb)
    }

    /** Song in der „Als Nächstes“-Liste (Radio). */
    fun panelItem(r: JSONObject): Song? {
        val id = r.optString("videoId").ifEmpty { return null }
        val long = r.optJSONObject("longBylineText")
        val linked = linkedArtists(runs(long))
        val albumRun = runs(long).firstOrNull { pageType(it.optJSONObject("navigationEndpoint")) == "MUSIC_PAGE_TYPE_ALBUM" }
        return Song(
            id = id,
            title = text(r.optJSONObject("title")),
            artist = linked?.first ?: text(r.optJSONObject("shortBylineText")).ifEmpty { artistFromSubtitle(text(long)) },
            thumbnail = thumbnail(r.optJSONObject("thumbnail")),
            duration = parseDuration(text(r.optJSONObject("lengthText"))),
            album = albumRun?.optString("text"),
            albumId = str(albumRun, "navigationEndpoint", "browseEndpoint", "browseId"),
            artistId = linked?.second,
            videoType = videoType(r),
        )
    }

    fun item(wrapper: JSONObject): MusicItem? {
        wrapper.optJSONObject("musicResponsiveListItemRenderer")?.let { return responsiveItem(it) }
        wrapper.optJSONObject("musicTwoRowItemRenderer")?.let { return twoRowItem(it) }
        wrapper.optJSONObject("playlistPanelVideoRenderer")?.let { return panelItem(it) }
        return null
    }

    private fun items(arr: JSONArray?): List<MusicItem> = arr.objects().mapNotNull { item(it) }

    // ------------------------------------------------------------------ Abschnitte

    /** Alle Abschnitte einer Seite (Startseite, Suche, Künstler, Bibliothek). */
    fun sections(root: JSONObject): List<Section> {
        val out = mutableListOf<Section>()
        // Nur die Inhalte von sectionListRenderer / sectionListContinuation auswerten
        val sectionContents = mutableListOf<JSONObject>()
        collectSectionLists(root, sectionContents)
        for (sec in sectionContents) parseSection(sec, out)
        return merge(out)
    }

    private fun collectSectionLists(o: Any?, out: MutableList<JSONObject>) {
        when (o) {
            is JSONObject -> for (k in o.keys()) {
                val v = o.opt(k)
                if (k == "sectionListRenderer" || k == "sectionListContinuation") {
                    out += arr(v, "contents").objects()
                } else collectSectionLists(v, out)
            }
            is JSONArray -> for (i in 0 until o.length()) collectSectionLists(o.opt(i), out)
        }
    }

    private fun parseSection(sec: JSONObject, out: MutableList<Section>) {
        sec.optJSONObject("musicCarouselShelfRenderer")?.let { c ->
            val title = text(obj(c, "header", "musicCarouselShelfBasicHeaderRenderer", "title"))
            out += Section(title, items(c.optJSONArray("contents")))
            return
        }
        sec.optJSONObject("musicShelfRenderer")?.let { s ->
            out += Section(text(s.optJSONObject("title")), items(s.optJSONArray("contents")))
            return
        }
        sec.optJSONObject("musicPlaylistShelfRenderer")?.let { s ->
            out += Section("", items(s.optJSONArray("contents")))
            return
        }
        sec.optJSONObject("gridRenderer")?.let { g ->
            val title = text(obj(g, "header", "gridHeaderRenderer", "title"))
            out += Section(title, items(g.optJSONArray("items")))
            return
        }
        sec.optJSONObject("musicCardShelfRenderer")?.let { c ->
            val top = cardItem(c)
            out += Section("Top-Ergebnis", listOfNotNull(top) + items(c.optJSONArray("contents")))
            return
        }
        sec.optJSONObject("itemSectionRenderer")?.let { s ->
            val inner = s.optJSONArray("contents").objects()
            val direct = inner.mapNotNull { item(it) }
            if (direct.isNotEmpty()) out += Section("", direct)
            for (i in inner) if (!i.has("musicResponsiveListItemRenderer") && !i.has("musicTwoRowItemRenderer")) parseSection(i, out)
        }
    }

    private fun cardItem(c: JSONObject): MusicItem? {
        val titleRun = runs(c.optJSONObject("title")).firstOrNull() ?: return null
        val title = titleRun.optString("text")
        val subtitle = text(c.optJSONObject("subtitle"))
        val thumb = thumbnail(c.optJSONObject("thumbnail"))
        val nav = titleRun.optJSONObject("navigationEndpoint") ?: c.optJSONObject("onTap")
        val videoId = str(nav, "watchEndpoint", "videoId")
        if (videoId != null) {
            if (videoType(nav) == PODCAST_EPISODE) return null
            val linked = linkedArtists(runs(c.optJSONObject("subtitle")))
            return Song(videoId, title, linked?.first ?: artistFromSubtitle(subtitle), thumb, 0, videoType = videoType(nav))
        }
        val browseId = str(nav, "browseEndpoint", "browseId") ?: return null
        return browseItem(pageType(nav), browseId, title, subtitle, thumb)
    }

    /** Leere Abschnitte weg, aufeinanderfolgende Abschnitte ohne Titel zusammenlegen. */
    private fun merge(list: List<Section>): List<Section> {
        val out = mutableListOf<Section>()
        for (s in list) {
            if (s.items.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null && last.title.isEmpty() && s.title.isEmpty()) {
                out[out.size - 1] = Section("", last.items + s.items)
            } else out += s
        }
        return out
    }

    // ------------------------------------------------------------------ Seiten

    fun home(root: JSONObject): Pair<List<Section>, String?> = sections(root) to sectionContinuation(root)

    private fun sectionContinuation(root: JSONObject): String? {
        val lists = findAll(root, "sectionListRenderer") + findAll(root, "sectionListContinuation")
        for (l in lists) {
            str(l, "continuations", 0, "nextContinuationData", "continuation")?.let { return it }
        }
        return null
    }

    /** Suchergebnisse nach Art geordnet; [songsOnly] ist die Antwort der Suche mit Song-Filter. */
    fun search(all: JSONObject, songsOnly: JSONObject?): SearchResult {
        val sections = sections(all)
        val top = sections.firstOrNull { it.title == "Top-Ergebnis" }?.items?.firstOrNull()
        val everything = sections.flatMap { it.items }
        fun music(s: Song) = s.videoType == null || s.videoType in MUSIC_VIDEO_TYPES
        val filteredSongs = songsOnly?.let { sections(it).flatMap { s -> s.items }.filterIsInstance<Song>() }.orEmpty()
        val songs = (filteredSongs.ifEmpty { everything.filterIsInstance<Song>() }).filter(::music).distinctBy { it.id }
        val result = mutableListOf<Section>()
        if (top != null && (top !is Song || music(top))) result += Section("Top-Ergebnis", listOf(top))
        fun add(title: String, items: List<MusicItem>) {
            val rest = items.filter { it != top }
            if (rest.isNotEmpty()) result += Section(title, rest)
        }
        add("Songs", songs)
        add("Alben", everything.filterIsInstance<Album>().distinctBy { it.browseId })
        add("Künstler", everything.filterIsInstance<Artist>().distinctBy { it.browseId })
        add("Playlists", everything.filterIsInstance<PlaylistRef>().distinctBy { it.browseId })
        return SearchResult(result)
    }

    /** Album- oder Playlist-Seite (alte und neue Formate). */
    fun collection(root: JSONObject): CollectionPage {
        val header = (findFirst(root, "musicResponsiveHeaderRenderer")
            ?: findFirst(root, "musicDetailHeaderRenderer")
            ?: findFirst(root, "musicImmersiveHeaderRenderer")) as? JSONObject
        val title = text(header?.optJSONObject("title"))
        val strap = header?.optJSONObject("straplineTextOne")
        val subtitle = listOf(text(strap), text(header?.optJSONObject("subtitle")), text(header?.optJSONObject("secondSubtitle")))
            .filter { it.isNotEmpty() }.joinToString(" • ")
        val headerThumb = thumbnail(header?.optJSONObject("thumbnail"))
        val headerArtist = linkedArtists(runs(strap))?.first ?: text(strap).ifEmpty { null }

        val shelf = (findFirst(root, "musicPlaylistShelfRenderer") ?: findFirst(root, "musicShelfRenderer")) as? JSONObject
        val contents = shelf?.optJSONArray("contents")
        val songs = songsFrom(contents, headerArtist, headerThumb, title)
        return CollectionPage(title, subtitle, headerThumb, songs, continuationOf(shelf))
    }

    private fun songsFrom(contents: JSONArray?, fallbackArtist: String?, fallbackThumb: String?, album: String?): List<Song> =
        contents.objects().mapNotNull { item(it) as? Song }.map { s ->
            s.copy(
                artist = s.artist.ifEmpty { fallbackArtist.orEmpty() },
                thumbnail = s.thumbnail ?: fallbackThumb,
                album = s.album ?: album?.ifEmpty { null },
            )
        }

    private fun continuationOf(shelf: JSONObject?): String? {
        shelf ?: return null
        str(shelf, "continuations", 0, "nextContinuationData", "continuation")?.let { return it }
        val last = shelf.optJSONArray("contents").objects().lastOrNull()
        return str(last, "continuationItemRenderer", "continuationEndpoint", "continuationCommand", "token")
    }

    /** Weitere Songs einer Playlist (Antwort auf eine Fortsetzungs-Anfrage). */
    fun collectionContinuation(root: JSONObject, fallbackThumb: String?): Pair<List<Song>, String?> {
        val cc = root.optJSONObject("continuationContents")
        val shelf = cc?.optJSONObject("musicPlaylistShelfContinuation") ?: cc?.optJSONObject("musicShelfContinuation")
        if (shelf != null) return songsFrom(shelf.optJSONArray("contents"), null, fallbackThumb, null) to continuationOf(shelf)
        val actions = root.optJSONArray("onResponseReceivedActions").objects()
        val items = actions.mapNotNull { obj(it, "appendContinuationItemsAction")?.optJSONArray("continuationItems") }.firstOrNull()
        val fake = JSONObject().put("contents", items ?: JSONArray())
        return songsFrom(items, null, fallbackThumb, null) to continuationOf(fake)
    }

    fun artist(root: JSONObject): ArtistPage {
        val header = (findFirst(root, "musicImmersiveHeaderRenderer") ?: findFirst(root, "musicVisualHeaderRenderer")
            ?: findFirst(root, "musicResponsiveHeaderRenderer")) as? JSONObject
        val name = text(header?.optJSONObject("title"))
        val listeners = text(obj(header, "monthlyListenerCount")).ifEmpty { text(header?.optJSONObject("subtitle")) }
        val sections = sections(root).map { s -> if (s.title.isEmpty()) s.copy(title = "Songs") else s }
        return ArtistPage(name, thumbnail(header?.optJSONObject("thumbnail")), listeners, sections)
    }

    fun next(root: JSONObject): NextPage {
        val panel = findFirst(root, "playlistPanelRenderer") as? JSONObject
            ?: obj(root, "continuationContents", "playlistPanelContinuation")
        val songs = panel?.optJSONArray("contents").objects().mapNotNull {
            it.optJSONObject("playlistPanelVideoRenderer")?.let(::panelItem)
                ?: obj(it, "playlistPanelVideoWrapperRenderer", "primaryRenderer", "playlistPanelVideoRenderer")?.let(::panelItem)
        }.filter { it.videoType != PODCAST_EPISODE }
        val cont = str(panel, "continuations", 0, "nextRadioContinuationData", "continuation")
            ?: str(panel, "continuations", 0, "nextContinuationData", "continuation")
        return NextPage(songs, cont)
    }

    /** Fehlermeldung oder Login-Hinweis von InnerTube. */
    fun alert(root: JSONObject): String? =
        (findFirst(root, "alertRenderer") as? JSONObject)?.let { text(it.optJSONObject("text")) }?.ifEmpty { null }
}
