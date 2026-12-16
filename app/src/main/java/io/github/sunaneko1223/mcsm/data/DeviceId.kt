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

    /** PC から受け取った pc_id(16進の文字だけ、64字まで)。 */
    fun validPcId(id: String): Boolean = id.length in 1..64 && id.all { it in '0'..'9' || it in 'a'..'f' }
}
