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
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import kotlinx.coroutines.delay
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
    runner.run {
        if (invite != null) {
            val ok = session.api!!.auth("GET", "/invite/$invite").obj()
            session.api!!.rememberPcId(ok.s("pc_id"))
            if (ok["ok"]?.toString() == "true") nav.replace(Route.Signup(invite))
            else toast("この招待リンクは使えません(期限切れ・使用済み)。新しい招待リンクをもらってください")
        } else {
            checkAuth(nav)
        }
    }
}

@Composable
fun LoginScreen(note: String) {
    val nav = LocalNav.current
    val run = rememberRunner()
    val pc = McsmApp.instance.session.pc.value
    var name by remember { mutableStateOf(pc?.account ?: "") }
    var pw by remember { mutableStateOf("") }
    var err by remember { mutableStateOf(note) }
    AuthPage {
        Logo("PC の MCSM にログイン")
        if (pc != null) Muted("${pc.name}(${pc.urls.firstOrNull() ?: ""})", Modifier.fillMaxWidth())
        Field(name, { name = it }, "名前")
        Field(pw, { pw = it }, "パスワード", password = true)
        if (err.isNotEmpty()) Muted(err, color = C.danger, size = 13)
        Btn("ログイン", Modifier.fillMaxWidth(), Kind.PRIMARY, enabled = name.isNotBlank() && pw.isNotEmpty()) {
            err = ""
            run.run(onError = { err = it.message ?: "ログインできませんでした" }) {
                val st = McsmApp.instance.session.api!!.auth("POST", "/login", jsonOf("name" to name.trim(), "password" to pw)).obj()
                if (st.s("state") == "pending") nav.replace(Route.Waiting(st.s("code"), st.s("kind"))) else checkAuth(nav)
            }
        }
        Muted("初めての端末は、PC の MCSM で「許可」が必要です。アカウントは PC で作った招待リンクから作れます。", size = 13)
        Btn("別の PC につなぐ", Modifier.fillMaxWidth()) { nav.go(Route.AddPc) }
    }
}

@Composable
fun BannedScreen() {
    val nav = LocalNav.current
    val pc = McsmApp.instance.session.pc.value
    AuthPage {
        Logo("この端末は使えません")
        Muted("${pc?.name ?: "この PC"} の持ち主が、この端末からの利用を止めています。", Modifier.fillMaxWidth(), size = 14)
        Muted("心当たりがないときは、PC の持ち主に聞いてください。", size = 13)
        Btn("別の PC につなぐ", Modifier.fillMaxWidth()) { nav.replace(Route.PcList) }
    }
}

@Composable
fun SignupScreen(invite: String) {
    val nav = LocalNav.current
    val run = rememberRunner()
    var name by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    AuthPage {
        Logo("アカウントを作る")
        Muted("PC の MCSM に招待されています。", Modifier.fillMaxWidth())
        Field(name, { name = it }, "名前(英数字と _ 、3〜16文字)")
        Field(pw, { pw = it }, "パスワード(8文字以上)", password = true)
        Field(pw2, { pw2 = it }, "もう一度", password = true)
        if (err.isNotEmpty()) Muted(err, color = C.danger, size = 13)
        Btn("作って PC の許可を待つ", Modifier.fillMaxWidth(), Kind.PRIMARY, enabled = name.isNotBlank() && pw.isNotEmpty()) {
            if (pw != pw2) { err = "パスワードが一致しません"; return@Btn }
            err = ""
            run.run(onError = { err = it.message ?: "作れませんでした" }) {
                val st = McsmApp.instance.session.api!!.auth(
                    "POST", "/signup", jsonOf("invite" to invite, "name" to name.trim(), "password" to pw),
                ).obj()
                nav.replace(Route.Waiting(st.s("code"), st.s("kind")))
            }
        }
        Muted("作ったあと、PC の MCSM で許可されると使えます。この招待リンクは1人だけ使えます。", size = 13)
    }
}

@Composable
fun WaitingScreen(code: String, kind: String) {
    val nav = LocalNav.current
    val run = rememberRunner()
    LaunchedEffect(code) {
        while (true) {
            delay(2000)
            val st = try {
                McsmApp.instance.session.api!!.auth("GET", "/status").obj()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null // つながらなければ、次にまた聞く
            } ?: continue
            when (st.s("state")) {
                "pending" -> continue
                "ok" -> { checkAuth(nav); return@LaunchedEffect }
                else -> { nav.replace(Route.Login("許可されませんでした(拒否・期限切れ)。もう一度試してください。")); return@LaunchedEffect }
            }
        }
    }
    AuthPage {
        Logo("PC で許可してください")
        val what = if (kind == "account") "新しいアカウント" else "新しい端末からのログイン"
        Text(
            "PC の MCSM に「$what」が出ています。確認コードが同じか見て、許可してもらってください。",
            color = C.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        Text(
            code.chunked(3).joinToString(" "), color = C.text, fontSize = 40.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(), letterSpacing = 6.sp,
        )
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.accent) }
        Muted("5分以内に許可されないと、やり直しになります。", Modifier.fillMaxWidth())
        Btn("やめる", Modifier.fillMaxWidth()) {
            run.run {
                runCatching { McsmApp.instance.session.api!!.auth("POST", "/logout") }
                nav.replace(Route.Login())
            }
        }
    }
}
