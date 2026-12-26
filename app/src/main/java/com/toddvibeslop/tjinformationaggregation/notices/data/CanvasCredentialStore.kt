package com.toddvibeslop.tjinformationaggregation.notices.data

import android.content.Context
import com.toddvibeslop.tjinformationaggregation.notices.CanvasFeeds
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import android.util.AtomicFile
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CanvasCredential(
    val token: String,
    val accountKey: String,
    val userId: String? = null,
    val feeds: CanvasFeeds? = null,
) {
    /** An unbound legacy partition needs an explicit choice before a different token can use it. */
    fun matchesAccount(newUserId: String, newToken: String, reuseLegacy: Boolean?): Boolean? = when {
        userId != null -> userId == newUserId
        token == newToken -> true
        else -> reuseLegacy
    }
}

/**
 * Stores the user-supplied Canvas access token as AES-GCM ciphertext in noBackupFilesDir.
 * The non-exportable AES key lives in Android Keystore and never enters app storage.
 */
class CanvasCredentialStore(context: Context) {
    private val file = File(context.noBackupFilesDir, "canvas_credential.v1")
    private val atomicFile = AtomicFile(file)
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun load(): CanvasCredential? = withContext(Dispatchers.IO) {
        mutex.withLock { readLocked() }
    }

    suspend fun save(credential: CanvasCredential) = withContext(Dispatchers.IO) {
        mutex.withLock { writeLocked(credential) }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            atomicFile.delete()
            runCatching {
                val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
                if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS)
            }
        }
    }

    private fun readLocked(): CanvasCredential? {
        if (!file.exists()) return null
        return runCatching {
            val bytes = atomicFile.readFully()
            require(bytes.size > HEADER_SIZE + 16)
            require(bytes[0].toInt() == FORMAT_VERSION)
            val ivLength = bytes[1].toInt() and 0xFF
            require(ivLength in 12..16)
            val iv = bytes.copyOfRange(2, 2 + ivLength)
            val ciphertext = bytes.copyOfRange(2 + ivLength, bytes.size)
            val key = existingKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
            json.decodeFromString<CanvasCredential>(plain)
        }.getOrNull()
    }

    private fun writeLocked(credential: CanvasCredential) {
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // Keystore generates a fresh random IV for every encryption operation.
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(json.encodeToString(credential).toByteArray(Charsets.UTF_8))
        val bytes = ByteArray(2 + iv.size + ciphertext.size)
        bytes[0] = FORMAT_VERSION.toByte()
        bytes[1] = iv.size.toByte()
        iv.copyInto(bytes, 2)
        ciphertext.copyInto(bytes, 2 + iv.size)
        file.parentFile?.mkdirs()
        val output = atomicFile.startWrite()
        try {
            output.write(bytes)
            atomicFile.finishWrite(output)
        } catch (error: Exception) {
            atomicFile.failWrite(output)
            throw error
        }
    }

    private fun existingKey(): SecretKey? = runCatching {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        store.getKey(ALIAS, null) as? SecretKey
    }.getOrNull()

    private fun getOrCreateKey(): SecretKey {
        existingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "juji_canvas_access_token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val FORMAT_VERSION = 1
        const val HEADER_SIZE = 2
    }
}
