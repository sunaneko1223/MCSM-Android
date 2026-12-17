package io.github.sunaneko1223.mcsm.data

import android.os.Build
import android.provider.Settings
import io.github.sunaneko1223.mcsm.BuildConfig
import io.github.sunaneko1223.mcsm.McsmApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

class ApiException(val status: Int, val code: String, message: String, val body: JsonObject? = null) : Exception(message)

val JsonCodec = Json { ignoreUnknownKeys = true; isLenient = true }

/** PC の Web版の入口(/web/api/…)と話す。PC のアドレスが複数あれば、つながるものを順に試す。 */
class Api(private var pc: Pc, private val onPcChanged: (Pc) -> Unit) {
    companion object {
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(300, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .followRedirects(false) // PC は転送しない。転送先に端末の鍵(Cookie)を送らないように
            .followSslRedirects(false)
            .build()
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
        const val COOKIE = "mcsm_dev"
        const val DEVICE_HEADER = "X-MCSM-Device"
        private val USER_AGENT = "MCSM-Android/${BuildConfig.VERSION_NAME} (${DeviceId.safeModel(Build.MODEL)})"
        private val androidId: String by lazy {
            Settings.Secure.getString(McsmApp.instance.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        }
    }

    val current: Pc get() = pc

    private fun builder(base: String, path: String): Request.Builder {
        val b = Request.Builder().url(base.trimEnd('/') + path).header("X-MCSM", "1").header("User-Agent", USER_AGENT)
        if (pc.token.isNotEmpty()) b.header("Cookie", "$COOKIE=${pc.token}")
        return b
    }

    /** つながるアドレスで送って、答えを読む(つながったアドレスを先頭に覚える)。通信も読み込みも IO スレッドで。 */
    private suspend fun send(path: String, make: (Request.Builder) -> Request.Builder): JsonElement = withContext(Dispatchers.IO) {
        var last: IOException? = null
        for (base in pc.urls) {
            if (!NetPolicy.isAllowedBase(base)) { // インターネット越しの http には鍵もパスワードも送らない
                last = IOException("インターネット越しは https のアドレスでつないでください")
                continue
            }
            val r = try {
                http.newCall(make(builder(base, path)).build()).execute()
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive() // 「やめる」で止めたときは、ほかのアドレスで送り直さない
                last = e
                continue
            }
            val el = parse(r) // 本文の途中で切れたら IOException → 呼んだ側で「つながりません」
            withContext(Dispatchers.Main) { remember(base, r) }
            return@withContext el
        }
        throw last ?: IOException("PC のアドレスがありません")
    }

    private fun remember(base: String, r: Response) {
        var p = pc
        if (p.urls.firstOrNull() != base) p = p.copy(urls = listOf(base) + p.urls.filter { it != base })
        // 端末の鍵(Cookie)が新しく渡されたら覚える
        r.headers("Set-Cookie").firstOrNull { it.startsWith("$COOKIE=") }?.let { c ->
            val v = c.substringAfter("=").substringBefore(";")
            if (v.isNotEmpty() && v != p.token) p = p.copy(token = v)
        }
        if (p != pc) {
            pc = p
            onPcChanged(p)
        }
    }

    private fun parse(r: Response): JsonElement {
        r.use {
            val text = it.body?.string().orEmpty()
            val el = if (text.isBlank()) JsonNull else runCatching { JsonCodec.parseToJsonElement(text) }.getOrElse { JsonNull }
            if (!it.isSuccessful) {
                val o = el as? JsonObject
                throw ApiException(it.code, o?.str("error") ?: "", o?.str("message") ?: "エラーが起きました(HTTP ${it.code})", o)
            }
            return el
        }
    }

    private fun body(b: JsonElement?): RequestBody = (b?.toString() ?: "{}").toRequestBody(JSON_TYPE)

    // ---- ログイン ----
    suspend fun auth(method: String, path: String, b: JsonElement? = null): JsonElement =
        send("/web/api/auth$path") { withDevice(if (method == "GET") it.get() else it.method(method, body(b)), path) }

    /** 招待の確認・アカウント作成・ログインにだけ、この PC 用の端末の印を付ける(PC の BAN に使う)。 */
    private fun withDevice(r: Request.Builder, path: String): Request.Builder {
        val id = DeviceId.forPc(androidId, pc.pcId)
        if (id.isNotEmpty() && (path == "/login" || path == "/signup" || path.startsWith("/invite/"))) r.header(DEVICE_HEADER, id)
        return r
    }

    /** 招待の確認で受け取った PC の印を覚える。 */
    fun rememberPcId(id: String) {
        if (!DeviceId.validPcId(id) || id == pc.pcId) return
        pc = pc.copy(pcId = id)
        onPcChanged(pc)
    }

    // ---- PC の操作(Web版と同じ道。権限は PC が決める)----
    suspend fun get(path: String): JsonElement = send("/web/api/v1$path") { it.get() }
    suspend fun post(path: String, b: JsonElement? = null): JsonElement = send("/web/api/v1$path") { it.post(body(b)) }
    suspend fun put(path: String, b: JsonElement? = null): JsonElement = send("/web/api/v1$path") { it.put(body(b)) }
    suspend fun delete(path: String): JsonElement = send("/web/api/v1$path") { it.delete() }

    suspend fun upload(server: String, kind: String, filename: String, size: Long, open: () -> InputStream, extra: String = "", onProgress: (Long, Long) -> Unit = { _, _ -> }): JsonElement {
        val q = "/web/api/upload/${enc(server)}/$kind?filename=${enc(filename)}$extra"
        val rb = streamBody(size, open, currentCoroutineContext()[Job], onProgress)
        return send(q) { it.post(rb) }
    }

    // ---- 自分のアカウント(Discord とつなぐ)----
    suspend fun me(method: String, path: String, b: JsonElement? = null): JsonElement =
        send("/web/api/me$path") { if (method == "GET") it.get() else it.method(method, if (method == "DELETE") null else body(b)) }

    // ---- ワールドを送る・持ち帰る(大きいので、少しずつ読み書きして進み具合を知らせる)----
    suspend fun uploadWorld(
        server: String, filename: String, name: String, activate: Boolean,
        size: Long, open: () -> InputStream, onProgress: (Long, Long) -> Unit,
    ): JsonElement {
        val q = "/web/api/upload/${enc(server)}/world?filename=${enc(filename)}&name=${enc(name)}&activate=${if (activate) 1 else 0}"
        val rb = streamBody(size, open, currentCoroutineContext()[Job], onProgress) // 「やめる」で止められるように
        return send(q) { it.post(rb) }
    }

    /** ファイルを少しずつ読んで送る本文(大きさが分からなければ -1)。job が止められたら送るのをやめる。 */
    private fun streamBody(size: Long, open: () -> InputStream, me: Job?, onProgress: (Long, Long) -> Unit): RequestBody =
        object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) {
                open().use { input ->
                    val buf = ByteArray(256 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (me?.isActive == false) throw IOException("やめました")
                        sink.write(buf, 0, n)
                        done += n
                        onProgress(done, size)
                    }
                }
            }
        }

    suspend fun exportWorld(server: String, world: String): JsonElement =
        send("/web/api/export/${enc(server)}/world") { it.post(body(JsonObject(mapOf("world" to kotlinx.serialization.json.JsonPrimitive(world))))) }

    /** PC から受け取って out に書く(つながっているアドレスで)。 */
    suspend fun download(path: String, out: OutputStream, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val base = pc.urls.firstOrNull { NetPolicy.isAllowedBase(it) } ?: throw IOException("PC のアドレスがありません")
        http.newCall(builder(base, path).get().build()).execute().use { r ->
            if (!r.isSuccessful) {
                val o = runCatching { JsonCodec.parseToJsonElement(r.body?.string().orEmpty()) as? JsonObject }.getOrNull()
                throw ApiException(r.code, o?.str("error") ?: "", o?.str("message") ?: "受け取れませんでした(HTTP ${r.code})")
            }
            val body = r.body ?: throw IOException("中身がありません")
            val total = body.contentLength()
            body.byteStream().use { input ->
                val buf = ByteArray(256 * 1024)
                var done = 0L
                while (true) {
                    ensureActive() // 「やめる」で止められるように
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    onProgress(done, total)
                }
            }
        }
    }

    /** PC からのお知らせ(状態・ログ・プレイヤーなど)。閉じると止まる。 */
    fun events(): Flow<JsonObject> = callbackFlow {
        val base = pc.urls.firstOrNull { NetPolicy.isAllowedBase(it) } ?: run { close(IOException("PC のアドレスがありません")); return@callbackFlow }
        val ws = base.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        val req = builder(ws, "/web/api/events").build()
        val sock = http.newWebSocket(req, object : WebSocketListener() {
            // PC は最初に何も送らないので、開いたことを印で知らせる(Web版の ws.onopen)
            override fun onOpen(webSocket: WebSocket, response: Response) {
                trySend(OPEN_EVENT)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching { JsonCodec.parseToJsonElement(text).jsonObject }.getOrNull()?.let { trySend(it) }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                close(if (code == 4401) ApiException(401, "auth", "ログインし直してください") else null)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(if (response?.code == 401) ApiException(401, "auth", "ログインし直してください") else t)
            }
        })
        awaitClose { sock.close(1000, null) }
    }
}

/** events() が、つながった瞬間に流す印。画面には渡さない。 */
val OPEN_EVENT: JsonObject = kotlinx.serialization.json.buildJsonObject { put("type", kotlinx.serialization.json.JsonPrimitive("open")) }

fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
