package io.github.sunaneko1223.mcsm.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.ApiException
import io.github.sunaneko1223.mcsm.data.Pc
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.serialization.json.JsonObject
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.util.UUID

@Composable
fun Logo(sub: String) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(34.dp).background(Brush.linearGradient(listOf(C.accent, C.blue)), RoundedCornerShape(8.dp)))
            Text("MCSM", color = C.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Muted(sub, size = 14)
    }
}

@Composable
private fun AuthPage(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(40.dp))
        content()
    }
}

/** QR や URL から: PC の入口と招待のトークン。 */
fun parsePcUrl(text: String): Pair<String, String?>? {
    // 書いていなければ: 家の中の PC は http、インターネット越しは https
    var raw = text.trim()
    val first = raw.substringBefore('/').substringBefore('?').substringBefore('#')
    // かっこのない IPv6(fd00::1 など)は [ ] で囲む
    if (!raw.contains("://") && first.count { it == ':' } > 1 && !first.startsWith("[")) raw = "[$first]" + raw.removePrefix(first)
    val hostPart = raw.substringBefore('/').substringBefore('?').substringBefore('#')
        .let { if (it.startsWith("[")) it.substringBefore(']') + "]" else it.substringBefore(':') }
    val t = if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) raw
    else if (io.github.sunaneko1223.mcsm.data.NetPolicy.isLocalHost(hostPart)) "http://$raw" else "https://$raw"
    val u = runCatching { Uri.parse(t) }.getOrNull() ?: return null
    val host = u.host ?: return null
    val scheme = u.scheme ?: "http"
    val port = if (u.port > 0) ":${u.port}" else ""
    val h = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
    val base = "$scheme://$h$port"
    val segs = u.pathSegments
    val i = segs.indexOf("invite")
    val invite = if (i >= 0 && i + 1 < segs.size) segs[i + 1] else null
    return base to invite
}

@Composable
fun AddPcScreen() {
    val nav = LocalNav.current
    val toast = LocalToast.current
    val run = rememberRunner()
    var url by remember { mutableStateOf("") }
    val scan = androidx.activity.compose.rememberLauncherForActivityResult(ScanContract()) { r ->
        r.contents?.let { url = it; connect(it, nav, toast, run) }
    }
    AuthPage {
        Logo("PC の MCSM とつなぐ")
        Spacer(Modifier.height(10.dp))
        Btn("QR を読む", Modifier.fillMaxWidth(), Kind.PRIMARY) {
            scan.launch(ScanOptions().setPrompt("PC の MCSM の QR(Web版のアドレス・招待リンク)を読んでください").setBeepEnabled(false).setOrientationLocked(false))
        }
        Muted("PC の MCSM の「API & Remote > Web版」にある QR です。友達は、もらった招待リンクの QR を読んでください。", size = 13)
        Spacer(Modifier.height(6.dp))
        Field(url, { url = it }, "アドレス(例: http://192.168.1.20:8790)")
        Btn("つなぐ", Modifier.fillMaxWidth(), enabled = url.isNotBlank()) { connect(url, nav, toast, run) }
        if (McsmApp.instance.store.pcs.isNotEmpty()) {
            Btn("戻る", Modifier.fillMaxWidth()) { if (!nav.back()) nav.replace(Route.List) }
        }
    }
}

private fun connect(text: String, nav: Nav, toast: (String) -> Unit, runner: Runner) {
    val p = parsePcUrl(text) ?: run { toast("アドレスの形が正しくありません"); return }
    val (base, invite) = p
    if (!io.github.sunaneko1223.mcsm.data.NetPolicy.isAllowedBase(base)) {
        toast("インターネット越しは https:// のアドレスでつないでください(http だとパスワードが暗号化されずに流れます)")
        return
    }
    val session = McsmApp.instance.session
    val existing = McsmApp.instance.store.pcs.firstOrNull { it.urls.contains(base) }
    val pc = existing ?: Pc(UUID.randomUUID().toString(), Uri.parse(base).host ?: base, listOf(base), notify = McsmApp.instance.store.pcs.isEmpty())
    session.select(pc)
    if (invite != null) { nav.replace(Route.Signup(invite)); return } // 使えるかは招待の画面で確かめる
    runner.run { checkAuth(nav) }
}


/** ログインが切れて戻されたときの Route.Login の note(Web版の「ログインが切れました」の上の行)。 */
const val LOGIN_EXPIRED = "しばらく使っていなかったので、ログインが切れました。"

private val ROLE_TEXT = mapOf(
    "admin" to "管理者は、サーバーの作成・削除・設定も含めて、すべての操作ができます。",
    "operator" to "オペレーターは、サーバーの起動・停止・コマンド・バックアップができます。",
    "viewer" to "「見るだけ」では、サーバーの状態・コンソール・プレイヤー・モニターを見られます。",
)

private fun pcName() = McsmApp.instance.session.pc.value?.name ?: "PC"

@Composable
private fun Big(t: String) = Text(t, Modifier.fillMaxWidth(), fontSize = 44.sp, textAlign = TextAlign.Center)

@Composable
private fun H3(t: String) = Text(t, Modifier.fillMaxWidth(), color = C.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)

@Composable
private fun P(t: String, size: Int = 14) = Text(t, Modifier.fillMaxWidth(), color = C.muted, fontSize = size.sp, textAlign = TextAlign.Center)

@Composable
private fun NoteBox(t: String) = Text(
    t, Modifier.fillMaxWidth().background(C.card, RoundedCornerShape(10.dp)).padding(12.dp),
    color = C.muted, fontSize = 13.sp, textAlign = TextAlign.Center,
)

@Composable
private fun Steps(n: Int) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
    for (i in 1..3) Box(Modifier.size(width = 28.dp, height = 4.dp).background(if (i <= n) C.accent else C.border, RoundedCornerShape(2.dp)))
}

@Composable
private fun Hint(text: String, ok: Boolean) {
    if (text.isNotEmpty()) Text(text, color = if (ok) C.accent else C.danger, fontSize = 12.sp)
}

private fun isBanned(e: Exception) = (e as? ApiException)?.code == "banned"

@Composable
fun LoginScreen(note: String) {
    val nav = LocalNav.current
    val run = rememberRunner()
    val pc = McsmApp.instance.session.pc.value
    var view by remember { mutableStateOf("login") } // login / locked / forgot
    var lockMsg by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(pc?.account ?: "") }
    var pw by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var err by remember(note) { mutableStateOf(if (note == LOGIN_EXPIRED) "" else note) }
    val toLogin = { view = "login" }
    val submit = submit@{
        if (busy || name.isBlank() || pw.isEmpty()) return@submit
        busy = true
        err = ""
        run.run(onError = { e ->
            busy = false
            val a = e as? ApiException
            when {
                a?.status == 429 -> { lockMsg = a.message ?: ""; view = "locked" }
                isBanned(e) -> nav.replace(Route.Banned)
                else -> err = e.message ?: "ログインできませんでした"
            }
        }) {
            val st = McsmApp.instance.session.api!!.auth(
                "POST", "/login", jsonOf("name" to name.trim(), "password" to pw, "remember" to keep),
            ).obj()
            try {
                if (st.s("state") == "ok") checkAuth(nav)
                else nav.replace(Route.Waiting(st.s("code"), st.s("kind"), st.dbl("expires") ?: 0.0))
            } finally { busy = false }
        }
    }
    AuthPage {
        when (view) {
            "locked" -> {
                Big("⏳"); H3("少し待ってください")
                P("パスワードを何度もまちがえたので、この端末からのログインを止めています。")
                NoteBox(lockMsg) // 待つ時間は PC の文言のまま
                Btn("ログイン画面へ", Modifier.fillMaxWidth(), onClick = toLogin)
            }
            "forgot" -> {
                Big("🔐"); H3("パスワードを忘れたとき")
                P("PC の持ち主に、PC の MCSM の「アカウント」から\nパスワードを作り直してもらってください。")
                NoteBox("メールは使っていないので、自分では作り直せません。作り直すと、ほかの端末からはログアウトします。")
                Btn("ログイン画面へ", Modifier.fillMaxWidth(), onClick = toLogin)
            }
            else -> {
                Logo("🖥 ${pc?.name ?: "PC"}")
                if (note == LOGIN_EXPIRED) NoteBox(note)
                Field(name, { name = it }, "名前", onDone = submit)
                Field(pw, { pw = it }, "パスワード", password = true, onDone = submit)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Toggle(keep) { keep = it }
                    Text("この端末でログインしたままにする", color = C.text, fontSize = 14.sp)
                }
                if (err.isNotEmpty()) Muted(err, color = C.danger, size = 13)
                Btn("ログイン", Modifier.fillMaxWidth(), Kind.PRIMARY, enabled = !busy && name.isNotBlank() && pw.isNotEmpty()) { submit() }
                if (err.isNotEmpty()) {
                    TextButton({ view = "forgot" }) { Text("パスワードを忘れたとき", color = C.accent) }
                } else {
                    P("アカウントがない人は、PC の持ち主に\n招待リンク(QR)をもらってください", 13)
                }
                Btn("別の PC につなぐ", Modifier.fillMaxWidth()) { nav.go(Route.AddPc) }
            }
        }
    }
}

@Composable
fun BannedScreen() {
    val nav = LocalNav.current
    AuthPage {
        Logo("🖥 ${pcName()}")
        Big("⛔"); H3("この端末は使えません")
        P("${McsmApp.instance.session.pc.value?.name ?: "この PC"} の持ち主が、この端末からの利用を止めています。")
        NoteBox("心当たりがないときは、PC の持ち主に聞いてください。")
        Btn("別の PC につなぐ", Modifier.fillMaxWidth()) { nav.replace(Route.PcList) }
    }
}

@Composable
private fun InviteBad(message: String?) {
    val nav = LocalNav.current
    Big("🔗"); H3("この招待リンクは使えません")
    P(message?.takeIf { it.isNotEmpty() } ?: "期限が切れたか、もうほかの人が使いました。\n招待リンクは 1 人 1 回だけ使えます。")
    NoteBox("PC の持ち主に、新しい招待リンクを作ってもらってください。")
    Btn("ログイン画面へ", Modifier.fillMaxWidth()) { nav.replace(Route.Login()) }
}

@Composable
fun SignupScreen(invite: String) {
    val nav = LocalNav.current
    var info by remember(invite) { mutableStateOf<JsonObject?>(null) }
    var bad by remember(invite) { mutableStateOf<String?>(null) } // "" = 決まりの文言
    var form by remember(invite) { mutableStateOf(false) }
    LaunchedEffect(invite) {
        val api = McsmApp.instance.session.api!!
        val pcId = McsmApp.instance.session.pc.value?.id ?: return@LaunchedEffect
        try {
            val o = api.auth("GET", "/invite/$invite").obj()
            api.rememberPcId(o.s("pc_id"))
            McsmApp.instance.session.addUrls(pcId, emptyList(), o.s("pc")) // 初めての PC でも IP ではなく PC の名前を出す
            if (o.bool("ok")) info = o else bad = ""
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isBanned(e)) nav.replace(Route.Banned) else bad = e.message ?: ""
        }
    }
    AuthPage {
        Logo("🖥 ${pcName()}")
        val i = info
        when {
            bad != null -> InviteBad(bad)
            i == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.accent) }
            form -> SignupForm(invite) { bad = "" }
            else -> InviteInfo(i) { form = true }
        }
    }
}

@Composable
private fun InviteInfo(info: JsonObject, onStart: () -> Unit) {
    val nav = LocalNav.current
    val hours = maxOf(1, kotlin.math.ceil(((info.dbl("expires") ?: 0.0) - System.currentTimeMillis() / 1000.0) / 3600).toInt())
    Steps(1)
    H3("招待されています")
    Row(
        Modifier.fillMaxWidth().background(C.card, RoundedCornerShape(10.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("✉", fontSize = 24.sp)
        Column {
            Text("${pcName()} から", color = C.text, fontWeight = FontWeight.Bold)
            Muted("役割: ${info.s("role_label")} ・ 期限 あと $hours 時間", size = 13)
        }
    }
    Muted("${ROLE_TEXT[info.s("role")] ?: ""}役割は PC の持ち主があとで変えられます。", size = 13)
    Muted("ほかの PC のアカウントとは別のアカウントになります。", size = 13)
    Btn("アカウントを作る", Modifier.fillMaxWidth(), Kind.PRIMARY, onClick = onStart)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Muted("もうアカウントがある? ", size = 13)
        TextButton({ nav.replace(Route.Login()) }) { Text("ログイン", color = C.accent) }
    }
}

@Composable
private fun SignupForm(invite: String, onBadInvite: () -> Unit) {
    val nav = LocalNav.current
    val run = rememberRunner()
    var name by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var taken by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val n = Logic.checkName(name.trim())
    val c = Logic.checkPassword(pw, pw2)
    val valid = n.isEmpty() && c.pw.isEmpty() && c.pw2.isEmpty()
    Steps(2)
    Field(name, { name = it.take(16); taken = "" }, "名前(英数字と _ 、3〜16 文字)")
    if (name.isNotEmpty()) { if (taken.isNotEmpty()) Hint(taken, false) else Hint(n.ifEmpty { "✓ 使える形です" }, n.isEmpty()) }
    Field(pw, { pw = it }, "パスワード(8 文字以上)", password = true)
    if (pw.isNotEmpty()) Hint(c.pw, false)
    Field(pw2, { pw2 = it }, "もう一度", password = true)
    if (pw2.isNotEmpty() && c.pw.isEmpty()) Hint(c.pw2.ifEmpty { "✓ 同じです" }, c.pw2.isEmpty())
    if (err.isNotEmpty()) Muted(err, color = C.danger, size = 13)
    Btn("作って、PC の許可を待つ", Modifier.fillMaxWidth(), Kind.PRIMARY, enabled = valid && !busy) {
        busy = true; err = ""
        val nm = name.trim()
        run.run(onError = { e ->
            busy = false
            when ((e as? ApiException)?.code) {
                "banned" -> nav.replace(Route.Banned)
                "bad_invite" -> onBadInvite() // 同じ Route への replace は画面が変わらないので、親に「使えない招待」を出させる
                "name_taken" -> taken = e.message ?: ""
                else -> err = e.message ?: "作れませんでした"
            }
        }) {
            val st = McsmApp.instance.session.api!!.auth("POST", "/signup", jsonOf("invite" to invite, "name" to nm, "password" to pw)).obj()
            nav.replace(Route.Waiting(st.s("code"), st.s("kind"), st.dbl("expires") ?: 0.0, nm))
        }
    }
}

@Composable
fun WaitingScreen(code: String, kind: String, expires: Double = 0.0, name: String = "") {
    val nav = LocalNav.current
    val run = rememberRunner()
    val isAccount = kind == "account"
    var denied by remember(code) { mutableStateOf(false) }
    var done by remember(code) { mutableStateOf<JsonObject?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis() / 1000.0) }
    LaunchedEffect(code) {
        while (true) { delay(1000); now = System.currentTimeMillis() / 1000.0 }
    }
    // 2 秒ごとに確かめる。前の確認が終わってから次へ。画面が変わったあとに届いた返事は捨てる
    LaunchedEffect(code) {
        while (true) {
            delay(2000)
            val st = try {
                McsmApp.instance.session.api!!.auth("GET", "/status").obj()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null // 少し切れただけなら次で取り直す
            }
            ensureActive()
            when (st?.s("state")) {
                null, "pending" -> continue
                "ok" -> { if (isAccount) done = st.o("account") else checkAuth(nav); return@LaunchedEffect }
                else -> { denied = true; return@LaunchedEffect }
            }
        }
    }
    AuthPage {
        Logo("🖥 ${pcName()}")
        val acc = done
        when {
            denied -> {
                Big("✋"); H3("許可されませんでした")
                P("PC で「拒否」されたか、5 分たって期限が切れました。")
                Btn("もう一度ログインする", Modifier.fillMaxWidth(), Kind.PRIMARY) { nav.replace(Route.Login()) }
            }
            acc != null -> {
                Big("🎉"); H3("使えるようになりました")
                P("${acc.s("name")}(${acc.s("role_label")})でログインしています。")
                NoteBox("📱 スマホならホーム画面に追加すると、アプリのように開けます。\n💬 Discord とつなぐと、Discord からも操作できます(アカウントの画面から)。")
                Btn("はじめる", Modifier.fillMaxWidth(), Kind.PRIMARY) { run.run { checkAuth(nav) } }
            }
            else -> {
                if (isAccount) Steps(3)
                H3(if (isAccount) "あと少しです" else "PC で許可してください")
                val who = if (name.isNotEmpty()) "新しいアカウント: $name" else "新しいアカウント"
                P(
                    if (isAccount) "PC の MCSM に「$who」が出ています。番号が同じか確かめて、許可してもらってください。"
                    else "はじめての端末です。PC の MCSM に出ている番号が、下と同じか確かめてから許可してもらってください。",
                )
                Text(
                    Logic.fmtCode(code), color = C.text, fontSize = 40.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(), letterSpacing = 6.sp,
                )
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.accent) }
                if (expires > 0) P("のこり ${Logic.fmtLeft(expires - now)}" + if (isAccount) "" else " ・ 許可されると自動で進みます", 13)
                Btn("やめる", Modifier.fillMaxWidth()) {
                    run.run {
                        runCatching { McsmApp.instance.session.api!!.auth("POST", "/logout") }
                        nav.replace(Route.Login())
                    }
                }
            }
        }
    }
}
