package app.dial.tv.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dial.tv.core.Places
import app.dial.tv.core.Region
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.reflect.KProperty

/** Settings the screens read directly: changing one redraws whatever shows it. */
class Prefs(context: Context, private val vault: Vault = KeystoreVault) {
    private val sp: SharedPreferences = context.getSharedPreferences("dial", Context.MODE_PRIVATE)
    private val all = ArrayList<Saved<*>>()

    private inner class Saved<T>(private val key: String, private val default: T, private val read: (String, T) -> T, private val write: SharedPreferences.Editor.(String, T) -> Unit) {
        private var state by mutableStateOf(read(key, default))
        init { all += this }
        operator fun getValue(o: Any?, p: KProperty<*>): T = state
        operator fun setValue(o: Any?, p: KProperty<*>, v: T) { state = v; sp.edit().apply { write(key, v) }.apply() }
        fun reset() { state = default }
    }
    private fun bool(k: String, d: Boolean) = Saved(k, d, sp::getBoolean) { a, b -> putBoolean(a, b) }
    private fun int(k: String, d: Int) = Saved(k, d, sp::getInt) { a, b -> putInt(a, b) }
    private fun long(k: String) = Saved(k, 0L, sp::getLong) { a, b -> putLong(a, b) }
    private fun text(k: String, d: String) = Saved(k, d, { a, b -> sp.getString(a, b) ?: b }) { a, b -> putString(a, b) }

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
    var zone by text("zone", "")
    var connections by int("connections", 0)
    var expires by long("expires")
    var syncedAt by long("syncedAt")
    var guideAt by long("guideAt")
    var lastChannel by text("lastChannel", "")
    var seenPlayerHint by bool("seenPlayerHint", false)
    var seenRemote by bool("introRemote", false)
    var seenPick by bool("introPick", false)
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
    var webPictures by bool("webPictures", true)
    var onTvHome by bool("onTvHome", true)
    var listVersion by int("listVersion", 0)

    var login: Login?
        get() = sp.getString("login", null)?.let(vault::open)?.split('\n')?.takeIf { it.size == 3 }?.let { Login(it[0], it[1], it[2]) }
        set(v) { sp.edit().apply { if (v == null) remove("login") else putString("login", vault.seal("${v.server}\n${v.user}\n${v.pass}")) }.apply() }

    fun clear() { sp.edit().clear().commit(); all.forEach { it.reset() } }
}

interface Vault {
    fun seal(text: String): String
    fun open(sealed: String): String?
}

/** Keeps the sign-in encrypted with a key that never leaves this TV's secure storage. */
object KeystoreVault : Vault {
    private const val ALIAS = "dial-login"
    private const val CIPHER = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    override fun seal(text: String): String {
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    override fun open(sealed: String): String? = try {
        val b = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }
        String(c.doFinal(b, 12, b.size - 12))
    } catch (e: Exception) {
        Log.w("Dial", "The saved sign-in can't be read, so the app will ask again", e)
        null
    }
}
