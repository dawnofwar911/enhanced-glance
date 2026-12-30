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

import org.json.JSONObject

/**
 * The keys and sign-ins a backup can carry, only ever written to a file inside a [SecretBox].
 * Each part is null when the app has nothing saved for it.
 */
data class BackupSecrets(
    val octopus: Energy? = null,
    val homeAssistant: HomeAssistant? = null,
    val googleHome: GoogleHome? = null,
    val cardsApiKey: String? = null,
) {
    data class Energy(val apiKey: String, val account: String) {
        override fun toString() = "Energy(account=$account)"
    }

    data class HomeAssistant(val baseUrl: String, val token: String) {
        override fun toString() = "HomeAssistant(baseUrl=$baseUrl)"
    }

    data class GoogleHome(val masterToken: String, val androidId: String, val email: String?) {
        override fun toString() = "GoogleHome(email=$email)"
    }

    val isEmpty get() = octopus == null && homeAssistant == null && googleHome == null && cardsApiKey == null

    /** Names of what is inside, for the import preview. Never a value. */
    fun parts(): List<Part> = buildList {
        if (octopus != null) add(Part.OCTOPUS)
        if (homeAssistant != null) add(Part.HOME_ASSISTANT)
        if (googleHome != null) add(Part.GOOGLE_HOME)
        if (cardsApiKey != null) add(Part.CARDS_API)
    }

    enum class Part { OCTOPUS, HOME_ASSISTANT, GOOGLE_HOME, CARDS_API }

    override fun toString() = "BackupSecrets(${parts().joinToString()})"

    fun toJson(): JSONObject = JSONObject().apply {
        octopus?.let { put("octopus", JSONObject().put("apiKey", it.apiKey).put("account", it.account)) }
        homeAssistant?.let { put("homeAssistant", JSONObject().put("baseUrl", it.baseUrl).put("token", it.token)) }
        googleHome?.let {
            put("googleHome", JSONObject().put("masterToken", it.masterToken).put("androidId", it.androidId).put("email", it.email ?: ""))
        }
        cardsApiKey?.let { put("cardsApiKey", it) }
    }

    companion object {
        /** Reads [toJson]'s output; parts that are missing or incomplete are left out. */
        fun fromJson(json: JSONObject): BackupSecrets {
            fun JSONObject.text(name: String) = optString(name).trim()
            val octopus = json.optJSONObject("octopus")
                ?.let { Energy(it.text("apiKey"), it.text("account")) }
                ?.takeIf { it.apiKey.isNotEmpty() || it.account.isNotEmpty() }
            val ha = json.optJSONObject("homeAssistant")
                ?.let { HomeAssistant(it.text("baseUrl"), it.text("token")) }
                ?.takeIf { it.baseUrl.isNotEmpty() || it.token.isNotEmpty() }
            val google = json.optJSONObject("googleHome")
                ?.let { GoogleHome(it.text("masterToken"), it.text("androidId"), it.text("email").takeIf { e -> e.isNotEmpty() }) }
                ?.takeIf { it.masterToken.isNotEmpty() && it.androidId.isNotEmpty() }
            val cards = json.text("cardsApiKey").takeIf { it.isNotEmpty() }
            return BackupSecrets(octopus, ha, google, cards)
        }

        fun seal(secrets: BackupSecrets, password: CharArray, iterations: Int = SecretBox.ITERATIONS): JSONObject {
            val plain = secrets.toJson().toString().toByteArray(Charsets.UTF_8)
            try {
                return SecretBox.seal(plain, password, iterations)
            } finally {
                plain.fill(0)
            }
        }

        /** Throws [SecretBox.SecretBoxException] on a wrong password or a changed file. */
        fun open(box: JSONObject, password: CharArray): BackupSecrets {
            val plain = SecretBox.open(box, password)
            try {
                val json = runCatching { JSONObject(String(plain, Charsets.UTF_8)) }
                    .getOrElse { throw SecretBox.SecretBoxException(SecretBox.Failure.CORRUPT) }
                return fromJson(json)
            } finally {
                plain.fill(0)
            }
        }
    }
}
