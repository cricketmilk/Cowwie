package com.professionalgoat.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encryption inside the phone.
 *
 * **What is stored** (the roster, follow-ups, who gets each list, the people
 * index) is sealed with a key that lives in the phone's secure hardware, the
 * Android Keystore. The key cannot be copied off the phone, so a copy of the
 * app's files is unreadable anywhere else. It also means those files cannot
 * be restored onto another phone: that is what the backup below is for.
 *
 * **The backup** that is written outside the app is sealed with a key made
 * from a passphrase the user chooses, so it can be opened on any phone by
 * someone who knows the passphrase, and by nobody who does not.
 *
 * Both are AES-256-GCM. A sealed value is `SHK1:` + base64(nonce + ciphertext);
 * anything without that prefix is taken as plain text, which is how files
 * written before encryption existed are still read (and sealed on their next
 * save).
 */
object Vault {

    private const val PREFIX = "SHK1:"
    private const val ALIAS = "shachiku-store"
    private const val KEYSTORE = "AndroidKeyStore"

    /**
     * Where the storage key comes from. Null means there is none to be had
     * (no Keystore on this device or in this test), and values are then left
     * as plain text rather than lost. Tests put their own key here.
     */
    @Volatile
    var keySource: () -> SecretKey? = ::keystoreKey

    private fun keystoreKey(): SecretKey? = try {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    } catch (_: Throwable) {
        null
    }

    fun isSealed(stored: String): Boolean = stored.startsWith(PREFIX)

    /** [text] sealed with the storage key; [text] itself when there is no key. */
    fun seal(text: String): String {
        val key = try { keySource() } catch (_: Throwable) { null } ?: return text
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key) // the Keystore insists on choosing the nonce itself
            val ct = cipher.doFinal(text.toByteArray(Charsets.UTF_8))
            PREFIX + Base64.getEncoder().encodeToString(cipher.iv + ct)
        } catch (_: Throwable) {
            text
        }
    }

    /** What [stored] holds. Throws when it is sealed and cannot be opened: the caller must not treat that as empty. */
    fun open(stored: String): String {
        if (!isSealed(stored)) return stored
        val key = keySource() ?: throw IllegalStateException("sealed, and no key to open it")
        val bytes = Base64.getDecoder().decode(stored.substring(PREFIX.length))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }

    // ------------------------------------------------------------ the backup

    const val BACKUP_ROUNDS = 310_000
    private val random = SecureRandom()
    private val b64 = Base64.getEncoder()

    fun newSalt(): ByteArray = ByteArray(16).also { random.nextBytes(it) }

    /** The backup key a passphrase stands for: PBKDF2-HMAC-SHA256, slow on purpose. */
    fun backupKey(passphrase: String, salt: ByteArray, rounds: Int = BACKUP_ROUNDS): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(passphrase.toCharArray(), salt, rounds, 256)).encoded

    /** A backup file's text: the bundle sealed under [key], with what is needed (never the key) to re-make the key from the passphrase. */
    fun sealBackup(bundle: String, key: ByteArray, salt: ByteArray): String {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(bundle.toByteArray(Charsets.UTF_8))
        return "{\n  \"app\": \"shachiku\",\n  \"sealed\": 1,\n  \"kdf\": \"pbkdf2-hmac-sha256\",\n  \"rounds\": $BACKUP_ROUNDS,\n" +
            "  \"salt\": \"${b64.encodeToString(salt)}\",\n  \"iv\": \"${b64.encodeToString(iv)}\",\n  \"ct\": \"${b64.encodeToString(ct)}\"\n}\n"
    }

    /** Opens a sealed backup's parts with the passphrase. Throws when the passphrase is wrong or the file was altered. */
    fun openBackup(salt: String, iv: String, ct: String, rounds: Int, passphrase: String): String {
        val d = Base64.getDecoder()
        val key = backupKey(passphrase, d.decode(salt), rounds)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, d.decode(iv)))
        return String(cipher.doFinal(d.decode(ct)), Charsets.UTF_8)
    }
}
