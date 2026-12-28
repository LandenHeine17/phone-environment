package dev.landen.env.immich

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Locks a secret so only this app on this phone can read it back. */
interface KeySafe {
    fun lock(secret: String): String
    /** Null when it can't be read (the phone's key is gone). */
    fun unlock(locked: String): String?
}

/** With a key that lives in the phone's secure hardware and never leaves it. */
class PhoneKeySafe(private val name: String = "immich") : KeySafe {
    override fun lock(secret: String): String {
        val c = Cipher.getInstance(HOW).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.doFinal(secret.toByteArray())
        return "${b64(c.iv)}.${b64(out)}"
    }

    override fun unlock(locked: String): String? = runCatching {
        val (iv, out) = locked.split('.').map { Base64.decode(it, Base64.NO_WRAP) }
        String(Cipher.getInstance(HOW).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }.doFinal(out))
    }.getOrNull()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(name, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    private companion object {
        const val HOW = "AES/GCM/NoPadding"
    }
}
