package io.github.sunaneko1223.mcsm.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.ui.logic.AccountLogic
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 役割(オペレーター・見るだけ)とサーバー(すべて / 選んだもの)の選びかけ。管理者にするのは PC の MCSM から。 */
class Pick(role: String, servers: JsonElement?) {
    var role by mutableStateOf(AccountLogic.webRole(role))
    var all by mutableStateOf((servers as? JsonPrimitive)?.content == "*")
    var picked by mutableStateOf(servers.arr().mapNotNull { it.prim()?.content }.toSet())
    fun servers(): Any = if (all) "*" else picked.toList()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RolePicker(p: Pick, names: List<String>) {
    Muted("役割")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AccountLogic.WEB_ROLES.forEach { (k, l, _) -> Chip(l, p.role == k) { p.role = k } }
    }
    Muted(AccountLogic.WEB_ROLES.first { it.first == p.role }.third)
    Muted(AccountLogic.ADMIN_NOTE + "。")
    Muted("サーバー")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("すべてのサーバー(あとで作ったものも)", p.all) { p.all = true }
        Chip("選んだサーバーだけ", !p.all) { p.all = false }
    }
    if (!p.all) {
        if (names.isEmpty()) Muted("サーバーがありません")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            names.forEach { n -> Chip(n, n in p.picked) { p.picked = if (n in p.picked) p.picked - n else p.picked + n } }
        }
    }
}

/** API & Remote(オーナーだけ): 許可待ち・アカウント・招待・BAN(Web版 remote.js)。 */
@Composable
fun RemoteScreen() {
    val pc by McsmApp.instance.session.pc.collectAsState()
    val me = pc?.let { Logic.Me(it.account, it.role, it.owner, emptyList()) }
    val isOwner = Logic.can(me, "owner")
    // pc が届いてオーナーとわかったら読み直す
    val (d, reload) = rememberLoad("remote" to isOwner) { if (isOwner) api().get("/web/overview").obj() else null }
    var names by remember { mutableStateOf<List<String>>(emptyList()) }
    val toast = LocalToast.current
    LaunchedEffect(Unit) {
        try { names = api().get("/servers").arr().map { it.obj().s("name") } }
        catch (e: CancellationException) { throw e } catch (e: Exception) { toast(e.message ?: "読み込めませんでした") }
    }
    // 新しい許可待ちが来たら読み直す(選びかけは id で使い回すので消えない)
    OnEvent { e -> if (e.s("type") == "web_pending" || e.s("type") == "resync") reload() }
    Column(Modifier.fillMaxSize()) {
        Header("API & Remote")
        TabScroll {
            if (pc == null) { Loading(); return@TabScroll }
            if (!isOwner) { Card { Muted("オーナーだけが使えます。", size = 13) }; return@TabScroll }
            if (d == null) { Loading(); return@TabScroll }
            val pending = d.a("pending").map { it.obj() }
            val accounts = d.a("accounts").map { it.obj() }.sortedByDescending { it.bool("owner") }
            val ownerId = accounts.firstOrNull { it.bool("owner") }?.s("id") ?: ""
            if (pending.isNotEmpty()) Card {
                Title("許可待ち(${pending.size})")
                pending.forEach { p -> key(p.s("id")) { PendingRow(p, ownerId == p.s("account"), names, reload) } }
            }
            InviteCard(names, reload)
            AccountsCard(accounts, names, reload)
            BansCard(d.a("bans").map { it.obj() }, reload)
        }
    }
}

@Composable
private fun PendingRow(p: JsonObject, mine: Boolean, names: List<String>, reload: () -> Unit) {
    val run = rememberRunner()
    val online = LocalOnline.current
    val isAcc = p.s("kind") == "account"
    val admin = AccountLogic.adminPending(p.s("role")) // 管理者の許可も PC からだけ(拒否はできる)
    val pick = remember { Pick(p.s("role"), p["servers"]) } // 役割は許可待ちの役割から。id で使い回す
    fun decide(ok: Boolean) = run.run(if (ok) "許可しました" else "拒否しました") {
        val b = if (ok && isAcc && !admin) jsonOf("approve" to true, "role" to pick.role, "servers" to pick.servers()) else jsonOf("approve" to ok)
        try { api().post("/web/pending/" + enc(p.s("id")), b) } finally { reload() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (isAcc) "新しいアカウント" else "新しい端末からのログイン", color = C.text, fontWeight = FontWeight.Bold)
        KV(if (isAcc) "名前" else "アカウント", p.s("name"))
        KV("端末", p.s("label"))
        KV("場所", Logic.whereText(p.s("ip")))
        KV("確認コード", Logic.fmtCode(p.s("code")))
        Muted("相手の画面にも同じ確認コードが出ています。同じなら許可してください。心当たりがなければ拒否してください。")
        if (mine) Muted("オーナーの端末は PC の MCSM から許可してください。", color = C.warn)
        else {
            if (isAcc && !admin) RolePicker(pick, names)
            if (admin) Muted(AccountLogic.ADMIN_PENDING_NOTE, color = C.warn)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallBtn("拒否", danger = true, enabled = online) { decide(false) }
                if (!admin) SmallBtn("許可", enabled = online) { decide(true) }
            }
        }
        Divider()
    }
}

@Composable
private fun InviteCard(names: List<String>, reload: () -> Unit) {
    val run = rememberRunner()
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val toast = LocalToast.current
    val online = LocalOnline.current
    val pick = remember { Pick("operator", null) }
    var hours by remember { mutableStateOf(24) }
    var made by remember { mutableStateOf<Triple<String, Int, Boolean>?>(null) } // リンク・期限・家の外から開けるか
    Card {
        Title("招待を作る")
        Muted("Web版と Android アプリは同じアカウントで使えます。新しい端末でログインすると、ここと PC に許可の画面が出ます。")
        RolePicker(pick, names)
        Muted("期限")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { AccountLogic.HOURS.forEach { (h, t) -> Chip(t, hours == h) { hours = h } } }
        Btn("+ 招待を作る", kind = Kind.PRIMARY, enabled = online) {
            run.run {
                val r = api().post("/web/invites", jsonOf("role" to pick.role, "servers" to pick.servers(), "hours" to hours)).obj()
                made = Triple(r.a("urls").firstOrNull()?.prim()?.content ?: "", hours, r.bool("internet"))
                reload()
            }
        }
        made?.let { (url, h, net) ->
            Text(url, color = C.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            Muted("相手に送ってください(ブラウザでもアプリでも開けます)。名前とパスワードを決めたあと、許可すると使えるようになります。")
            Muted("・${AccountLogic.HOURS.first { it.first == h }.second}・1人だけ使えます")
            Muted(if (net) "・家の外からも開けます(インターネット用のアドレス)" else "・同じ Wi-Fi の中からだけ開けます(スマホのモバイルデータ・ゲスト用 Wi-Fi ではつながりません)")
            Muted("・QR は PC の MCSM の招待で出せます")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallBtn("リンクをコピー") { clip.setText(AnnotatedString(url)); toast("コピーしました") }
                SmallBtn("送る") { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), "招待リンクを送る")) }
            }
        }
    }
}
