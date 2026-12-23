package app.dial.tv.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.dial.tv.device.Journal
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class AndroidStore(context: Context) : Store {
    private val sp: SharedPreferences = context.getSharedPreferences("dial", Context.MODE_PRIVATE)
    private fun <T> has(k: String, read: () -> T?): T? = if (sp.contains(k)) read() else null
    override fun bool(k: String) = has(k) { sp.getBoolean(k, false) }
    override fun int(k: String) = has(k) { sp.getInt(k, 0) }
    override fun long(k: String) = has(k) { sp.getLong(k, 0) }
    override fun text(k: String) = sp.getString(k, null)
    override fun put(k: String, v: Any?) = sp.edit().run {
        when (v) { null -> remove(k); is Boolean -> putBoolean(k, v); is Int -> putInt(k, v); is Long -> putLong(k, v); else -> putString(k, v.toString()) }
    }.apply()
    override fun clear() { sp.edit().clear().commit() }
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
        Journal.w("The saved sign-in can't be read, so the app will ask again", e)
        null
    }
}
