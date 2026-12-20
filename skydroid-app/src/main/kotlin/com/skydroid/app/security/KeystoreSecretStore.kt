package com.skydroid.app.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES-256-GCM secret store for API keys.
 * Never writes keys in plaintext, logs values, or includes them in backups.
 */
class KeystoreSecretStore(context: Context) {
    enum class Name(val key: String) {
        OPENROUTER("openrouter"),
        SONIOX("soniox"),
        CEREBRAS("cerebras"),
        GMI("gmi"),
        CUSTOM_API_KEY("custom_api_key"),
    }

    private val file = File(context.noBackupFilesDir, "skydroid.secrets.enc")
    private val alias = "skydroid.secrets.master"
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    fun get(name: Name): String? = synchronized(lock) {
        loadMap()[name.key]?.takeIf { it.isNotEmpty() }
    }

    fun set(name: Name, value: String): Boolean = synchronized(lock) {
        try {
            val map = loadMap().toMutableMap()
            map[name.key] = value
            saveMap(map)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun remove(name: Name): Boolean = synchronized(lock) {
        try {
            val map = loadMap().toMutableMap()
            map.remove(name.key)
            saveMap(map)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun present(): Map<String, Boolean> = synchronized(lock) {
        val map = loadMap()
        Name.entries.associate { it.key to !map[it.key].isNullOrEmpty() }
    }

    private fun loadMap(): Map<String, String> {
        if (!file.isFile) return emptyMap()
        return try {
            val raw = file.readBytes()
            if (raw.size < 13) return emptyMap()
            val iv = raw.copyOfRange(0, 12)
            val ct = raw.copyOfRange(12, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(ct).toString(Charsets.UTF_8)
            val obj = json.parseToJsonElement(plain).jsonObject
            obj.mapNotNull { (k, v) -> v.jsonPrimitive.contentOrNull?.let { k to it } }.toMap()
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun saveMap(map: Map<String, String>) {
        val payload = JsonObject(map.mapValues { JsonPrimitive(it.value) }).toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, masterKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(payload)
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeBytes(iv + ct)
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    @Suppress("unused")
    private fun unusedBase64Hint() = Base64.NO_WRAP
}
