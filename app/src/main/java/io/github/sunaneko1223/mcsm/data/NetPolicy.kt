package io.github.sunaneko1223.mcsm.data

import java.net.URI

/**
 * http(暗号化なし)で送ってよい相手かどうか。
 * 端末の鍵やパスワードがそのまま流れるので、http は家の中の PC と Tailscale だけにする。
 * インターネット越しの相手は https だけ。
 */
object NetPolicy {
    fun isLocalHost(rawHost: String): Boolean {
        val h = rawHost.trim().removePrefix("[").removeSuffix("]").lowercase()
        if (h.isEmpty()) return false
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa")) return true
        if (h.endsWith(".ts.net")) return true // Tailscale の中は WireGuard で暗号化されている
        if (h.contains(':')) return isLocalV6(h)
        val p = h.split('.')
        // 先頭が 0 の数(010 など)は 8 進数として読まれることがあるので、家の中とは見なさない
        if (p.size == 4 && p.all { it.toIntOrNull() in 0..255 && (it == "0" || !it.startsWith("0")) }) {
            val a = p[0].toInt()
            val b = p[1].toInt()
            return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31) ||
                (a == 169 && b == 254) || (a == 100 && b in 64..127) // 100.64/10 は Tailscale
        }
        if (p.size == 4 && p.all { it.isNotEmpty() && it.all(Char::isDigit) }) return false
        // ドットのない名前は LAN の中の PC 名(数字だけ・0x… は IP アドレスとして読まれるので除く)
        return Regex("^[a-z][a-z0-9-]*$").matches(h) && !h.startsWith("0x")
    }

    private fun isLocalV6(h: String): Boolean {
        val s = h.substringBefore('%')
        return s == "::1" || s.startsWith("fe8") || s.startsWith("fe9") || s.startsWith("fea") || s.startsWith("feb") ||
            s.startsWith("fc") || s.startsWith("fd")
    }

    /** このアドレスに鍵を付けて送ってよいか(https はいつでも、http は家の中と Tailscale だけ)。 */
    fun isAllowedBase(base: String): Boolean {
        val u = runCatching { URI(base) }.getOrNull() ?: return false
        val host = u.host ?: return false
        return when (u.scheme?.lowercase()) {
            "https", "wss" -> true
            "http", "ws" -> isLocalHost(host)
            else -> false
        }
    }
}
