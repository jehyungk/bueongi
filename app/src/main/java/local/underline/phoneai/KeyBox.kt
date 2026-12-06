package local.underline.phoneai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the person's own Claude API key on this phone only, encrypted with a key that never leaves
 * the Android Keystore. No key is built into the APK or the repository.
 *
 * Official guides (read 2026-11-29):
 *  - Android Keystore system, https://developer.android.com/privacy-and-security/keystore —
 *    "Once keys are in the keystore, you can use them for cryptographic operations, with the key material
 *    remaining non-exportable." and "apps should avoid using AndroidKeyStore on their main thread"
 *    → callers run load/save off the main thread.
 *  - KeyGenParameterSpec.Builder, https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder
 *    — setBlockModes "(e.g., GCM, CBC) with which the key can be used when encrypting/decrypting".
 *  - androidx.security release notes, https://developer.android.com/jetpack/androidx/releases/security —
 *    1.1.0-beta01: "Deprecated all APIs in favour of existing platform APIs and direct use of Android Keystore."
 *    → EncryptedSharedPreferences is NOT used; platform Keystore + AES/GCM directly, as that note says.
 * Backups are off for the whole app (allowBackup=false, data_extraction_rules.xml), so the stored
 * ciphertext is not copied to the cloud or another phone.
 */
class KeyBox(context: Context, file: String = "keybox", private val alias: String = ALIAS, private val pref: String = PREF) {
    // 3.3: the same sealing also keeps the saved conversation (ChatStore), under its own Keystore key and file.
    private val prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE)

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(STORE).apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun hasKey(): Boolean = prefs.contains(pref)

    /** Seals [apiKey] (trimmed: it is a key) — or any text with [seal]. */
    fun save(apiKey: String) = seal(apiKey.trim())

    fun seal(text: String) {
        val apiKey = text
        val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val sealed = c.iv + c.doFinal(apiKey.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(pref, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    fun load(): String? {
        val sealed = prefs.getString(pref, null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return null
        return try {
            val c = Cipher.getInstance(TRANSFORM)
            c.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, sealed, 0, IV_LEN))
            String(c.doFinal(sealed, IV_LEN, sealed.size - IV_LEN), Charsets.UTF_8)
        } catch (e: Exception) {
            null // keystore key gone (e.g. app data cleared): the person enters the key again
        }
    }

    fun clear() {
        prefs.edit().remove(pref).apply()
        KeyStore.getInstance(STORE).apply { load(null) }.deleteEntry(alias)
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "claude_api_key_wrap"
        const val PREF = "sealed_key"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_LEN = 12
    }
}
