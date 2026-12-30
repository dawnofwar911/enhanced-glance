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

import dev.dawnofwar911.enhancedglance.backup.GlanceBackup.Kind
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupSecretsTest {
    private val secrets = BackupSecrets(
        octopus = BackupSecrets.Energy("sk_live_abcdefgh12345678", "A-1234ABCD"),
        homeAssistant = BackupSecrets.HomeAssistant("https://ha.example.test:8123", "eyJhbGciOi.long.lived"),
        googleHome = BackupSecrets.GoogleHome("aas_et/master-token-value", "0123456789abcdef", "someone@example.test"),
        cardsApiKey = "k7mq2-abcde-fghjk-mnpqr",
    )
    private val password = "correct horse battery"
    private val known = mapOf("enable_smartspace_f1" to Kind.BOOL)

    private fun failure(block: () -> Unit): SecretBox.Failure? = try {
        block(); null
    } catch (e: SecretBox.SecretBoxException) {
        e.failure
    }

    @Test
    fun `round trip through a backup file`() {
        val box = BackupSecrets.seal(secrets, password.toCharArray())
        val json = GlanceBackup.encode(mapOf("enable_smartspace_f1" to true), 1L, "test", box)
        val parsed = GlanceBackup.decode(json, known)
        assertEquals(mapOf("enable_smartspace_f1" to true), parsed.values)
        val opened = BackupSecrets.open(parsed.secrets!!, password.toCharArray())
        assertEquals(secrets, opened)
        assertEquals(BackupSecrets.Part.entries, opened.parts())
    }

    @Test
    fun `nothing secret is in plain text and each export is unique`() {
        val a = GlanceBackup.encode(emptyMap(), 1L, "test", BackupSecrets.seal(secrets, password.toCharArray()))
        val b = GlanceBackup.encode(emptyMap(), 1L, "test", BackupSecrets.seal(secrets, password.toCharArray()))
        listOf("sk_live", "A-1234ABCD", "ha.example", "eyJhbG", "master-token", "0123456789abcdef", "someone@", "k7mq2", password)
            .forEach { assertFalse("leaked $it", a.contains(it)) }
        val boxA = JSONObject(a).getJSONObject("secrets")
        val boxB = JSONObject(b).getJSONObject("secrets")
        assertTrue(boxA.getInt("iterations") >= 310_000)
        assertEquals("PBKDF2WithHmacSHA256", boxA.getString("kdf"))
        assertEquals("AES-256-GCM", boxA.getString("cipher"))
        assertFalse(boxA.getString("salt") == boxB.getString("salt"))
        assertFalse(boxA.getString("nonce") == boxB.getString("nonce"))
        assertFalse(boxA.getString("data") == boxB.getString("data"))
    }

    @Test
    fun `wrong password is a clear failure and the settings still restore`() {
        val json = GlanceBackup.encode(mapOf("enable_smartspace_f1" to true), 1L, "test", BackupSecrets.seal(secrets, password.toCharArray()))
        val parsed = GlanceBackup.decode(json, known)
        assertEquals(SecretBox.Failure.WRONG_PASSWORD, failure { BackupSecrets.open(parsed.secrets!!, "correct horse battery!".toCharArray()) })
        assertEquals(mapOf("enable_smartspace_f1" to true), parsed.values)
    }

    @Test
    fun `tampered file is refused`() {
        val box = BackupSecrets.seal(secrets, password.toCharArray())
        fun with(name: String, value: Any) = JSONObject(box.toString()).put(name, value)
        val data = Base64.getDecoder().decode(box.getString("data"))
        data[data.size / 2] = (data[data.size / 2].toInt() xor 1).toByte()
        val flipped = with("data", Base64.getEncoder().encodeToString(data))
        assertEquals(SecretBox.Failure.WRONG_PASSWORD, failure { BackupSecrets.open(flipped, password.toCharArray()) })
        val salt = Base64.getDecoder().decode(box.getString("salt")).also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertEquals(SecretBox.Failure.WRONG_PASSWORD, failure { BackupSecrets.open(with("salt", Base64.getEncoder().encodeToString(salt)), password.toCharArray()) })
        // Fewer iterations than the floor, a different cipher or broken base64: a damaged file, not a password problem.
        assertEquals(SecretBox.Failure.CORRUPT, failure { BackupSecrets.open(with("iterations", 1000), password.toCharArray()) })
        assertEquals(SecretBox.Failure.CORRUPT, failure { BackupSecrets.open(with("cipher", "AES-128-CBC"), password.toCharArray()) })
        assertEquals(SecretBox.Failure.CORRUPT, failure { BackupSecrets.open(with("nonce", "not base64!"), password.toCharArray()) })
        assertEquals(SecretBox.Failure.CORRUPT, failure { BackupSecrets.open(JSONObject(), password.toCharArray()) })
    }

    @Test
    fun `schema 1 backups still import, without a secrets section`() {
        val parsed = GlanceBackup.decode(
            """{"format":"enhanced-glance-backup","schema":1,"settings":{"enable_smartspace_f1":{"t":"b","v":true}}}""",
            known,
        )
        assertEquals(mapOf("enable_smartspace_f1" to true), parsed.values)
        assertNull(parsed.secrets)
        assertNull(JSONObject(GlanceBackup.encode(emptyMap(), 1L, "test")).optJSONObject("secrets"))
        assertEquals(2, JSONObject(GlanceBackup.encode(emptyMap(), 1L, "test")).getInt("schema"))
    }

    @Test
    fun `partial secrets round trip and never print`() {
        val only = BackupSecrets(cardsApiKey = "abcde-fghjk-mnpqr-stuvw")
        val opened = BackupSecrets.open(BackupSecrets.seal(only, password.toCharArray()), password.toCharArray())
        assertEquals(only, opened)
        assertEquals(listOf(BackupSecrets.Part.CARDS_API), opened.parts())
        assertFalse(secrets.toString().contains("sk_live"))
        assertFalse(secrets.toString().contains("master-token"))
        assertFalse(secrets.toString().contains("eyJhbG"))
        assertFalse(secrets.toString().contains("k7mq2"))
        assertTrue(BackupSecrets().isEmpty)
        try {
            SecretBox.seal(ByteArray(1), password.toCharArray(), iterations = 1000)
            fail("weak iteration count accepted")
        } catch (_: IllegalArgumentException) {
        }
    }
}
