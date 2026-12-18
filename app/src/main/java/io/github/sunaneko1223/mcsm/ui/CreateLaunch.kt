package io.github.sunaneko1223.mcsm.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sunaneko1223.mcsm.data.ApiException
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.ui.logic.CreateLogic
import io.github.sunaneko1223.mcsm.ui.logic.SettingsLogic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

// ---------- 3. 起動の設定 ----------
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LaunchStep(w: Wiz) {
    val t = w.type
    val be = CreateLogic.edition(t) == "be"
    LaunchedEffect(Unit) { // Java版と統合版で、ポートの初期値が違う
        if (w.portEd != w.ed) {
            w.portEd = w.ed
            val p = w.defaults?.int(if (be) "port_be" else "port") ?: if (be) 19132 else 25565
            w.port = p.toString(); w.port6 = (p + 1).toString()
        }
        if (!w.memTouched) w.mem = CreateLogic.suggestMemory(w.playersN, t).toString()
    }
    VersionCard(w)
    if (t == "arclight") LoaderCard(w)
    Card {
        if (w.rt != "native") {
            Field(w.mem, { w.mem = it.filter(Char::isDigit); w.memTouched = true }, if (w.rt == "php") "メモリの上限(MB)" else "メモリ(MB)", number = true)
            Muted(if (w.rt == "php") "PocketMine は上限を pocketmine.yml で決めます(2回目の起動から書き込みます)" else "最大人数 ${w.playersN}人 に合わせたメモリです。PCのメモリの半分くらいまでにしてください。")
        }
        if (!w.isProxy) {
            val two = CreateLogic.twoPorts(t)
            Field(w.port, { w.port = it.filter(Char::isDigit).take(5); if (two) w.port6 = ((w.port.toIntOrNull() ?: 0) + 1).coerceAtMost(65535).toString() }, if (two) "IPv4 ポート" else "ポート", number = true)
            if (be) Muted("統合版は UDP を使います(Java版の 25565 とは別です)")
            if (two) Field(w.port6, { w.port6 = it.filter(Char::isDigit).take(5) }, "IPv6 ポート", number = true)
        }
        if (w.rt == "php") Muted("PHP ${w.php}(PocketMine 公式・作成時に自動で入れます)", size = 13)
        if (w.rt == "java" && w.adv) {
            Text("Java", color = C.text, fontWeight = FontWeight.Bold)
            JavaBox(w, auto = false)
            Field(w.jvm, { w.jvm = it }, "JVM引数")
            Muted("Web版で設定できるのは -XX: などのチューニングだけです。空のままでOK")
            val cur = SettingsLogic.jvmArgs(w.jvm)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsLogic.jvmPresets(t, w.version, w.java?.second, w.mem.toIntOrNull() ?: 0).forEach { p ->
                    SmallBtn((if (p.args == cur.joinToString(" ")) "✓ " else "") + p.title + if (p.rec) "(おすすめ)" else "") { w.jvm = p.args }
                }
            }
        }
    }
    if (w.rt == "java" && !w.adv) JavaBox(w, auto = false)
    if (w.isProxy) Muted(if (t == "waterdogpe") "WaterdogPE のポートは、最初の起動でできる config.yml で変えられます(初期値 19132)。" else "プロキシのポートは、最初の起動でできる設定ファイル(velocity.toml / config.yml)で変えられます(初期値 25577)。")
    if (t == "bds") Muted("統合版は UDP を使います。メモリの上限はなく、Java も使いません。")
}

private fun versionLabel(w: Wiz, v: JsonObject, newest: String?): String {
    val id = v.s("id")
    return if (id == "latest") "最新(いつも新しいビルド)" else id + if (id == newest) "(最新)" else if (v.bool("stable")) "" else if (w.type == "bds") "(プレビュー版)" else "(開発版)"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VersionCard(w: Wiz) {
    val t = w.type
    val snap = w.snap && w.adv
    val toast = LocalToast.current
    var open by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf<Prompt?>(null) }
    PromptDialog(custom) { custom = null }
    LaunchedEffect(t, snap) {
        val key = "$t|$snap"
        if (w.versions != null && w.versionsKey == key) return@LaunchedEffect
        w.versions = null
        try {
            val list = api().get("/catalog/$t?snapshots=$snap").obj().a("versions").map { it.obj() }
            w.versions = list; w.versionsKey = key
            val newest = if (t == "bds") list.firstOrNull { it.bool("stable") }?.s("id") else null
            if (w.version.isEmpty() || (list.none { it.s("id") == w.version } && t != "bds")) w.version = newest ?: list.firstOrNull()?.s("id") ?: ""
        } catch (e: CancellationException) { throw e } catch (e: Exception) { w.versions = emptyList(); w.err = e.message ?: "読み込めませんでした" }
    }
    LaunchedEffect(t, w.version) { // PocketMine の PHP はバージョンごとに違う
        if (t == "pocketmine" && w.version.isNotEmpty()) runCatching { w.php = api().get("/pocketmine/${enc(w.version)}/php").obj().str("php") ?: "8.2" }
    }
    Card {
        Text("バージョン", color = C.text, fontWeight = FontWeight.Bold)
        val list = w.versions
        if (list == null) Muted("読み込み中…") else {
            val newest = if (t == "bds") list.firstOrNull { it.bool("stable") }?.s("id") else null
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Btn(list.firstOrNull { it.s("id") == w.version }?.let { versionLabel(w, it, newest) } ?: if (w.version.isEmpty()) "選んでください" else "${w.version}(番号で指定)") { open = true }
                if (t != "bungeecord" && t != "waterdogpe" && w.adv) Row(verticalAlignment = Alignment.CenterVertically) {
                    Toggle(w.snap) { w.snap = it }
                    Text(if (t == "bds") "プレビュー版も表示" else "開発版も表示", color = C.text, fontSize = 13.sp)
                }
            }
            DropdownMenu(open, { open = false }) {
                list.forEach { v -> DropdownMenuItem({ Text(versionLabel(w, v, newest)) }, { w.version = v.s("id"); open = false }) }
                if (t == "bds") DropdownMenuItem({ Text("バージョン番号を入力…") }, {
                    open = false
                    custom = Prompt("バージョン番号を入力", "例: 1.21.50.07(参加する人のマイクラと同じに)", ok = "決める") { v ->
                        if (CreateLogic.validBdsVersion(v.trim())) w.version = v.trim() else toast("バージョンは「1.21.50.07」のように、数字と点で入れてください。")
                    }
                })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoaderCard(w: Wiz) {
    var loaders by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(w.version) {
        if (w.version.isEmpty()) return@LaunchedEffect
        loaders = null
        try {
            val ls = api().get("/arclight/${enc(w.version)}/loaders").obj().a("loaders").mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
            loaders = ls
            if (w.loader !in ls) w.loader = ls.firstOrNull() ?: ""
        } catch (e: CancellationException) { throw e } catch (e: Exception) { w.err = e.message ?: ""; loaders = emptyList() }
    }
    Card {
        Text("ローダー", color = C.text, fontWeight = FontWeight.Bold)
        Muted("どのローダーの上で動かすか(バージョンごとに使えるものが違います)")
        val ls = loaders
        if (ls == null) Muted("読み込み中…") else if (ls.isEmpty()) Muted("このバージョンは安定版がありません")
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ls.forEach { Chip(CreateLogic.LOADER_NAMES[it] ?: it, w.loader == it) { w.loader = it } } }
    }
}

// ---------- Java(見つける・選ぶ・ダウンロード) ----------
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JavaBox(w: Wiz, auto: Boolean) {
    val online = LocalOnline.current
    LaunchedEffect(w.type, w.version, w.javaTick) {
        if (w.rt != "java" || w.version.isEmpty()) return@LaunchedEffect
        val key = "${w.type}|${w.version}"
        if (w.javaKey == key && w.javaInfo != null) return@LaunchedEffect
        w.javaInfo = null; w.javaErr = false
        try {
            val i = api().get("/java?version=${enc(w.version)}&type=${w.type}").obj()
            w.javaKey = key; w.javaInfo = i
            val ok = CreateLogic.okJava(i)
            if (w.java == null || ok.none { it.first == w.java!!.first }) w.java = i.o("chosen").let { c -> if (c.s("path").isEmpty()) null else c.s("path") to (c.int("major") ?: 0) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { w.javaErr = true; w.err = e.message ?: "" }
    }
    LaunchedEffect(w.javaInfo) { // 自動でダウンロードする設定
        val i = w.javaInfo ?: return@LaunchedEffect
        if (auto && !w.autoTried && w.java == null && w.javaJob == null && i.bool("auto_download")) { w.autoTried = true; downloadJava(w) }
    }
    val i = w.javaInfo
    val job = w.javaJob
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (job != null) {
            Text("Java をダウンロードしています: ${job.s("stage")}", color = C.text, fontSize = 13.sp)
            LinearProgressIndicator({ (job.int("percent") ?: 0) / 100f }, Modifier.fillMaxWidth(), color = C.accent, trackColor = C.line)
            Muted("ダウンロードが終わるまで「作成」は押せません")
            SmallBtn("取り消す", enabled = online) { val id = job.s("id"); if (id.isNotEmpty()) w.scope.launch { runCatching { api().post("/jobs/$id/cancel", jsonOf()) } } }
        } else if (i == null) {
            if (w.javaErr) { Muted("Java を調べられませんでした。", color = C.warn, size = 13); SmallBtn("再検索", enabled = online) { w.javaKey = ""; w.javaTick++ } }
            else Muted("Java を探しています…", size = 13)
        } else if (w.java != null) {
            val ok = CreateLogic.okJava(i)
            if (w.adv) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ok.forEach { (p, m) -> Chip("Java $m ・ $p", w.java?.first == p) { w.java = p to m } }
                }
                SmallBtn("再検索", enabled = online) { w.javaKey = ""; w.javaTick++ }
            } else Text("Java ${w.java!!.second} を使います。", color = C.accent, fontSize = 13.sp)
        } else {
            val mb = i.int("download_size")?.takeIf { it >= 1024 * 1024 }?.let { "(約${it / 1024 / 1024}MB)" } ?: ""
            Muted("このバージョンには ${CreateLogic.javaNeed(i)} が必要ですが、PCに見つかりませんでした。", color = C.warn, size = 13)
            Btn("Java ${i.int("download_major")} をダウンロードする$mb", kind = Kind.PRIMARY, enabled = online) { downloadJava(w) }
            SmallBtn("再検索", enabled = online) { w.javaKey = ""; w.javaTick++ }
            Muted("Adoptium(Eclipse Temurin・無料)から取り、MCSM の java フォルダに置きます。PCに入っている Java やほかのアプリには影響しません。")
        }
    }
}

private fun downloadJava(w: Wiz) {
    val i = w.javaInfo ?: return
    if (w.javaJob != null) return
    w.javaJob = jsonOf("id" to "", "percent" to 0, "stage" to "準備しています…")
    w.scope.launch {
        try {
            val r = api().post("/java/download", jsonOf("major" to i.int("download_major"))).obj()
            val id = r.o("job").s("id")
            w.javaJob = jsonOf("id" to id, "percent" to 0, "stage" to "")
            val j = watchJob(id) { x -> w.javaJob = jsonOf("id" to id, "percent" to (x.int("percent") ?: 0), "stage" to x.s("stage")) }
            val res = j.o("result")
            if (j.s("state") == "done" && res.s("path").isNotEmpty()) { w.java = res.s("path") to (res.int("major") ?: 0); w.javaKey = ""; w.javaTick++ }
            else if (j.s("state") != "left") w.err = if (j.s("state") == "cancelled") "Java のダウンロードを取り消しました。" else "Java をダウンロードできませんでした: ${j.s("message")}"
        } catch (e: CancellationException) { throw e } catch (e: Exception) { w.err = e.message ?: "" }
        w.javaJob = null
    }
}

// ---------- 4. 確認 ----------
@Composable
fun ConfirmStep(w: Wiz) {
    val t = w.type; val rt = w.rt; val be = CreateLogic.edition(t) == "be"; val name = w.name.trim()
    val ctx = LocalContext.current
    val rows = mutableListOf("種類" to "${if (be) "統合版" else "Java版"} ・ ${CreateLogic.kind(t)?.name ?: t}", "バージョン" to if (w.version == "latest") "最新" else w.version, "サーバー名" to name)
    if (CreateLogic.needsPrepare(t)) rows += "用意のしかた" to (CreateLogic.PREPARE[w.prepare]?.first ?: "")
    if (t == "arclight" && w.loader.isNotEmpty()) rows += "ローダー" to (CreateLogic.LOADER_NAMES[w.loader] ?: w.loader)
    if (!w.isProxy) rows += listOf("説明(MOTD)" to w.motd.trim().ifEmpty { "$name (MCSM)" }, "最大人数" to "${w.playersN}人")
    if (rt != "native") rows += "メモリ" to CreateLogic.memText(w.mem.toIntOrNull() ?: 0)
    rows += "ポート" to if (w.isProxy) "設定ファイルで変更" else if (CreateLogic.twoPorts(t)) "${w.port}(IPv6 ${w.port6})・UDP" else "${w.port}${if (be) "・UDP" else ""}"
    if (w.adv && rt == "java") rows += "JVM引数" to w.jvm.ifEmpty { "なし" }
    if (w.icon.isNotEmpty()) rows += "アイコン" to "あり"
    Card {
        Title("作成する内容")
        rows.forEach { (k, v) -> KV(k, v) }
    }
    if (rt == "java") Card { Title("Java"); JavaBox(w, auto = true) }
    else if (rt == "php") Card { Title("PHP"); Muted("PocketMine 公式の PHP ${w.php}(Windows 用)を、作成のときに一緒に入れます(チェックサム確認あり)。サーバーのフォルダの bin\\php に置くので、PCには何もインストールされません。", size = 13) }
    CreateLogic.agreement(t)?.let { ag ->
        Card {
            Title(ag.title)
            Muted(ag.desc, size = 13)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(w.agree, { w.agree = it }, colors = CheckboxDefaults.colors(checkedColor = C.accent))
                Text(ag.check, color = C.text, fontSize = 13.sp)
            }
            ag.links.forEach { (l, u) -> SmallBtn(l) { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } }
            if (ag.note.isNotEmpty()) Muted(ag.note)
        }
    }
}

// ---------- 作成 ----------
fun create(w: Wiz) {
    if (w.creating) return
    val t = w.type; val rt = w.rt
    w.err = ""
    val mem = w.mem.toIntOrNull() ?: 2048
    val body = jsonOf(
        "name" to w.name.trim(), "server_type" to t, "version" to w.version, "port" to (w.port.toIntOrNull() ?: 0), "xms_mb" to minOf(1024, mem), "xmx_mb" to mem,
        "max_players" to w.playersN, "java_path" to if (rt == "java") w.java?.first else null, "java_major" to if (rt == "java") w.java?.second else null, "eula" to true,
        "port_v6" to if (CreateLogic.twoPorts(t)) w.port6.toIntOrNull() else null, "motd" to w.motd.trim(),
        "jvm_args" to if (w.adv && rt == "java") SettingsLogic.jvmArgs(w.jvm) else emptyList<String>(),
        "prepare" to if (t == "arclight") w.loader else w.prepare,
    )
    w.creating = true
    w.scope.launch {
        try {
            w.job = api().post("/servers/create", body).obj().o("job")
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // PC の言葉を出して、直す段へ戻す(名前が重なったら名前の段)
            (e as? ApiException)?.let { CreateLogic.fixStep(it.code) }?.let { w.step = it }
            w.err = e.message ?: "作れませんでした"
        } finally { w.creating = false }
    }
}
