package com.sudocodyk.buddylist.data

import io.socket.client.IO
import io.socket.client.Socket
import io.socket.engineio.client.transports.Polling
import io.socket.engineio.client.transports.WebSocket
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Socket.IO connection to the BlueBubbles server (server: socket.io v4 with allowEIO3; auth is the
 * "password"/"guid" handshake query parameter, checked in the server's allowRequest hook).
 *
 * Uses forceNew = true + synchronized lifecycle so Wi-Fi <-> 5G handoffs and UI <-> KeepAliveService
 * transitions never reuse a stale cached Manager or leak duplicate sockets.
 */
class RealtimeClient(
    private val baseUrl: HttpUrl,
    private val password: String,
    private val http: OkHttpClient,
    private val listener: Listener,
    private val webSocketHttp: OkHttpClient = http,
) {
    interface Listener {
        fun onConnected()
        fun onDisconnected(reason: String)
        fun onNewMessage(json: JSONObject)
        fun onUpdatedMessage(json: JSONObject)
        fun onTyping(chatGuid: String, display: Boolean)
        fun onChatsChanged()
        fun onMessageSendError(json: JSONObject) {}
    }

    private val lock = Any()

    @Volatile
    private var socket: Socket? = null

    val isConnected: Boolean get() = socket?.connected() == true

    fun connect() {
        val s: Socket = synchronized(lock) {
            if (socket != null) return
            // Same rule as the REST client: the handshake carries the password, so no cleartext to public hosts.
            if (com.sudocodyk.buddylist.domain.ServerUrlPolicy.cleartextError(baseUrl.scheme, baseUrl.host) != null) {
                listener.onDisconnected(com.sudocodyk.buddylist.domain.ServerUrlPolicy.HTTPS_REQUIRED)
                return
            }
            val opts = IO.Options.builder()
                .setForceNew(true)
                .setMultiplex(false)
                .setQuery("password=" + URLEncoder.encode(password, "UTF-8"))
                .setTransports(arrayOf(WebSocket.NAME, Polling.NAME))
                .setReconnection(true)
                .setReconnectionDelay(1_000)
                .setReconnectionDelayMax(30_000)
                .setTimeout(20_000)
                .setExtraHeaders(
                    mapOf(
                        "ngrok-skip-browser-warning" to listOf("true"),
                        "skip_zrok_interstitial" to listOf("true"),
                    )
                )
                .build()
            opts.callFactory = http
            opts.webSocketFactory = webSocketHttp
            val origin = baseUrl.newBuilder().encodedPath("/").query(null).build().toString().trimEnd('/')
            val created = IO.socket(java.net.URI.create(origin), opts)
            created.on(Socket.EVENT_CONNECT) { listener.onConnected() }
            created.on(Socket.EVENT_DISCONNECT) { args -> listener.onDisconnected(args.firstOrNull()?.toString() ?: "disconnected") }
            created.on(Socket.EVENT_CONNECT_ERROR) { args ->
                val a = args.firstOrNull()
                val msg = when (a) {
                    is JSONObject -> a.optString("message", a.toString())
                    is Throwable -> a.message ?: a.javaClass.simpleName
                    else -> a?.toString() ?: "connect error"
                }
                listener.onDisconnected(msg)
            }
            created.on("new-message") { args -> (args.firstOrNull() as? JSONObject)?.let(listener::onNewMessage) }
            created.on("updated-message") { args -> (args.firstOrNull() as? JSONObject)?.let(listener::onUpdatedMessage) }
            created.on("message-send-error") { args -> (args.firstOrNull() as? JSONObject)?.let(listener::onMessageSendError) }
            created.on("typing-indicator") { args ->
                val o = args.firstOrNull() as? JSONObject ?: return@on
                val guid = o.optString("guid").takeIf { it.isNotBlank() } ?: return@on
                listener.onTyping(guid, o.optBoolean("display", false))
            }
            for (ev in listOf("group-name-change", "participant-added", "participant-removed", "participant-left")) {
                created.on(ev) { listener.onChatsChanged() }
            }
            socket = created
            created
        }
        s.connect()
    }

    fun disconnect() {
        val old = synchronized(lock) {
            val prev = socket
            socket = null
            prev
        }
        old?.let {
            it.off()
            it.disconnect()
            it.close()
        }
    }
}
