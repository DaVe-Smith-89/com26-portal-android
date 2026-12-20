package app.thedoctor.portal.data

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The refresh token, encrypted with a key that never leaves the phone's secure hardware (Android Keystore). */
class PhoneTokens(private val prefs: SharedPreferences) : Tokens {
    /** Whether someone is signed in, without unlocking the token. */
    fun exist(): Boolean = prefs.contains(NAME)

    override fun read(): String? {
        val sealed = prefs.getString(NAME, null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return null
        return try {
            val cipher = Cipher.getInstance(AES)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV_SIZE))
            cipher.doFinal(sealed, IV_SIZE, sealed.size - IV_SIZE).decodeToString()
        } catch (_: GeneralSecurityException) {
            // The key is gone, after a restore to another phone for example: signing in again makes a new one.
            clear()
            null
        }
    }

    // Written before going on: losing a fresh token would sign the student out.
    override fun write(refresh: String) {
        val sealed = try {
            val cipher = Cipher.getInstance(AES)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            cipher.iv + cipher.doFinal(refresh.encodeToByteArray())
        } catch (_: GeneralSecurityException) {
            return clear() // a phone whose key store is broken: signed in until the app closes, and never stored in the open
        }
        prefs.edit(commit = true) { putString(NAME, Base64.encodeToString(sealed, Base64.NO_WRAP)) }
    }

    override fun clear() = prefs.edit(commit = true) { remove(NAME) }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(NAME, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply { init(spec) }.generateKey()
    }

    private companion object {
        const val NAME = "session"
        const val STORE = "AndroidKeyStore"
        const val AES = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
