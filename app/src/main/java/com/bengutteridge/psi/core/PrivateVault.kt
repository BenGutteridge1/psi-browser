package com.bengutteridge.psi.core

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Log
import com.bengutteridge.psi.TAG
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The key for private tabs' files.
 *
 * A random data key encrypts the private tab list and saved page states. On disk it is stored
 * wrapped by a key in the phone's secure hardware. When the phone has a screen lock, that hardware
 * key only works for 30 seconds after a fingerprint or PIN check, so the data key, and with it the
 * tab list, can't be read while Psi's private space is locked. While unlocked the data key lives
 * in memory only; locking wipes it.
 */
class PrivateVault(private val context: Context, dir: File) {
    private val wrappedFile = File(dir, "dek.bin")
    private val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    @Volatile private var dek: SecretKey? = null

    val unlocked get() = dek != null
    val deviceSecure get() = (context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure

    /** The hardware key needs a fresh fingerprint/PIN only when the phone has a screen lock to check. */
    private val kekAlias get() = if (deviceSecure) "psi-private-kek-auth" else "psi-private-kek"

    sealed interface Result {
        data object Ok : Result
        data object NeedsAuth : Result
        /** The phone's screen lock was removed or reset, which destroys hardware keys tied to it. */
        data object KeyLost : Result
    }

    /** Opens the data key. Call right after a successful fingerprint/PIN check when [deviceSecure]. */
    fun open(): Result {
        if (dek != null) return Result.Ok
        return try {
            val kek = kek()
            if (!wrappedFile.exists()) {
                val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
                write(wrap(kek, fresh))
                dek = SecretKeySpec(fresh, "AES")
            } else {
                val stored = wrappedFile.readBytes()
                val alias = String(stored.copyOfRange(1, 1 + stored[0])).let { it }
                val box = stored.copyOfRange(1 + stored[0], stored.size)
                val usedKek = (ks.getKey(alias, null) as? SecretKey) ?: return Result.KeyLost
                val raw = unwrap(usedKek, box)
                dek = SecretKeySpec(raw, "AES")
                // Re-wrap with the screen-lock-bound key once the phone has a screen lock.
                if (alias != kekAlias) write(wrap(kek, raw))
            }
            Result.Ok
        } catch (e: KeyPermanentlyInvalidatedException) {
            Log.w(TAG, "private key invalidated", e); Result.KeyLost
        } catch (e: android.security.keystore.UserNotAuthenticatedException) {
            Result.NeedsAuth
        }
    }

    fun lock() { dek = null }

    /** Forgets the data key for good (burn): anything still encrypted with it becomes unreadable. */
    fun destroy() { dek = null; wrappedFile.delete() }

    fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, dek ?: error("private space is locked")) }
        return c.iv + c.doFinal(plain)
    }

    fun decrypt(box: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, dek ?: error("private space is locked"), GCMParameterSpec(128, box, 0, 12))
        return c.doFinal(box, 12, box.size - 12)
    }

    private fun write(wrapped: ByteArray) {
        val alias = kekAlias.toByteArray()
        val tmp = File(wrappedFile.parentFile, "dek.tmp")
        tmp.writeBytes(byteArrayOf(alias.size.toByte()) + alias + wrapped)
        tmp.renameTo(wrappedFile)
    }

    private fun wrap(kek: SecretKey, raw: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, kek) }
        return c.iv + c.doFinal(raw)
    }

    private fun unwrap(kek: SecretKey, box: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, kek, GCMParameterSpec(128, box, 0, 12))
        return c.doFinal(box, 12, box.size - 12)
    }

    private fun kek(): SecretKey {
        (ks.getKey(kekAlias, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(kekAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
        if (deviceSecure) {
            spec.setUserAuthenticationRequired(true)
            // Adding a fingerprint shouldn't cost you your private tabs.
            spec.setInvalidatedByBiometricEnrollment(false)
            if (Build.VERSION.SDK_INT >= 30) spec.setUserAuthenticationParameters(30,
                KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
            else @Suppress("DEPRECATION") spec.setUserAuthenticationValidityDurationSeconds(30)
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run { init(spec.build()); generateKey() }
    }
}
