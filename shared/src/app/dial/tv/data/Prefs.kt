package app.dial.tv.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dial.tv.core.Places
import app.dial.tv.core.Region
import kotlin.reflect.KProperty

/** Settings the screens read directly: changing one redraws whatever shows it. */
class Prefs(private val store: Store, private val vault: Vault) {
    private val all = ArrayList<Saved<*>>()

    private inner class Saved<T : Any>(private val key: String, private val default: T, read: (String) -> T?) {
        private var state by mutableStateOf(read(key) ?: default)
        init { all += this }
        operator fun getValue(o: Any?, p: KProperty<*>): T = state
        operator fun setValue(o: Any?, p: KProperty<*>, v: T) { state = v; store.put(key, v) }
        fun reset() { state = default }
    }
    private fun bool(k: String, d: Boolean) = Saved(k, d, store::bool)
    private fun int(k: String, d: Int) = Saved(k, d, store::int)
    private fun long(k: String) = Saved(k, 0L, store::long)
    private fun text(k: String, d: String) = Saved(k, d, store::text)

    private var placesText by text("places", "")
    var places: List<String>
        get() = placesText.split(',').filter { it.isNotEmpty() }
        set(v) { placesText = v.joinToString(",") }

    private var regionText by text("region", Region.of()?.name ?: "")
    var region: Region?
        get() = Region.entries.firstOrNull { it.name == regionText }
        set(v) { regionText = v?.name ?: "" }

    /** Movies and shows: the spoken languages that go with the chosen countries. */
    val titlePlaces: List<String> get() = buildList {
        if (places.any { it in setOf("CA", "US", "UK", "AU", "NZ", "IE") }) add("EN")
        add(Places.ANY)
        addAll(places)
    }.distinct()

    var maxHeight by int("maxHeight", 0)
    var preview by bool("preview", true)
    var previewSound by bool("previewSound", true)
    var autoNext by bool("autoNext", true)
    var adult by bool("adult", false)
    var pin by text("pin", "")
    var startOnLastChannel by bool("startLive", false)
    var guideShift by int("guideShift", 0)
    var hls by bool("hls", false)
    var captions by bool("captions", false)
    /** Windows: closing the window leaves Dial beside the clock. */
    var staysOpen by bool("staysOpen", true)
    var zone by text("zone", "")
    var connections by int("connections", 0)
    var expires by long("expires")
    var syncedAt by long("syncedAt")
    var guideAt by long("guideAt")
    var lastChannel by text("lastChannel", "")
    var seenPlayerHint by bool("seenPlayerHint", false)
    var seenRemote by bool("introRemote", false)
    var seenPick by bool("introPick", false)
    private var missedText by text("missed", "")
    /** Which of movies and shows didn't come at the last refresh, so they are asked for again soon. */
    var missed: Set<Kind>
        get() = Kind.entries.filterTo(LinkedHashSet()) { it.name in missedText.split(',') }
        set(v) { missedText = v.joinToString(",") { it.name } }
    private var packsText by text("packs", "")
    /** The ready-made lists that are switched on, in the order they were. */
    var packs: List<String>
        get() = packsText.split(',').filter { it.isNotEmpty() }
        set(v) { packsText = v.joinToString(",") }
    private var packsOutText by text("packsOut", "")
    /** "list/channel" for each channel taken out of a ready-made list. */
    var packsOut: Set<String>
        get() = packsOutText.split('\n').filterTo(LinkedHashSet()) { it.isNotEmpty() }
        set(v) { packsOutText = v.joinToString("\n") }
    private var replayMarksText by text("replayMarks", "")
    /** When each stream was last asked for a replay: the time if it had nothing, minus the time if it played. */
    var replayMarks: Map<Int, Long>
        get() = replayMarksText.split(',').mapNotNull { x -> x.split('@').takeIf { it.size == 2 }?.let { (it[0].toIntOrNull() ?: return@mapNotNull null) to (it[1].toLongOrNull() ?: return@mapNotNull null) } }.toMap()
        set(v) { replayMarksText = v.entries.joinToString(",") { "${it.key}@${it.value}" } }
    private var placeCountsText by text("placeCounts", "")
    /** How many entries the provider has per country, from the last time its list was read. */
    var placeCounts: Map<String, Int>
        get() = placeCountsText.split(',').mapNotNull { x -> x.split('=').takeIf { it.size == 2 }?.let { it[0] to (it[1].toIntOrNull() ?: return@mapNotNull null) } }.toMap()
        set(v) { placeCountsText = v.entries.joinToString(",") { "${it.key}=${it.value}" } }
    var largeText by bool("largeText", false)
    var volume by int("volume", 100)
    var webPictures by bool("webPictures", true)
    var onTvHome by bool("onTvHome", true)
    var listVersion by int("listVersion", 0)

    var login: Login?
        get() = store.text("login")?.let(vault::open)?.split('\n')?.takeIf { it.size == 3 }?.let { Login(it[0], it[1], it[2]) }
        set(v) { store.put("login", v?.let { vault.seal("${it.server}\n${it.user}\n${it.pass}") }) }

    fun clear() { store.clear(); all.forEach { it.reset() } }
}

/** Where settings are kept on this device. A missing one is null; putting null removes it. */
interface Store {
    fun bool(k: String): Boolean?
    fun int(k: String): Int?
    fun long(k: String): Long?
    fun text(k: String): String?
    fun put(k: String, v: Any?)
    fun clear()
}

interface Vault {
    fun seal(text: String): String
    fun open(sealed: String): String?
}
