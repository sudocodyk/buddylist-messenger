package com.sudocodyk.buddylist.data

import android.annotation.SuppressLint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import com.sudocodyk.buddylist.domain.ServerUrlPolicy

/** Everything that can go wrong talking to the server, phrased for AIM-style error dialogs. */
sealed class BbError(message: String) : Exception(message) {
    class BadUrl(val url: String) : BbError("That server address doesn't look right.")
    class Unreachable(cause: String) : BbError(cause)
    class BadPassword : BbError("The password you entered is incorrect.")
    class Throttled : BbError("Too many failed sign-on attempts. The server is refusing new attempts for a few minutes.")
    class NotBlueBubbles : BbError("The server answered, but it doesn't look like a BlueBubbles server.")
    class Tls(cause: String) : BbError(cause)
    class Server(
        val code: Int,
        msg: String,
        /** Apple chat.db error code from the attached message (data.error), when the server included it. */
        val appleError: Int? = null,
        /** error.message from the server body, when different from [msg]. */
        val detail: String? = null,
    ) : BbError(msg)
    /** Plain http:// to a server on the public internet (the password would travel in the clear). */
    class Insecure : BbError(ServerUrlPolicy.HTTPS_REQUIRED)
}

/** Thrown by the network guard when a request would send the password over cleartext to a public host. */
class CleartextBlockedException(host: String) : IOException("Blocked plain http:// to public host $host: " + ServerUrlPolicy.HTTPS_REQUIRED)

/**
 * Thin REST client for the BlueBubbles Server API v1.
 *
 * Auth: every request carries the server password as the "password" query parameter
 * (bluebubbles-server AuthMiddleware accepts guid / password / token).
 */
class BlueBubblesClient(
    val baseUrl: HttpUrl,
    private val password: String,
    trustSelfSigned: Boolean,
) {
    init {
        // Never build a client that would send the password in the clear to a public host.
        if (validate(baseUrl) != null) throw BbError.Insecure()
    }

    val http: OkHttpClient = buildHttpClient(trustSelfSigned)
    val realtimeHttp: OkHttpClient = http.newBuilder().pingInterval(25, TimeUnit.SECONDS).build()
    private val sendHttp: OkHttpClient = http.newBuilder().readTimeout(150, TimeUnit.SECONDS).writeTimeout(90, TimeUnit.SECONDS).build()

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        /** Accepts "my.ngrok.app", "https://x.trycloudflare.com/", "192.168.1.5:1234", ".../api/v1". */
        fun normalizeUrl(raw: String): HttpUrl? {
            var s = raw.trim().trimEnd('/')
            if (s.isEmpty()) return null
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) {
                // No scheme typed: plain http only for home-network / Tailscale addresses, https for everything else.
                val host = hostOf(s)
                s = (if (host != null && ServerUrlPolicy.isLocalHost(host)) "http://" else "https://") + s
            }
            s = s.replace(Regex("/api/v1/?$", RegexOption.IGNORE_CASE), "")
            val url = s.toHttpUrlOrNull() ?: return null
            if (url.host.isBlank()) return null
            return url
        }

        /** The host part of a scheme-less address ("192.168.1.5:1234/x" -> "192.168.1.5", "[fd7a::1]:1234" -> "fd7a::1"). */
        internal fun hostOf(noScheme: String): String? {
            val authority = noScheme.substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
            if (authority.isEmpty()) return null
            if (authority.startsWith("[")) return authority.substringAfter('[').substringBefore(']').takeIf { it.isNotEmpty() }
            return authority.substringBefore(':').takeIf { it.isNotEmpty() }
        }

        /** null when [url] is safe to sign on to; otherwise the message to show (http:// to a public host). */
        fun validate(url: HttpUrl): String? = ServerUrlPolicy.cleartextError(url.scheme, url.host)

        /** Same check for a raw address typed in Setup. */
        fun validate(raw: String): String? {
            val url = normalizeUrl(raw) ?: return "That server address doesn't look right."
            return validate(url)
        }

        fun buildHttpClient(trustSelfSigned: Boolean): OkHttpClient {
            val b = OkHttpClient.Builder()
                // Checked on every network hop (including redirects, image loads and the Socket.IO
                // connection): plain http only ever goes to a home-network / Tailscale address.
                .addNetworkInterceptor { chain ->
                    val u = chain.request().url
                    if (!u.isHttps && !ServerUrlPolicy.allowsCleartext(u.host)) throw CleartextBlockedException(u.host)
                    chain.proceed(chain.request())
                }
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .addInterceptor { chain ->
                    // Skip the ngrok / zrok browser interstitials (same headers the official client sends).
                    chain.proceed(
                        chain.request().newBuilder()
                            .header("ngrok-skip-browser-warning", "true")
                            .header("skip_zrok_interstitial", "true")
                            .build()
                    )
                }
            if (trustSelfSigned) {
                @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
                val trustAll = object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                    override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
                }
                val ctx = SSLContext.getInstance("TLS")
                ctx.init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
                b.sslSocketFactory(ctx.socketFactory, trustAll)
                b.hostnameVerifier { _, _ -> true }
            }
            return b.build()
        }

        fun newTempGuid(): String = "temp-" + UUID.randomUUID().toString()

        /** Builds a [BbError.Server] that keeps the Apple error code from data.error and error.message. */
        fun serverError(code: Int, json: JSONObject): BbError.Server {
            val err = json.optJSONObject("error")
            val top = json.optString("message").takeIf { it.isNotBlank() && it != "null" }
            val detail = err?.optString("message")?.takeIf { it.isNotBlank() && it != "null" }
                ?: err?.optString("error")?.takeIf { it.isNotBlank() && it != "null" }
            val msg = top ?: detail ?: "The server returned an error ($code)."
            val data = json.optJSONObject("data")
            val apple = if (data != null && data.has("error") && !data.isNull("error")) data.optInt("error", 0).takeIf { it != 0 } else null
            return BbError.Server(code, msg, apple, detail?.takeIf { it != msg })
        }

    }

    private fun url(path: String, vararg query: Pair<String, String?>): HttpUrl {
        val b = baseUrl.newBuilder()
        path.trim('/').split('/').forEach { b.addPathSegment(it) }
        query.forEach { (k, v) -> if (v != null) b.addQueryParameter(k, v) }
        b.addQueryParameter("password", password)
        return b.build()
    }

    /** Path segments that may contain ";" / "+" (chat GUIDs) must be encoded as one segment. */
    private fun chatUrl(chatGuid: String, tail: String, vararg query: Pair<String, String?>): HttpUrl {
        val b = baseUrl.newBuilder().addPathSegments("api/v1/chat").addPathSegment(chatGuid)
        tail.trim('/').split('/').filter { it.isNotEmpty() }.forEach { b.addPathSegment(it) }
        query.forEach { (k, v) -> if (v != null) b.addQueryParameter(k, v) }
        b.addQueryParameter("password", password)
        return b.build()
    }

    fun attachmentUrl(guid: String, width: Int? = null): String =
        url("api/v1/attachment/$guid/download", "width" to width?.toString()).toString()

    private suspend fun exec(req: Request, client: OkHttpClient = http): JSONObject = withContext(Dispatchers.IO) {
        val resp: Response = try {
            client.newCall(req).execute()
        } catch (e: UnknownHostException) {
            throw BbError.Unreachable("Couldn't find the server (${baseUrl.host}). Check the address — ngrok and Cloudflare URLs change when the server restarts.")
        } catch (e: ConnectException) {
            throw BbError.Unreachable("The server at ${baseUrl.host} refused the connection. Is the BlueBubbles server running?")
        } catch (e: SocketTimeoutException) {
            throw BbError.Unreachable("The server at ${baseUrl.host} didn't respond in time.")
        } catch (e: CleartextBlockedException) {
            throw BbError.Insecure()
        } catch (e: SSLException) {
            throw BbError.Tls("A secure connection couldn't be made (${e.message ?: "TLS error"}). If your server uses a self-signed certificate, turn on \"Trust self-signed certificate\".")
        } catch (e: IOException) {
            throw BbError.Unreachable("Connection to the server was lost: ${e.message ?: e.javaClass.simpleName}")
        }
        resp.use { r ->
            val body = r.body?.string().orEmpty()
            when (r.code) {
                401 -> throw BbError.BadPassword()
                429 -> throw BbError.Throttled()
            }
            val json = try {
                JSONObject(body)
            } catch (e: Exception) {
                if (!r.isSuccessful && r.code in setOf(408, 429, 502, 503, 504)) {
                    throw BbError.Server(r.code, "The server is temporarily unavailable (${r.code}).")
                }
                if (r.isSuccessful || body.trimStart().startsWith("<")) throw BbError.NotBlueBubbles()
                throw BbError.Server(r.code, "The server returned an error (${r.code}).")
            }
            if (!r.isSuccessful) {
                throw serverError(r.code, json)
            }
            json
        }
    }

    private fun get(u: HttpUrl) = Request.Builder().url(u).get().build()
    private fun post(u: HttpUrl, body: JSONObject) = Request.Builder().url(u).post(body.toString().toRequestBody(JSON)).build()

    /** GET /api/v1/ping — protected, so it also validates the password. */
    suspend fun ping() {
        val j = exec(get(url("api/v1/ping")))
        if (j.optString("data") != "pong" && !j.has("status")) throw BbError.NotBlueBubbles()
    }

    suspend fun serverInfo(): ServerInfo =
        BbJson.serverInfo(exec(get(url("api/v1/server/info"))).optJSONObject("data") ?: JSONObject())

    /**
     * POST /api/v1/chat/query. BlueBubbles 1.9.9 applies offset/limit by chat ROWID *before* sorting by
     * last message, so a single page of 1000 can silently drop an older-but-active chat. Page through all.
     */
    suspend fun chats(limit: Int = 1000): List<Chat> {
        val pageLimit = limit.coerceIn(1, 1000)
        val out = ArrayList<Chat>()
        val seen = HashSet<String>()
        var offset = 0
        while (offset < 50_000) {
            val body = JSONObject()
                .put("with", JSONArray(listOf("lastMessage", "participants")))
                .put("sort", "lastmessage")
                .put("offset", offset)
                .put("limit", pageLimit)
            val j = exec(post(url("api/v1/chat/query"), body))
            val page = with(BbJson) { j.optJSONArray("data").mapObjects(::chat) }
            page.forEach { if (seen.add(it.guid)) out += it }
            val total = j.optJSONObject("metadata")?.optInt("total", -1) ?: -1
            offset += pageLimit
            if (page.isEmpty()) break
            if (total >= 0 && offset >= total) break
            if (total < 0 && page.size < pageLimit) break
        }
        return out
    }

    /** GET /api/v1/chat/:guid/message — newest first when sort=DESC. */
    suspend fun messages(
        chatGuid: String,
        limit: Int = 50,
        before: Long? = null,
        after: Long? = null,
        sort: String = "DESC",
    ): List<Message> {
        val u = chatUrl(
            chatGuid, "message",
            "with" to "attachment,handle",
            "sort" to sort,
            "limit" to limit.toString(),
            "before" to before?.toString(),
            "after" to after?.toString(),
        )
        val j = exec(get(u))
        return with(BbJson) { j.optJSONArray("data").mapObjects { message(it, chatGuid) } }
            .map { it.copy(chatGuid = chatGuid) }
    }

    suspend fun contacts(): List<Contact> {
        val j = exec(get(url("api/v1/contact")))
        return with(BbJson) { j.optJSONArray("data").mapObjects(::contact) }
    }

    /** POST /api/v1/message/text. Returns the sent message (the server injects our tempGuid back). */
    suspend fun sendText(chatGuid: String, text: String, tempGuid: String, method: String): Message? {
        val body = JSONObject()
            .put("chatGuid", chatGuid)
            .put("tempGuid", tempGuid)
            .put("message", text)
            .put("method", method)
        val j = exec(post(url("api/v1/message/text"), body), sendHttp)
        return j.optJSONObject("data")?.let { BbJson.message(it, chatGuid) }?.copy(chatGuid = chatGuid)
    }

    /** POST /api/v1/chat/new — starts a 1:1 conversation with an address, sending the first message. */
    suspend fun createChat(address: String, text: String, tempGuid: String, method: String, service: String = "iMessage"): Chat? {
        val body = JSONObject()
            .put("addresses", JSONArray(listOf(address)))
            .put("message", text)
            .put("service", service)
            .put("tempGuid", tempGuid)
            .put("method", method)
        val j = exec(post(url("api/v1/chat/new"), body), sendHttp)
        return j.optJSONObject("data")?.let(BbJson::chat)
    }

    /**
     * POST /api/v1/message/attachment (multipart): fields chatGuid, tempGuid, name, method and the
     * file part "attachment" — matching bluebubbles-server MessageValidator.validateAttachment.
     */
    suspend fun sendAttachment(chatGuid: String, file: File, name: String, mime: String, tempGuid: String, method: String): Message? {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("chatGuid", chatGuid)
            .addFormDataPart("tempGuid", tempGuid)
            .addFormDataPart("name", name)
            .addFormDataPart("method", method)
            .addFormDataPart("attachment", name, file.asRequestBody(mime.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()))
            .build()
        val req = Request.Builder().url(url("api/v1/message/attachment")).post(body).build()
        val j = exec(req, sendHttp)
        return j.optJSONObject("data")?.let { BbJson.message(it, chatGuid) }?.copy(chatGuid = chatGuid)
    }

    /** Downloads an attachment's bytes to [dest]. */
    suspend fun downloadAttachment(guid: String, dest: File) = withContext(Dispatchers.IO) {
        val req = get(url("api/v1/attachment/$guid/download"))
        http.newCall(req).execute().use { r ->
            if (r.code == 401) throw BbError.BadPassword()
            if (!r.isSuccessful) throw BbError.Server(r.code, "Couldn't download the file (${r.code}).")
            dest.parentFile?.mkdirs()
            r.body?.byteStream()?.use { input -> dest.outputStream().use { input.copyTo(it) } }
        }
        dest
    }
}
