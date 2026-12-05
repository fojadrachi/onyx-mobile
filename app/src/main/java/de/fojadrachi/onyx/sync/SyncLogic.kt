package de.fojadrachi.onyx.sync

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max

/**
 * Sync (ehemals Jam): gemeinsam hören über den Sync-Server von Playtube. Protokoll und Regeln wie
 * in Onyx Desktop (src/sync.rs) und Playtube PC, damit Android mit PC und Web zusammen hört.
 * Jedes Gerät spielt selbst ab und gleicht sich an den Stand des Servers an.
 */
object SyncLogic {
    const val SERVER = "https://sync.fojadrachi.de"
    /** Ab dieser Abweichung (Sekunden) wird gespult. */
    const val TOLERANCE_S = 1.0
    /** Beim Spulen etwas vorhalten: bis der Song an der neuen Stelle spielt, vergeht Zeit. */
    const val SEEK_LEAD_S = 0.25
    private const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    /** „abc-234“, „ABC 234“ oder ein Einladungslink → „ABC234“ */
    fun normalizeCode(input: String): String? {
        var text = input.trim().split('?', '#').first().trim().trimEnd('/')
        val pos = text.lastIndexOf('/')
        if (pos >= 0) text = text.substring(pos + 1)
        val code = text.filter { !it.isWhitespace() && it != '-' }.uppercase()
        return code.takeIf { it.length == 6 && it.all { c -> c in CODE_ALPHABET } }
    }

    /** Ist das ein Einladungslink (nicht nur ein Code)? */
    fun inviteLinkCode(input: String): String? {
        val t = input.trim().lowercase()
        val prefixes = listOf("https://sync.fojadrachi.de/", "sync.fojadrachi.de/", "https://jam.fojadrachi.de/", "jam.fojadrachi.de/", "playtube://jam/")
        return if (prefixes.any { t.startsWith(it) }) normalizeCode(input) else null
    }

    fun inviteUrl(code: String) = "$SERVER/$code"

    fun prettyCode(code: String) = if (code.length == 6) "${code.substring(0, 3)} ${code.substring(3)}" else code

    fun positionAt(p: Playback, serverNow: Double): Double =
        if (p.paused) p.position else p.position + (serverNow - p.reference) / 1000.0

    fun target(state: SyncState, serverNow: Double): Target? {
        val item = state.current ?: return null
        return Target(item, positionAt(state.playback, serverNow), state.playback.paused)
    }

    /** Was der eigene Player tun soll, damit er zum Sync passt. */
    fun decide(want: Target?, local: Local): List<Step> {
        if (want == null) return if (local.videoId != null && !local.paused) listOf(Step.Pause) else emptyList()
        if (local.loading) return emptyList()
        val nearEnd = want.item.dur?.let { want.pos > it - 3.0 } ?: false
        if (local.videoId != want.item.videoId) {
            // Kurz vor Schluss nicht mehr den alten Song neu laden, sondern auf den Wechsel warten
            if (nearEnd) return if (local.paused) emptyList() else listOf(Step.Pause)
            return listOf(Step.Load(max(want.pos, 0.0), !want.paused && want.pos >= 0.0))
        }
        // Eigener Player ist am Ende: auf den nächsten Sync-Song warten
        if (local.finished) return emptyList()
        val steps = mutableListOf<Step>()
        if (want.pos < 0.0) {
            // Song startet gleich (der Server gibt allen 2 s zum Laden): am Anfang warten
            if (!local.paused) steps += Step.Pause
            if (local.pos > 0.5) steps += Step.Seek(0.0)
            return steps
        }
        val drift = local.pos - want.pos
        if (abs(drift) > TOLERANCE_S && !(nearEnd && local.pos > want.pos)) {
            steps += Step.Seek(if (want.paused) want.pos else want.pos + SEEK_LEAD_S)
        }
        if (want.paused && !local.paused) steps += Step.Pause
        if (!want.paused && local.paused) steps += Step.Play
        return steps
    }

    // ------------------------------------------------------------------ JSON

    fun item(o: JSONObject): Item = Item(
        id = o.optString("id"),
        videoId = o.optString("videoId"),
        title = o.optString("title"),
        artist = o.optString("artist"),
        thumb = o.optString("thumb"),
        dur = if (o.has("dur") && !o.isNull("dur")) o.optDouble("dur") else null,
        by = o.optString("by"),
        byName = o.optString("byName"),
    )

    private fun items(a: JSONArray?): List<Item> =
        (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) }.map(::item)

    fun state(o: JSONObject): SyncState {
        val pb = o.optJSONObject("playback")
        val members = o.optJSONArray("members")
        return SyncState(
            code = o.optString("code"),
            seq = o.optLong("seq"),
            you = o.optString("you"),
            hostId = o.optString("hostId"),
            allControl = o.optBoolean("allControl"),
            canControl = o.optBoolean("canControl"),
            members = (0 until (members?.length() ?: 0)).mapNotNull { members?.optJSONObject(it) }.map {
                Member(it.optString("id"), it.optString("name"), it.optString("client"), it.optBoolean("online"),
                    it.optBoolean("host"), it.optBoolean("cantPlay"))
            },
            current = o.optJSONObject("current")?.let(::item),
            queue = items(o.optJSONArray("queue")),
            history = items(o.optJSONArray("history")),
            playback = Playback(pb?.optBoolean("paused") ?: true, pb?.optDouble("position", 0.0) ?: 0.0, pb?.optDouble("ref", 0.0) ?: 0.0),
            serverNow = o.optDouble("serverNow", 0.0),
        )
    }

    /** Song für „add“/„addMany“. */
    fun itemJson(videoId: String, title: String, artist: String, thumb: String?, durSec: Int): JSONObject =
        JSONObject().put("videoId", videoId).put("title", title).put("artist", artist).put("thumb", thumb.orEmpty())
            .apply { if (durSec >= 1) put("dur", durSec) }
}

data class Item(
    val id: String,
    val videoId: String,
    val title: String,
    val artist: String,
    val thumb: String,
    val dur: Double?,
    val by: String = "",
    val byName: String = "",
)

data class Member(val id: String, val name: String, val client: String, val online: Boolean, val host: Boolean, val cantPlay: Boolean)

data class Playback(val paused: Boolean, val position: Double, val reference: Double)

data class SyncState(
    val code: String,
    val seq: Long,
    val you: String,
    val hostId: String,
    val allControl: Boolean,
    val canControl: Boolean,
    val members: List<Member>,
    val current: Item?,
    val queue: List<Item>,
    val history: List<Item>,
    val playback: Playback,
    val serverNow: Double,
) {
    val isHost: Boolean get() = you == hostId
}

/** Soll-Stand des eigenen Players */
data class Target(val item: Item, val pos: Double, val paused: Boolean)

/** Ist-Stand des eigenen Players */
data class Local(
    val videoId: String?,
    val pos: Double,
    val paused: Boolean,
    /** Song wird gerade geladen */
    val loading: Boolean,
    /** Song ist zu Ende gespielt (Player steht) */
    val finished: Boolean,
)

sealed interface Step {
    data class Load(val pos: Double, val play: Boolean) : Step
    data class Seek(val pos: Double) : Step
    data object Play : Step
    data object Pause : Step
}

/** Zeitabgleich mit dem Server über ping/pong: die Messung mit der kürzesten Laufzeit zählt. */
class Clock(private val now: () -> Double = { System.currentTimeMillis().toDouble() }) {
    private val samples = ArrayDeque<Pair<Double, Double>>()
    var offset = 0.0
        private set

    fun add(c: Double, s: Double, r: Double) {
        val rtt = r - c
        if (rtt !in 0.0..30_000.0) return
        samples.addLast(rtt to s - (c + rtt / 2.0))
        if (samples.size > 10) samples.removeFirst()
        offset = samples.minBy { it.first }.second
    }

    fun hint(serverNow: Double) {
        if (samples.isEmpty() && serverNow > 0.0) offset = serverNow - now()
    }

    fun serverNow(): Double = now() + offset
    fun localNow(): Double = now()
}
