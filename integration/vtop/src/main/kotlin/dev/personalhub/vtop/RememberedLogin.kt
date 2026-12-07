package dev.personalhub.vtop

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One device-local account. A failed/interrupted attempt requires explicit re-enabling. */
class RememberedLogin(context: Context) {
    private val prefs = context.getSharedPreferences("vtop_login", Context.MODE_PRIVATE)
    val enabled get() = prefs.contains("sealed") && !prefs.getBoolean("pending", false)
    val stored get() = prefs.contains("sealed")

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun save(username: String, password: String) {
        val key = store().getKey(ALIAS, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val data = JSONArray().put(username).put(password).toString().toByteArray()
        val sealed = try { cipher.doFinal(data) } finally { data.fill(0) }
        check(prefs.edit().putString("sealed", Base64.encodeToString(sealed, Base64.NO_WRAP))
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP)).remove("pending").commit())
    }

    internal fun begin(): Pair<String, String>? {
        if (!enabled || !prefs.edit().putBoolean("pending", true).commit()) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val iv = Base64.decode(prefs.getString("iv", ""), Base64.DEFAULT)
            cipher.init(Cipher.DECRYPT_MODE, store().getKey(ALIAS, null), GCMParameterSpec(128, iv))
            val data = cipher.doFinal(Base64.decode(prefs.getString("sealed", ""), Base64.DEFAULT))
            try { JSONArray(data.toString(Charsets.UTF_8)).let { it.getString(0) to it.getString(1) } }
            finally { data.fill(0) }
        }.getOrNull()
    }

    internal fun succeeded() { prefs.edit().remove("pending").apply() }
    fun clear() {
        prefs.edit().clear().apply()
        store().deleteEntry(ALIAS)
    }

    private companion object { const val ALIAS = "personalhub.vtop.login" }
}
