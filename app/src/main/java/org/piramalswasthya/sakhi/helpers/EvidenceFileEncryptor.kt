package org.piramalswasthya.sakhi.helpers

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EvidenceFileEncryptor @Inject constructor() {

    companion object {
        const val KEY_ALIAS = "flw_consent_evidence_key"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_LENGTH_BITS = 128
        private const val FORMAT_VERSION = 1
        private const val BUFFER_SIZE = 8192
    }

    internal var keyProvider: () -> SecretKey = ::keystoreKey

    fun encrypt(source: File, target: File) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        val iv = cipher.iv
        try {
            target.outputStream().use { out ->
                out.write(FORMAT_VERSION)
                out.write(iv.size)
                out.write(iv)
                CipherOutputStream(out, cipher).use { cipherOut ->
                    source.inputStream().use { it.copyTo(cipherOut, BUFFER_SIZE) }
                }
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    fun openDecrypted(source: File): InputStream {
        val input = FileInputStream(source)
        try {
            val version = input.read()
            if (version != FORMAT_VERSION) throw IOException("Unknown evidence file format: $version")
            val ivLength = input.read()
            if (ivLength <= 0) throw IOException("Invalid evidence file header")
            val iv = ByteArray(ivLength)
            if (readFully(input, iv) != ivLength) throw IOException("Truncated evidence file header")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
            return CipherInputStream(input, cipher)
        } catch (e: Exception) {
            input.close()
            throw e
        }
    }

    fun decryptTo(source: File, target: File) {
        try {
            openDecrypted(source).use { input ->
                target.outputStream().use { input.copyTo(it, BUFFER_SIZE) }
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }

    private fun keystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}
