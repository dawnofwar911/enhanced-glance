/*
 * Copyright (C) 2026 dawnofwar911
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

package dev.dawnofwar911.enhancedglance.backup

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

/**
 * Password encryption for the keys-and-sign-ins section of a backup.
 *
 * AES-256-GCM with a key from PBKDF2-HMAC-SHA256 (600,000 iterations, OWASP's 2023 figure). The
 * random 16-byte salt and 12-byte nonce are stored beside the ciphertext; the KDF parameters are
 * bound in as associated data, so changing any of them, or a single byte of the ciphertext, fails
 * the GCM tag. A wrong password and a changed file look the same from here, by design.
 */
object SecretBox {
    const val VERSION = 1
    const val KDF = "PBKDF2WithHmacSHA256"
    const val CIPHER = "AES/GCM/NoPadding"
    const val ITERATIONS = 600_000
    /** Lower bound accepted on import; anything weaker is treated as a damaged file. */
    const val MIN_ITERATIONS = 310_000
    private const val MAX_ITERATIONS = 10_000_000
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    const val MIN_PASSWORD = 8

    enum class Failure { WRONG_PASSWORD, CORRUPT }

    class SecretBoxException(val failure: Failure) : Exception(failure.name)

    private val random = SecureRandom()
    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()

    /** Seals [plain] with [password]; the password array is left for the caller to wipe. */
    fun seal(plain: ByteArray, password: CharArray, iterations: Int = ITERATIONS): JSONObject {
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS)
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
        val key = derive(password, salt, iterations)
        try {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(aad(iterations, salt))
            val sealed = cipher.doFinal(plain)
            return JSONObject()
                .put("v", VERSION)
                .put("kdf", KDF)
                .put("iterations", iterations)
                .put("salt", b64.encodeToString(salt))
                .put("cipher", "AES-256-GCM")
                .put("nonce", b64.encodeToString(nonce))
                .put("data", b64.encodeToString(sealed))
        } finally {
            key.fill(0)
        }
    }

    /** Opens what [seal] made, or throws [SecretBoxException]. */
    fun open(box: JSONObject, password: CharArray): ByteArray {
        val iterations = box.optInt("iterations", -1)
        if (box.optInt("v", -1) != VERSION || box.optString("kdf") != KDF || box.optString("cipher") != "AES-256-GCM" ||
            iterations !in MIN_ITERATIONS..MAX_ITERATIONS
        ) {
            throw SecretBoxException(Failure.CORRUPT)
        }
        val salt: ByteArray
        val nonce: ByteArray
        val data: ByteArray
        try {
            salt = unb64.decode(box.getString("salt"))
            nonce = unb64.decode(box.getString("nonce"))
            data = unb64.decode(box.getString("data"))
        } catch (e: Exception) {
            throw SecretBoxException(Failure.CORRUPT)
        }
        if (salt.size != SALT_BYTES || nonce.size != NONCE_BYTES || data.size < TAG_BITS / 8) throw SecretBoxException(Failure.CORRUPT)
        val key = derive(password, salt, iterations)
        try {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(aad(iterations, salt))
            return cipher.doFinal(data)
        } catch (e: GeneralSecurityException) {
            throw SecretBoxException(Failure.WRONG_PASSWORD)
        } finally {
            key.fill(0)
        }
    }

    private fun derive(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun aad(iterations: Int, salt: ByteArray): ByteArray =
        "${GlanceBackup.FORMAT}|secrets|v$VERSION|$KDF|$iterations|${b64.encodeToString(salt)}".toByteArray(Charsets.UTF_8)
}
