package app.gagachat.core.network.realtime

import app.gagachat.core.common.util.AppLogger
import app.gagachat.core.network.auth.AuthTokenRefresher
import app.gagachat.core.network.config.SupabaseConfig
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.withTimeout
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.http.HttpStatusCode
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Syntax gate for the compact three-part JWT expected by Supabase Realtime.
 * This is NOT an authentication or signature check: the backend still validates
 * the token. It prevents accidental empty/opaque/publishable keys being sent as
 * the user access_token when a session has expired or changed accounts.
 */
internal fun isCompactJwt(token: String?): Boolean {
    if (token.isNullOrBlank() || token.length > 8192) return false
    val parts = token.split('.')
    return parts.size == 3 && parts.all { part ->
        part.length >= 8 && part.all { c ->
            c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' ||
                c == '_' || c == '-' || c == '='
        }
    }
}

/**
 * Minimal Supabase Realtime (Phoenix channels) client over WebSocket.
 *
 * Design goals (PDF §4, §7, §9.1):
 *  - A single shared connection multiplexes all table subscriptions.
 *  - Delta events only; the client never re-fetches full datasets.
 *  - Automatic reconnect with exponential backoff.
 *  - Duplicate listeners are prevented by keying subscriptions by topic.
 */
@Singleton
class SupabaseRealtimeClient @Inject constructor(
    private val client: HttpClient,
    private val config: SupabaseConfig,
    private val logger: AppLogger,
    private val tokenRefresher: AuthTokenRefresher,
) {

    private val json = Json { ignoreUnknownKeys = true }

    private val _events = MutableSharedFlow<RealtimeEvent>(
        replay = 0,
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<RealtimeEvent> = _events.asSharedFlow()

    private var connectionJob: Job? = null
    private var scope: CoroutineScope? = null
    @Volatile private var activeSession: DefaultClientWebSocketSession? = null
    private val activeTopics = ConcurrentHashMap.newKeySet<String>()
    private val broadcastTopics = ConcurrentHashMap.newKeySet<String>()
    private val refCounter = AtomicInteger()

    @Synchronized
    fun connect(scope: CoroutineScope) {
        this.scope = scope
        if (connectionJob?.isActive == true) return
        connectionJob = scope.launch { runConnectionLoop() }
    }

    @Synchronized
    fun disconnect() {
        connectionJob?.cancel()
        connectionJob = null
        activeTopics.clear()
        broadcastTopics.clear()
        activeSession = null
    }

    /**
     * Subscribe to postgres changes for a table, optionally filtered. Duplicate
     * subscriptions for the same topic are ignored (PDF §4 — no duplicate listeners).
     */
    @Synchronized
    fun subscribe(table: String, filter: String? = null) {
        val topic = topicFor(table, filter)
        if (!activeTopics.add(topic)) return
        val currentScope = scope ?: return
        connect(currentScope)
        // If a connection is already live, join immediately; otherwise the
        // connection loop joins every active topic when it (re)connects.
        val session = activeSession
        if (session != null) {
            currentScope.launch {
                // A newly joined topic must use a refreshed, syntactically valid
                // user JWT. The old code sent cached/empty access_token values,
                // producing repeated MalformedJWT errors on the Realtime socket.
                val token = runCatching { authenticatedAccessToken() }.getOrNull()
                    ?.takeIf(::isCompactJwt)
                if (token != null) {
                    runCatching {
                        session.send(Frame.Text(if (topic in broadcastTopics)
                            joinBroadcastMessage(topic, token) else joinMessage(topic, token)))
                    }
                } else {
                    logger.w(TAG, "Skipping Realtime join until authentication is available")
                }
            }
        }
    }

    /** Leave a topic and stop receiving its deltas. */
    @Synchronized
    fun unsubscribe(table: String, filter: String? = null) {
        val topic = topicFor(table, filter)
        if (!activeTopics.remove(topic)) return
        val session = activeSession ?: return
        val currentScope = scope ?: return
        currentScope.launch {
            runCatching { session.send(Frame.Text(leaveMessage(topic))) }
        }
    }

    /**
     * Joins a raw broadcast topic (no postgres_changes binding). Used by the
     * WebRTC signaling channel, which exchanges ephemeral offer/answer/ICE
     * payloads over `broadcast` rather than the table stream (PDF §8).
     */
    @Synchronized
    fun subscribeBroadcast(topic: String) {
        broadcastTopics.add(topic)
        if (!activeTopics.add(topic)) return
        val currentScope = scope ?: return
        connect(currentScope)
        val session = activeSession
        if (session != null) {
            currentScope.launch {
                val token = runCatching { tokenRefresher.ensureFresh() }.getOrNull()
                    ?.takeIf(::isCompactJwt)
                if (token != null) {
                    runCatching { session.send(Frame.Text(joinBroadcastMessage(topic, token))) }
                } else {
                    logger.w(TAG, "Skipping call-signaling join without a valid access token")
                }
            }
        }
    }

    /** Leaves a raw broadcast topic. */
    @Synchronized
    fun unsubscribeBroadcast(topic: String) {
        broadcastTopics.remove(topic)
        if (!activeTopics.remove(topic)) return
        val session = activeSession ?: return
        val currentScope = scope ?: return
        currentScope.launch {
            runCatching { session.send(Frame.Text(leaveMessage(topic))) }
        }
    }

    /** Sends without joining the recipient's inbox; delivery failures are logged. */
    fun broadcast(topic: String, event: String, payload: JsonObject) {
        val currentScope = scope ?: return
        currentScope.launch {
            try {
                withTimeout(5_000L) {
                    val token = authenticatedAccessToken()
                        ?: return@withTimeout
                    val response = client.post("${config.url}/realtime/v1/api/broadcast") {
                        header("apikey", config.anonKey)
                        header("Authorization", "Bearer $token")
                        contentType(ContentType.Application.Json)
                        setBody(buildJsonObject {
                            putJsonArray("messages") {
                                add(buildJsonObject {
                                    put("topic", topic.removePrefix("realtime:"))
                                    put("event", event)
                                    put("payload", payload)
                                })
                            }
                        }.toString())
                    }
                    check(response.status.value in 200..299) { "Broadcast HTTP ${response.status.value}" }
                }
            } catch (cancelled: kotlinx.coroutines.TimeoutCancellationException) {
                logger.w(TAG, "Call signal delivery timed out")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logger.w(TAG, "Call signal delivery failed", error)
            }
        }
    }

    /**
     * An apparently unexpired token may still be a corrupted or opaque string.
     * One forced refresh repairs that state instead of retrying the same bad JWT
     * every 30 seconds until its recorded expiry.
     */
    private suspend fun authenticatedAccessToken(): String? {
        val cached = tokenRefresher.ensureFresh()
        if (isCompactJwt(cached)) return cached
        return tokenRefresher.ensureFresh(force = true)?.takeIf(::isCompactJwt)
    }

    private fun wireTopic(topic: String): String =
        if (topic.startsWith("realtime:")) topic else "realtime:$topic"

    private fun topicFor(table: String, filter: String?): String =
        if (filter.isNullOrBlank()) "realtime:public:$table" else "realtime:public:$table:$filter"

    /** A rejected WebSocket must not spin forever with an unvalidated token.
     * REST may work under the modern publishable key while a legacy socket
     * handshake is rejected. Attempt both active public API-key formats and
     * refresh the user token on 401; never downgrade user authorization.
     */
    private suspend fun openAuthenticatedSocket(): DefaultClientWebSocketSession {
        val token = tokenRefresher.ensureFresh()
        check(!token.isNullOrBlank()) { "Realtime auth unavailable; sign in again" }
        var lastUnauthorized: ClientRequestException? = null
        for (url in config.realtimeSocketUrls) {
            try {
                return client.webSocketSession(url)
            } catch (e: ClientRequestException) {
                if (e.response.status != HttpStatusCode.Unauthorized) throw e
                lastUnauthorized = e
                // The interceptor already retries once. An explicit refresh
                // here ensures the NEXT key attempt gets the latest JWT.
                if (tokenRefresher.ensureFresh(force = true).isNullOrBlank()) {
                    throw IllegalStateException("Realtime token refresh rejected")
                }
            }
        }
        throw lastUnauthorized ?: IllegalStateException("No Realtime API key configured")
    }

    private suspend fun runConnectionLoop() {
        var backoff = 1_000L
        while (currentCoroutineContext().isActive) {
            try {
                // Realtime joins are authenticated with the access token, so make
                // sure it is fresh before (re)connecting -- otherwise the socket
                // connects but every channel join is rejected and live message
                // delivery silently stops until the app is restarted.
                val initialToken = try {
                    authenticatedAccessToken()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    logger.w(TAG, "Realtime authentication refresh unavailable", error)
                    null
                }
                val token = initialToken?.takeIf(::isCompactJwt)
                if (token == null) {
                    // Do not open sockets with absent/invalid user credentials.
                    // Reconnect is also triggered on login by RealtimeCoordinator.
                    _events.tryEmit(RealtimeEvent.ConnectionError("Realtime authentication unavailable"))
                    delay(backoff)
                    backoff = (backoff * 2).coerceAtMost(30_000L)
                    continue
                }
                // Multi-URL + 401-refresh handshake. REST may work under the
                // modern publishable key while a legacy socket handshake is
                // rejected; never downgrade user authorization.
                val session = openAuthenticatedSocket()
                try {
                    logger.i(TAG, "Realtime connected")
                    backoff = 1_000L
                    activeSession = session
                    // Join all currently active topics.
                    activeTopics.toList().forEach { topic ->
                        session.send(Frame.Text(if (topic in broadcastTopics)
                            joinBroadcastMessage(topic, token) else joinMessage(topic, token)))
                    }
                    // Heartbeat loop. `session` is a CoroutineScope, so the
                    // heartbeat is scoped to the lifetime of the connection.
                    val heartbeat = session.launch {
                        while (isActive) {
                            delay(25_000)
                            session.send(Frame.Text(heartbeatMessage()))
                            val token = authenticatedAccessToken()?.takeIf(::isCompactJwt)
                            checkNotNull(token) { "Realtime access token unavailable" }
                            activeTopics.toList().forEach { topic ->
                                session.send(Frame.Text(buildJsonObject {
                                    put("topic", wireTopic(topic))
                                    put("event", "access_token")
                                    putJsonObject("payload") { put("access_token", token) }
                                    put("ref", refCounter.incrementAndGet().toString())
                                }.toString()))
                            }
                        }
                    }
                    for (frame in session.incoming) {
                        if (frame is Frame.Text) {
                            runCatching { handleFrame(frame.readText()) }
                                .onFailure { logger.w(TAG, "Ignoring malformed realtime frame", it) }
                        }
                    }
                    heartbeat.cancel()
                } finally {
                    activeSession = null
                    runCatching { session.close() }
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                activeSession = null
                logger.w(TAG, "Realtime disconnected: ${t.message}")
                _events.tryEmit(RealtimeEvent.ConnectionError(t.message ?: "disconnected"))
            }
            delay(backoff)
            // Throttle long-lived invalid sessions: 401 reconnect storms
            // otherwise spam the Supabase gateway and drain phone battery.
            backoff = (backoff * 2).coerceAtMost(120_000L)
        }
    }

    private fun handleFrame(text: String) {
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        val event = obj["event"]?.jsonPrimitive?.content ?: return
        val wire = obj["topic"]?.jsonPrimitive?.content ?: ""
        val logical = wire.removePrefix("realtime:")
        val topic = if (logical in broadcastTopics) logical else wire
        when (event) {
            "phx_reply" -> {
                val status = obj["payload"]?.jsonObject?.get("status")?.jsonPrimitive?.content
                if (topic == "phoenix") return
                if (status == "ok") _events.tryEmit(RealtimeEvent.Subscribed(topic))
                else _events.tryEmit(RealtimeEvent.Failure(topic, status ?: "error"))
            }
            "postgres_changes" -> parsePostgresChange(obj)
            "broadcast" -> parseBroadcast(topic, obj)
            "phx_error", "phx_close" -> _events.tryEmit(RealtimeEvent.Unsubscribed(topic))
        }
    }

    private fun parseBroadcast(topic: String, obj: JsonObject) {
        val payload = obj["payload"]?.jsonObject ?: return
        val event = payload["event"]?.jsonPrimitive?.content ?: return
        val data = payload["payload"]?.jsonObject ?: JsonObject(emptyMap())
        _events.tryEmit(RealtimeEvent.Broadcast(topic, event, data))
    }

    private fun parsePostgresChange(obj: JsonObject) {
        val data = obj["payload"]?.jsonObject?.get("data")?.jsonObject ?: return
        val type = data["type"]?.jsonPrimitive?.content ?: return
        val table = data["table"]?.jsonPrimitive?.content ?: return
        val record = data["record"]?.jsonObject ?: JsonObject(emptyMap())
        val oldRecord = data["old_record"]?.jsonObject
        val changeType = runCatching { ChangeType.valueOf(type.uppercase()) }.getOrNull() ?: return
        _events.tryEmit(RealtimeEvent.PostgresChange(table, changeType, record, oldRecord))
    }

    private fun joinMessage(topic: String, token: String): String {
        val table = topic.substringAfterLast("public:").substringBefore(":")
        val filter = topic.substringAfter("$table:", "").takeIf { it.isNotBlank() }
        val payload = buildJsonObject {
            putJsonObject("config") {
                putJsonObject("broadcast") { put("self", false) }
                putJsonObject("presence") { put("key", "") }
                putJsonArray("postgres_changes") {
                    add(
                        buildJsonObject {
                            put("event", "*")
                            put("schema", "public")
                            put("table", table)
                            if (filter != null) put("filter", filter)
                        },
                    )
                }
            }
            put("access_token", token)
        }
        return buildJsonObject {
            put("topic", wireTopic(topic))
            put("event", "phx_join")
            put("payload", payload)
            put("ref", refCounter.incrementAndGet().toString())
        }.toString()
    }

    private fun joinBroadcastMessage(topic: String, token: String): String {
        val payload = buildJsonObject {
            putJsonObject("config") {
                putJsonObject("broadcast") { put("self", false) }
                putJsonObject("presence") { put("key", "") }
            }
            put("access_token", token)
        }
        return buildJsonObject {
            put("topic", wireTopic(topic))
            put("event", "phx_join")
            put("payload", payload)
            put("ref", refCounter.incrementAndGet().toString())
        }.toString()
    }

    private fun leaveMessage(topic: String): String = buildJsonObject {
        put("topic", wireTopic(topic))
        put("event", "phx_leave")
        put("payload", buildJsonObject {})
        put("ref", refCounter.incrementAndGet().toString())
    }.toString()

    private fun heartbeatMessage(): String = buildJsonObject {
        put("topic", "phoenix")
        put("event", "heartbeat")
        put("payload", buildJsonObject {})
        put("ref", refCounter.incrementAndGet().toString())
    }.toString()

    private companion object {
        const val TAG = "Realtime"
    }
}
