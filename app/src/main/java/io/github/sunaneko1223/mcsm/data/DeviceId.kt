package io.github.sunaneko1223.mcsm.data

import java.security.MessageDigest

/**
 * PC ごとに違う端末の印(PC の BAN に使う)。ANDROID_ID をそのまま渡さないので、
 * 別の PC どうしで印を見比べても同じ端末だとは分からない。
 */
object DeviceId {
    fun forPc(androidId: String, pcId: String): String {
        if (pcId.isEmpty()) return ""
        return MessageDigest.getInstance("SHA-256")
            .digest("$androidId:$pcId".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    /** User-Agent に入れる機種名。OkHttp はヘッダーに ASCII 以外があると送らずに止まるので、見える ASCII だけ残す。 */
    fun safeModel(model: String?): String =
        model.orEmpty().filter { it in ' '..'~' }.trim().take(40).ifBlank { "unknown" }

    /** PC から受け取った pc_id(16進の文字だけ、64字まで)。 */
    fun validPcId(id: String): Boolean = id.length in 1..64 && id.all { it in '0'..'9' || it in 'a'..'f' }
}
