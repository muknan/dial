package app.dial.tv.data

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import app.dial.tv.device.Journal
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Base64

/** Settings in one small file, written whole each time so a power cut can't leave half of one. */
class FileStore(private val file: File) : Store {
    private val all: JSONObject = runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }
    override fun bool(k: String) = all.opt(k) as? Boolean
    override fun int(k: String) = (all.opt(k) as? Number)?.toInt()
    override fun long(k: String) = (all.opt(k) as? Number)?.toLong()
    override fun text(k: String) = all.opt(k) as? String
    @Synchronized override fun put(k: String, v: Any?) { if (v == null) all.remove(k) else all.put(k, v); save() }
    @Synchronized override fun clear() { all.clear(); save() }
    private fun save() {
        file.parentFile.mkdirs()
        val next = File(file.path + ".new"); next.writeText(all.toString(1))
        Files.move(next.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }
}

/** Keeps the sign-in encrypted by Windows itself, for this Windows user only. */
object WindowsVault : Vault {
    @Structure.FieldOrder("size", "data")
    class Blob() : Structure() {
        @JvmField var size = 0
        @JvmField var data: Pointer? = null
        constructor(b: ByteArray) : this() { size = b.size; data = Memory(b.size.toLong().coerceAtLeast(1)).apply { write(0, b, 0, b.size) } }
        fun bytes(): ByteArray = data?.getByteArray(0, size) ?: ByteArray(0)
    }
    private interface Crypt32 : Library {
        fun CryptProtectData(from: Blob, name: Pointer?, salt: Pointer?, x: Pointer?, prompt: Pointer?, flags: Int, to: Blob): Boolean
        fun CryptUnprotectData(from: Blob, name: Pointer?, salt: Pointer?, x: Pointer?, prompt: Pointer?, flags: Int, to: Blob): Boolean
    }
    private interface Kernel32 : Library { fun LocalFree(p: Pointer?): Pointer? }
    private val crypt by lazy { Native.load("crypt32", Crypt32::class.java) }
    private val kernel by lazy { Native.load("kernel32", Kernel32::class.java) }
    private const val NO_WINDOW = 1

    private inline fun through(b: ByteArray, act: (Blob, Blob) -> Boolean): ByteArray {
        val to = Blob(); check(act(Blob(b), to)) { "Windows refused (${Native.getLastError()})" }
        return to.bytes().also { kernel.LocalFree(to.data) }
    }
    override fun seal(text: String): String = Base64.getEncoder().encodeToString(through(text.toByteArray()) { a, b -> crypt.CryptProtectData(a, null, null, null, null, NO_WINDOW, b) })
    override fun open(sealed: String): String? = try {
        String(through(Base64.getDecoder().decode(sealed)) { a, b -> crypt.CryptUnprotectData(a, null, null, null, null, NO_WINDOW, b) })
    } catch (e: Exception) { Journal.w("The saved sign-in can't be read, so the app will ask again", e); null }
}
