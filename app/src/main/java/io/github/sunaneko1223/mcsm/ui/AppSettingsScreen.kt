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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sunaneko1223.mcsm.BuildConfig
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.NotifyMode
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.notify.Notifier
import io.github.sunaneko1223.mcsm.update.Updater
import kotlinx.coroutines.launch

private val ROLE_LABEL = mapOf("admin" to "管理者", "operator" to "オペレーター", "viewer" to "見るだけ")

@Composable
fun AppSettingsScreen() {
    val nav = LocalNav.current
    val run = rememberRunner()
    val session = McsmApp.instance.session
    val pc by session.pc.collectAsState()
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf("バージョン ${BuildConfig.VERSION_NAME}") }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    Column(Modifier.fillMaxSize()) {
        Header("アプリ設定")
        TabBody {
            val p = pc
            Card {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(44.dp).background(C.blue, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                        Text((p?.account ?: "?").take(1).uppercase(), color = C.bg, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                    }
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(p?.account ?: "-", color = C.text, fontWeight = FontWeight.Bold)
                            Pill(ROLE_LABEL[p?.role] ?: "-", C.accent, androidx.compose.ui.graphics.Color(0xFF123A2C))
                        }
                        Muted("${p?.name ?: ""} ・ ${p?.urls?.firstOrNull() ?: ""}", maxLinesOne = true)
                    }
                    SmallBtn("PCを切り替え") { nav.go(Route.Pcs) }
                }
            }
            DiscordLinkCard(ROLE_LABEL[p?.role] ?: "")
            Muted("アプリ")
            Card(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)) {
                val n = McsmApp.instance.store.notify
                val mode = when (n.modeEnum) { NotifyMode.LIVE -> "すぐ届く(常駐)"; NotifyMode.POLL -> "15分ごと"; NotifyMode.OFF -> "オフ" }
                SetRow("通知", "$mode ・ 落ちた・起動した / 入った・出た / 確認", onClick = { nav.go(Route.Notify) }) { Muted("›", size = 18) }
                Divider()
                SetRow("PC の一覧", "QR で追加・切り替え", onClick = { nav.go(Route.Pcs) }) { Muted("›", size = 18) }
                Divider()
                SetRow("アプリの更新", update, onClick = {
                    update = "確かめています…"
                    scope.launch {
                        val r = Updater.check()
                        if (r == null) update = "確かめられませんでした(ネットにつながっているか確かめてください)"
                        else if (!r.newer) update = "バージョン ${BuildConfig.VERSION_NAME} ・ 最新です"
                        else {
                            update = "${r.version} があります。ダウンロードしています…"
                            val msg = Updater.downloadAndInstall(ctx, r)
                            update = msg
                        }
                    }
                }) { Muted("›", size = 18) }
            }
            Muted("PC の MCSM(PC版のアプリ設定と同じ)")
            Card(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)) {
                SetRow("基本設定", "PC の起動時の動き・サーバーの置き場所などは PC で変えます") {}
                Divider()
                SetRow("Java", "入っている Java を見る", onClick = { if (can("admin")) nav.go(Route.Java) else toast("管理者だけが見られます") }) { Muted("›", size = 18) }
                Divider()
                SetRow("API & Remote", "アカウント・端末・招待リンク", onClick = { nav.replace(Route.Home(2)) }) { Muted("›", size = 18) }
                Divider()
                SetRow("アプリについて", "MCSM Android ${BuildConfig.VERSION_NAME} ・ MIT License") {}
            }
            Btn("ログアウト", Modifier.fillMaxWidth(), Kind.DANGER) {
                confirm = Confirm("ログアウト", "この端末からログアウトします。もう一度ログインするときは、PC での許可はいりません。", "ログアウト", true) {
                    run.run {
                        runCatching { session.api!!.auth("POST", "/logout") }
                        session.stopEvents()
                        nav.replace(Route.Login())
                    }
                }
            }
        }
    }
}

@Composable
fun PcsScreen() {
    val nav = LocalNav.current
    val session = McsmApp.instance.session
    val pc by session.pc.collectAsState()
    var pcs by remember { mutableStateOf(McsmApp.instance.store.pcs) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    val scope = rememberCoroutineScope()
    ConfirmDialog(confirm) { confirm = null }
    Column(Modifier.fillMaxSize()) {
        Header("PC の一覧", back = { nav.back() })
        TabBody {
            Btn("+ PC を追加(QR)", Modifier.fillMaxWidth(), Kind.PRIMARY) { nav.go(Route.AddPc) }
            pcs.forEach { p ->
                Card(onClick = {
                    session.select(p)
                    scope.launch { checkAuth(nav) }
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(p.name, color = C.text, fontWeight = FontWeight.Bold)
                                if (p.id == pc?.id) Pill("使用中", C.accent, androidx.compose.ui.graphics.Color(0xFF123A2C))
                            }
                            Muted((if (p.account.isNotEmpty()) "${p.account} ・ " else "") + p.urls.joinToString("  "))
                        }
                        SmallBtn("外す", danger = true) {
                            confirm = Confirm("PC を外す", "${p.name} をこのアプリから外します(PC の MCSM には何もしません)。", "外す", true) {
                                session.forget(p.id)
                                pcs = McsmApp.instance.store.pcs
                                if (pcs.isEmpty()) nav.replace(Route.AddPc)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NotifyScreen() {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val store = McsmApp.instance.store
    var n by remember { mutableStateOf(store.notify) }
    fun save(x: io.github.sunaneko1223.mcsm.data.NotifySettings) {
        n = x
        store.notify = x
        Notifier.applyMode(ctx)
    }
    Column(Modifier.fillMaxSize()) {
        Header("通知", back = { nav.back() })
        TabBody {
            Card {
                Title("アプリを閉じているときの受け方")
                listOf(
                    NotifyMode.LIVE to ("すぐ届く(常駐)" to "PC とつなぎっぱなしにします。通知欄に「MCSM 接続中」が出続けます(長押し → その通知だけオフにすると隠せます)。"),
                    NotifyMode.POLL to ("15分ごとに確認" to "常駐しません。電池にやさしいですが、最大15分くらい遅れます。"),
                    NotifyMode.OFF to ("オフ" to "アプリを開いているときだけ受け取ります。"),
                ).forEach { (m, t) ->
                    SetRow(t.first, t.second, onClick = { save(n.copy(mode = m.name)) }) { Chip(if (n.modeEnum == m) "選択中" else "選ぶ", n.modeEnum == m) { save(n.copy(mode = m.name)) } }
                    Divider()
                }
            }
            Card {
                Title("知らせること")
                SetRow("サーバーが落ちた・起動した") { Toggle(n.serverState) { save(n.copy(serverState = it)) } }
                Divider()
                SetRow("プレイヤーが入った・出た") { Toggle(n.players) { save(n.copy(players = it)) } }
                Divider()
                SetRow("AIの操作の確認・新しい端末", "管理者だけに届きます。許可は「API & Remote」からもできます(AIの確認は PC で)。") { Toggle(n.admin) { save(n.copy(admin = it)) } }
            }
        }
    }
}

@Composable
fun JavaScreen() {
    val nav = LocalNav.current
    val (d, _) = rememberLoad("java") { api().get("/java/installs").obj() }
    Column(Modifier.fillMaxSize()) {
        Header("Java", back = { nav.back() })
        TabBody {
            if (d == null) { Loading(); return@TabBody }
            val managed = d.a("managed").map { it.obj() }
            val others = d.a("others").map { it.obj() }
            Card {
                Title("MCSM が入れた Java(${managed.size})")
                if (managed.isEmpty()) Muted("ありません")
                managed.forEach { j ->
                    Column {
                        Text("Java ${j.int("major") ?: "?"}  ${j.s("version")}", color = C.text, fontWeight = FontWeight.Bold)
                        val users = j.a("used_by").size
                        Muted(if (users > 0) "${users}台のサーバーが使っています" else "使っているサーバーはありません")
                    }
                    Divider()
                }
            }
            Card {
                Title("ほかの Java(${others.size})")
                if (others.isEmpty()) Muted("ありません")
                others.forEach { j -> Text("Java ${j.int("major") ?: "?"}", color = C.text); Muted(j.s("path"), maxLinesOne = true) }
            }
            Muted("Java のダウンロード・削除・自動更新の設定は PC の MCSM で行います。サーバーを作るときに足りない Java は、作成画面からダウンロードできます。")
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
            Muted("Discord で /mcsm link を実行して、出てきたコードを入れてください(10分間使えます)。つなぐと /mcsm コマンドを${role}として使えます。", size = 13)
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
                        Muted("Discord とつないでいます", color = C.accent)
                    }
                    SmallBtn("外す", danger = true) {
                        confirm = Confirm("Discord を外す", "「${x.s("discord_name")}」とのつながりを外します。", "外す", true) {
                            run.run("外しました") { take(api().me("DELETE", "/discord/" + io.github.sunaneko1223.mcsm.data.enc(x.s("discord_id")))) }
                        }
                    }
                }
            }
            Muted("別の Discord につなぎ直すときは、外してからもう一度 /mcsm link。", size = 11)
        }
    }
}
