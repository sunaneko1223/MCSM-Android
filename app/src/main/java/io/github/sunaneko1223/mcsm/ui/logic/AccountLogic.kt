package io.github.sunaneko1223.mcsm.ui.logic

/** アカウント画面と API & Remote の判断(Web版 logic.js / remote.js と同じ)。 */
object AccountLogic {
    fun deviceIcon(label: String) = if (label.startsWith("MCSMアプリ")) "📱" else "🌐"
    fun serversText(servers: List<String>?, all: Boolean) = if (all) "すべて" else servers.orEmpty().joinToString("・").ifEmpty { "なし" }

    /** Web から選べる役割。管理者にするのは PC の MCSM から。(値, 名前, 説明) */
    val WEB_ROLES = listOf(
        Triple("operator", "オペレーター", "起動・停止・コマンド・プレイヤー管理・バックアップ"),
        Triple("viewer", "見るだけ", "状態・コンソール・プレイヤー・モニターを見るだけ"),
    )
    fun webRole(role: String) = if (WEB_ROLES.any { it.first == role }) role else "viewer"
    fun adminPending(role: String) = role == "admin"

    val HOURS = listOf(1 to "1時間", 24 to "24時間", 168 to "7日")
    const val ADMIN_PENDING_NOTE = "管理者の招待(端末)は PC の MCSM から許可してください。"
    const val ADMIN_NOTE = "管理者にするのは PC の MCSM から"
    const val PW_DONE = "パスワードを変えました。ほかの端末はログアウトしました"
}
