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

package dev.dawnofwar911.enhancedglance.f1

import android.util.Log
import dev.dawnofwar911.enhancedglance.f1.core.FeedUpdate
import dev.dawnofwar911.enhancedglance.f1.core.SignalR
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * F1 live timing over OkHttp's WebSocket, following [SignalR]: negotiate (keeping the load
 * balancer's cookies), open the socket with them, handshake, Subscribe, then ping every 15 s.
 * One [Connection] per attempt; the live service reconnects with backoff when it closes.
 */
class F1SignalRClient(base: OkHttpClient = shared) {

    private val client = base.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS) // the socket stays open; SignalR's pings keep it alive
        .pingInterval(0, TimeUnit.SECONDS)
        .build()

    private val negotiateClient = base.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()

    interface Listener {
        /** The Subscribe answer: the full state of every topic. */
        fun onFull(full: JsonObject)
        fun onUpdates(updates: List<FeedUpdate>)
        /** The connection ended ([error] null: closed on purpose). */
        fun onClosed(error: Throwable?)
    }

    class Connection internal constructor(private val scope: CoroutineScope) {
        @Volatile internal var socket: WebSocket? = null
        @Volatile var closed = false
            internal set

        fun close() {
            if (closed) return
            closed = true
            socket?.close(1000, null)
            scope.coroutineContext[Job]?.cancel()
        }
    }

    /** POSTs negotiate: the connection token and the Cookie header for the socket. */
    suspend fun negotiate(): Pair<String, String> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(SignalR.NEGOTIATE_URL)
            .header("User-Agent", USER_AGENT)
            .post(ByteArray(0).toRequestBody(null))
            .build()
        negotiateClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("negotiate HTTP ${response.code}")
            val token = SignalR.connectionToken(response.body.string()) ?: throw IOException("negotiate: no token")
            token to SignalR.cookieHeader(response.headers("Set-Cookie"))
        }
    }

    /** Opens a connection; [listener] hears everything on OkHttp's thread. */
    suspend fun connect(listener: Listener, topics: List<String> = SignalR.TOPICS): Connection {
        val (token, cookies) = negotiate()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val connection = Connection(scope)
        val request = Request.Builder()
            .url(SignalR.socketUrl(token))
            .header("User-Agent", USER_AGENT)
            .apply { if (cookies.isNotEmpty()) header("Cookie", cookies) }
            .build()
        connection.socket = client.newWebSocket(
            request,
            object : WebSocketListener() {
                private var buffer = ""
                private var subscribed = false

                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(SignalR.handshake())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val (records, rest) = SignalR.split(buffer + text)
                    buffer = rest
                    for (record in records) {
                        when (val message = SignalR.parse(record)) {
                            is SignalR.Message.Handshake -> {
                                if (message.error != null) {
                                    fail(webSocket, IOException("handshake: ${message.error}"))
                                    return
                                }
                                if (!subscribed) {
                                    subscribed = true
                                    webSocket.send(SignalR.subscribe(topics))
                                    scope.launch {
                                        while (isActive && !connection.closed) {
                                            delay(SignalR.PING_INTERVAL_MS)
                                            webSocket.send(SignalR.PING)
                                        }
                                    }
                                }
                            }
                            is SignalR.Message.Completion -> {
                                if (message.error != null) Log.d(TAG, "Subscribe failed: ${message.error}")
                                message.result?.let { listener.onFull(it) }
                            }
                            is SignalR.Message.Invocation -> SignalR.updates(message).takeIf { it.isNotEmpty() }?.let { listener.onUpdates(it) }
                            is SignalR.Message.Close -> {
                                fail(webSocket, IOException("server closed: ${message.error}"))
                                return
                            }
                            else -> Unit
                        }
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = finish(null)

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = finish(t)

                private fun fail(webSocket: WebSocket, error: Throwable) {
                    webSocket.cancel()
                    finish(error)
                }

                private fun finish(error: Throwable?) {
                    val wasOpen = !connection.closed
                    connection.closed = true
                    scope.coroutineContext[Job]?.cancel()
                    if (wasOpen) listener.onClosed(error) else listener.onClosed(null)
                }
            },
        )
        return connection
    }

    /**
     * Connects, takes the Subscribe answer (the full state) and closes: one round trip, for the
     * job-mode refresh when the live service can't run. Null when it didn't come in time.
     */
    suspend fun snapshot(timeoutMs: Long = 15_000L): JsonObject? {
        val result = CompletableDeferred<JsonObject?>()
        val connection = try {
            connect(
                object : Listener {
                    override fun onFull(full: JsonObject) {
                        result.complete(full)
                    }
                    override fun onUpdates(updates: List<FeedUpdate>) = Unit
                    override fun onClosed(error: Throwable?) {
                        result.complete(null)
                    }
                },
            )
        } catch (e: IOException) {
            Log.d(TAG, "Snapshot: ${e.javaClass.simpleName}")
            return null
        }
        return try {
            withTimeoutOrNull(timeoutMs) { result.await() }
        } finally {
            connection.close()
        }
    }

    companion object {
        private const val TAG = "F1SignalR"
        private const val USER_AGENT = "BestHTTP"
        val shared: OkHttpClient by lazy { OkHttpClient() }
    }
}
