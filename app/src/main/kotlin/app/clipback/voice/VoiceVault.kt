package app.clipback.voice

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the voiceprint encrypted with a key that lives in the phone's Android Keystore and can't be
 * copied out of it. Holds numbers only, never recordings.
 */
class VoiceVault(context: Context) {
    private val file = File(context.applicationContext.noBackupFilesDir, "voiceprint")

    fun exists() = file.isFile

    fun load(): List<FloatArray> {
        if (!file.isFile) return emptyList()
        return try {
            val raw = ByteBuffer.wrap(file.readBytes())
            val iv = ByteArray(raw.get().toInt()).also { raw.get(it) }
            val sealed = ByteArray(raw.remaining()).also { raw.get(it) }
            val c = Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, key()!!, GCMParameterSpec(128, iv)) }
            val b = ByteBuffer.wrap(c.doFinal(sealed))
            val count = b.int
            val dim = b.int
            List(count) { FloatArray(dim) { b.float } }
        } catch (_: Exception) {
            emptyList() // Key or file is damaged. The person is asked to teach it again.
        }
    }

    fun save(prints: List<FloatArray>) {
        if (prints.isEmpty()) return delete()
        val b = ByteBuffer.allocate(8 + prints.size * prints[0].size * 4).putInt(prints.size).putInt(prints[0].size)
        for (p in prints) for (x in p) b.putFloat(x)
        val c = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key() ?: newKey()) }
        val sealed = c.doFinal(b.array())
        b.array().fill(0)
        val tmp = File(file.path + ".new")
        tmp.outputStream().use { it.write(c.iv.size); it.write(c.iv); it.write(sealed); it.fd.sync() }
        if (!tmp.renameTo(file)) { tmp.delete(); error("Couldn't store the voiceprint") }
    }

    /** Removes the voiceprint and destroys its key, so any leftover copy can't be read. */
    fun delete() {
        file.delete()
        runCatching { store().deleteEntry(ALIAS) }
    }

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key() = store().getKey(ALIAS, null) as SecretKey?
    private fun newKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
        init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build(),
        )
        generateKey()
    }

    private companion object {
        const val ALIAS = "voiceprint"
        const val MODE = "AES/GCM/NoPadding"
    }
}
