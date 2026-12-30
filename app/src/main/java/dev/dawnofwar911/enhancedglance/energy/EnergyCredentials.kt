/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Glance changes)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.dawnofwar911.enhancedglance.energy

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * An energy supplier account the user entered (API key and account number), in no-backup storage,
 * encrypted with an AES-GCM key that never leaves the Android Keystore. Never logged; only ever
 * sent to that supplier. Origami's OctopusCredentials, made per supplier: each [EnergyProvider]
 * that reads an account gets its own file ([dirName]) and Keystore key ([keyAlias]).
 */
open class EnergyCredentials(
    context: Context,
    dirName: String,
    private val keyAlias: String,
    /** Cleans what the user typed as the account number before it is stored (and reaches a URL). */
    private val cleanAccount: (String) -> String = { defaultCleanAccount(it) },
    /** Called after the details change, so the supplier can drop caches made with the old ones. */
    private val onChange: () -> Unit = {},
) {

    data class Config(val apiKey: String, val account: String) {
        override fun toString() = "Config(account=$account)"
    }

    private val dir = File(context.noBackupFilesDir, dirName).apply { mkdirs() }
    private val file = File(dir, "credentials.bin")

    private val _config = MutableStateFlow(load())
    val config: StateFlow<Config?> = _config.asStateFlow()

    /** "••••abcd" for settings; never the whole key. */
    fun maskedKey(): String? = _config.value?.apiKey?.takeIf { it.isNotEmpty() }?.let { "••••" + it.takeLast(4) }

    @Synchronized
    fun save(apiKey: String?, account: String?) {
        val current = _config.value
        val key = apiKey?.trim()?.takeIf { it.isNotEmpty() } ?: current?.apiKey.orEmpty()
        val acct = account?.let { cleanAccount(it) } ?: current?.account.orEmpty()
        val json = JSONObject().put("apiKey", key).put("account", acct)
        runCatching { file.writeBytes(encrypt(json.toString().toByteArray(Charsets.UTF_8))) }
            .onFailure { Log.d(TAG, "Couldn't save account details: ${it.javaClass.simpleName}") }
        onChange()
        _config.value = Config(key, acct).takeIf { it.apiKey.isNotEmpty() || it.account.isNotEmpty() }
    }

    @Synchronized
    fun clear() {
        file.delete()
        runCatching { keyStore().deleteEntry(keyAlias) }
        onChange()
        _config.value = null
    }

    /** Both parts entered. */
    val complete get() = _config.value?.let { it.apiKey.isNotEmpty() && it.account.isNotEmpty() } == true

    private fun load(): Config? {
        if (!file.exists()) return null
        return runCatching {
            val json = JSONObject(String(decrypt(file.readBytes()), Charsets.UTF_8))
            Config(json.optString("apiKey"), json.optString("account"))
        }.onFailure { Log.d(TAG, "Stored account details unreadable: ${it.javaClass.simpleName}") }.getOrNull()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun key(): SecretKey {
        val keyStore = keyStore()
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        return byteArrayOf(FORMAT_VERSION, iv.size.toByte()) + iv + cipher.doFinal(plain)
    }

    private fun decrypt(blob: ByteArray): ByteArray {
        require(blob.size > 2 && blob[0] == FORMAT_VERSION)
        val ivSize = blob[1].toInt()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob.copyOfRange(2, 2 + ivSize)))
        return cipher.doFinal(blob, 2 + ivSize, blob.size - 2 - ivSize)
    }

    companion object {
        private const val TAG = "EnergyCredentials"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val FORMAT_VERSION: Byte = 1

        /** "a-1234abcd " → "A-1234ABCD"; only letters, digits and dashes reach a URL. */
        fun defaultCleanAccount(raw: String): String = raw.trim().uppercase().filter { it.isLetterOrDigit() || it == '-' }
    }
}
