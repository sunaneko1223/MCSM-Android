package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.ui.logic.AccountLogic
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject

private val ROLE_NAMES = mapOf("admin" to "管理者", "operator" to "オペレーター", "viewer" to "見るだけ")

/** 「アカウント」: 自分の名前と役割・パスワード・ログインしている端末・Discord・ログアウト(Web版 account.js)。 */
@Composable
fun AccountScreen() {
    val session = McsmApp.instance.session
    val pc by session.pc.collectAsState()
    val run = rememberRunner()
    val nav = LocalNav.current
    val online = LocalOnline.current
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    Column(Modifier.fillMaxSize()) {
        Header("アカウント")
        TabScroll {
            Card {
                Title("自分")
                KV("名前", pc?.account?.ifEmpty { "-" } ?: "-")
                KV("役割", if (pc?.owner == true) "オーナー" else ROLE_NAMES[pc?.role] ?: "")
            }
            PasswordCard(online)
            DevicesCard(online)
            DiscordLinkCard(ROLE_NAMES[pc?.role] ?: "")
            Btn("ログアウト", Modifier.fillMaxWidth(), Kind.DANGER) {
                confirm = Confirm("ログアウト", "この端末からログアウトします。もう一度ログインするときは、PC での許可はいりません。", "ログアウト", true) {
                    run.run {
                        try { session.api?.auth("POST", "/logout") } catch (e: CancellationException) { throw e } catch (_: Exception) { } // 落ちてもこの端末からは抜ける
                        session.stopEvents()
                        nav.replace(Route.Login())
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordCard(online: Boolean) {
    val run = rememberRunner()
    val toast = LocalToast.current
    var cur by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    Card {
        Title("パスワードを変える")
        Field(cur, { cur = it }, "今のパスワード", password = true)
        Field(pw, { pw = it }, "新しいパスワード(8 文字以上)", password = true)
        Field(pw2, { pw2 = it }, "もう一度", password = true)
        if (err.isNotEmpty()) Muted(err, color = C.danger, size = 13)
        Muted("変えると、この端末のほかはログアウトします。")
        Btn("変える", kind = Kind.PRIMARY, enabled = online) {
            val c = Logic.checkPassword(pw, pw2)
            err = if (cur.isEmpty()) "今のパスワードを入れてください" else c.pw.ifEmpty { c.pw2 }
            if (err.isEmpty()) run.run(onError = { err = it.message ?: "変えられませんでした" }) { // まちがい・回数が多くて止まっている(PC の言葉のまま)
                api().me("POST", "/password", jsonOf("current" to cur, "new" to pw))
                cur = ""; pw = ""; pw2 = ""
                toast(AccountLogic.PW_DONE)
            }
        }
    }
}

@Composable
private fun DevicesCard(online: Boolean) {
    val (d, reload) = rememberLoad("my-devices") { api().me("GET", "/devices").obj() }
    val run = rememberRunner()
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    Card {
        Title("ログインしている端末")
        if (d == null) { Muted("読み込んでいます…"); return@Card }
        val now = System.currentTimeMillis() / 1000
        d.a("devices").map { it.obj() }.forEach { x ->
            val mine = x.s("id") == d.s("current")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("${AccountLogic.deviceIcon(x.s("label"))} ${x.s("label")}", color = C.text, fontWeight = FontWeight.Bold)
                    Muted(if (mine) "この端末" else (if ((x["session"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "false") "ログアウト中 ・ " else "") + Logic.ago(x.dbl("last_seen")?.toLong() ?: now, now))
                }
                if (!mine) SmallBtn("ログアウト", enabled = online) {
                    confirm = Confirm("ログアウト", "${x.s("label")} をログアウトします。この端末でまた使うときは、ログインと PC の許可がもう一度要ります。", "ログアウト", true) {
                        run.run("ログアウトしました") { api().me("DELETE", "/devices/" + enc(x.s("id"))); reload() }
                    }
                }
            }
        }
    }
}

/** 自分のアカウントと Discord をつなぐ(Discord の /mcsm link で出たコードを入れる)。 */
@Composable
fun DiscordLinkCard(role: String) {
    val run = rememberRunner()
    var links by remember { mutableStateOf<List<kotlinx.serialization.json.JsonObject>?>(null) }
    var enabled by remember { mutableStateOf(true) }
    var code by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    fun take(d: kotlinx.serialization.json.JsonElement) {
        val o = d.obj()
        links = o.a("links").map { it.obj() }
        if (o.containsKey("enabled")) enabled = o.bool("enabled")
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { run.run { take(api().me("GET", "/discord")) } }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Title("Discord とつなぐ", Modifier.weight(1f))
            val l = links
            if (l != null) {
                if (l.isNotEmpty()) Pill("つないでいます", C.accent, androidx.compose.ui.graphics.Color(0xFF123A2C))
                else Pill("つないでいません", C.muted, androidx.compose.ui.graphics.Color(0xFF2A2F3A))
            }
        }
        val l = links
        if (l == null) { Muted("読み込んでいます…"); return@Card }
        if (!enabled) Muted("PC の MCSM で Discord 連携がオフになっています。つないでおくと、オンにしたときから使えます。", color = C.warn)
        if (l.isEmpty()) {
            Muted("つなぐと、Discord の /mcsm コマンドをこのアカウントの役割(${role})で使えます。", size = 13)
            Muted("1. Discord で /mcsm link を実行する", size = 13)
            Muted("2. 出てきたコード(10分間使えます)を下に入れて「つなぐ」", size = 13)
            Field(code, { code = it.uppercase(); err = "" }, "つなぐコード(例: 7K2-Q9M)")
            if (err.isNotEmpty()) Muted(err, color = C.danger)
            Btn("つなぐ", Modifier.fillMaxWidth(), kind = Kind.PRIMARY, enabled = code.isNotBlank()) {
                val c = code.trim()
                fun send(sure: Boolean): Unit = run.run("つなぎました", onError = { e ->
                    // PC は、つなぐ前に相手の Discord の名前を知らせてくる(人のコードを貼らされていないか確かめる)
                    if (e is io.github.sunaneko1223.mcsm.data.ApiException && e.code == "confirm" && !sure) {
                        confirm = Confirm("Discord とつなぐ", e.message ?: "", "つなぐ") { send(true) }
                    } else err = e.message ?: "つなげませんでした"
                }) {
                    take(api().me("POST", "/discord", if (sure) jsonOf("code" to c, "confirm" to true) else jsonOf("code" to c)))
                    code = ""
                }
                send(false)
            }
        } else {
            l.forEach { x ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(40.dp).background(androidx.compose.ui.graphics.Color(0xFF5865F2), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                        Text(x.s("discord_name").take(1).uppercase(), color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(x.s("discord_name"), color = C.text, fontWeight = FontWeight.Bold)
                        val at = x.dbl("at")?.takeIf { it > 0 }?.let { " ・ " + java.text.SimpleDateFormat("yyyy/M/d", java.util.Locale.JAPAN).format(java.util.Date((it * 1000).toLong())) + " につないだ" } ?: ""
                        Muted("Discord$at", size = 12)
                    }
                    SmallBtn("外す", danger = true) {
                        confirm = Confirm("Discord", "Discord の「${x.s("discord_name")}」とのつながりを外します。", "外す", true) {
                            run.run("外しました") { take(api().me("DELETE", "/discord/" + io.github.sunaneko1223.mcsm.data.enc(x.s("discord_id")))) }
                        }
                    }
                }
            }
            Muted("別の Discord アカウントにつなぎ直すときは、外してからもう一度 /mcsm link。", size = 11)
        }
    }
}
