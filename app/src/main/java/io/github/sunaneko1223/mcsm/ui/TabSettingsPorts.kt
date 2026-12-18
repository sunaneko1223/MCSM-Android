package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.data.strs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

private val FAM = listOf("v4" to "IPv4", "v6" to "IPv6")
private const val FAILS = "つながらなかったときに考えられること: ① Windows ファイアウォールが許可されていない " +
    "② 回線が「IPv4 over IPv6」(v6プラス・OCN バーチャルコネクト・transix・クロスパスなど)で、IPv4 は外から入れない" +
    "(IPv6 で入ってもらう) ③ マンションの共有回線・CGNAT ④ ルーターのセキュリティ設定。" +
    "※同じ家の Wi-Fi から試すと、開いていても入れないことがあります(スマホのモバイル回線で試してください)"

/** ポート(UPnP・使用IP・接続テスト・使うポート)。ルーターを調べるので、開いたときに読み込む。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PortsSection(s: JsonObject, adm: Boolean, ui: SaveUi) {
    val name = s.s("name")
    val online = LocalOnline.current
    val can = adm && online
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val clip = LocalClipboardManager.current
    val events = LocalServerEvents.current
    var d by remember(name) { mutableStateOf<JsonObject?>(null) }
    var asked by remember(name) { mutableStateOf(false) }
    var testing by remember(name) { mutableStateOf(false) }
    suspend fun load() { d = try { api().get(sp(name) + "/ports").obj() } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(errText(e)); d } }
    // 変えて、PC が返した最新の内容に替える。失敗したら読み直す
    fun post(path: String, b: JsonElement? = null, after: (suspend (JsonObject) -> Unit)? = null) = scope.go(toast) {
        try {
            val r = api().post(sp(name) + "/ports$path", b ?: jsonOf()).obj()
            if (after != null) after(r) else d = r
        } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(errText(e)); load() }
    }
    LaunchedEffect(name) { load() }
    LaunchedEffect(name) { events.filter { it.s("type") == "ports" || it.s("type") == "resync" }.collectLatest { delay(300); load() } }
    val x = d
    if (x == null) { Loading(); return }
    val upnp = x.bool("upnp"); val running = x.bool("running")
    val fam = x.strs("families").ifEmpty { listOf("v4", "v6") }
    val r = x.o("router"); val ext = x.o("external"); val pub = x.o("public")
    LaunchedEffect(name, r.bool("checked")) { if (!r.bool("checked") && !asked && adm) { asked = true; post("/router") } } // 初めて開いたときに 1 回だけ調べる

    Card {
        SetRow("自動開放", "サーバーの状態によってポートも自動で切り替えます(起動中だけ開けて、止めたら閉じる)。") { Toggle(upnp, enabled = can) { post("", jsonOf("upnp" to it)) } }
        Divider()
        Text("使用IP", color = C.text, fontWeight = FontWeight.Bold)
        Muted("開けるもの・接続テスト・ダッシュボードの参加方法に使います。")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FAM.forEach { (k, t) ->
                Chip(t, k in fam) {
                    if (!can) return@Chip
                    val next = if (k in fam) fam - k else fam + k
                    if (next.isEmpty()) toast("IPv4 か IPv6 のどちらかは選んでください") else post("", jsonOf("families" to next))
                }
            }
        }
        Divider()
        Text("ルーター情報", color = C.text, fontWeight = FontWeight.Bold)
        Muted(if (r.bool("found")) r.s("name").ifEmpty { "ルーター" } else if (!r.bool("checked")) "確認しています…" else r.s("error").ifEmpty { "見つかりませんでした" })
        val av = mutableMapOf<String, Pair<Boolean, String>>()
        if (r.bool("found")) {
            av["v4"] = true to "UPnP で開けられます"
            av["v6"] = if (!x.bool("ipv6_pc")) false to "このPCに IPv6 のアドレスがありません" else if (r.bool("v6")) true to "UPnP で IPv6 の穴あけができます"
            else false to "ルーターが UPnP での IPv6 の穴あけに対応していません(ルーターの設定画面で手動で許可できます)"
        } else if (r.bool("checked")) FAM.forEach { (k) -> av[k] = false to r.s("error") }
        val errs = mapOf("v4" to x.s("error"), "v6" to if (running && upnp) x.s("error6") else "")
        FAM.forEach { (k, t) ->
            val a = av[k]
            if (a == null) { KV(t, "—"); return@forEach }
            var (ok, why) = a
            if (ok && !errs[k].isNullOrEmpty()) { ok = false; why = errs[k]!! }
            val reach = ext.o(k).bool("ok")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Muted(t, Modifier.weight(0.3f))
                Text(if (ok) "自動で開けられます" else if (reach) "手動で開いています" else "自動では開けられません", color = if (ok || reach) C.accent else C.warn, modifier = Modifier.weight(0.7f))
            }
            if (!ok && why.isNotEmpty()) Muted(why)
        }
        if (r.bool("checked") && "v6" in fam && x.bool("ipv6_pc") && !(r.bool("found") && r.bool("v6"))) SmallBtn("IPv6 の設定のしかた") { scope.go(toast) { howto(x, ui) } }
    }
    Card {
        Title("接続テスト")
        val at = ext.dbl("at")
        Muted("外部の確認サービスに、外からつないでもらって確かめます。" + (at?.let { "(前回: ${io.github.sunaneko1223.mcsm.ui.logic.Logic.fmtStamp(it)})" } ?: ""))
        Btn(if (testing) "確認しています…" else "接続テスト", kind = Kind.PRIMARY, enabled = can && running && !testing) {
            testing = true
            scope.go(toast) { // 結果のあとは全体を読み直す(Web版と同じ)。失敗しても押せる状態に戻す
                try { api().post(sp(name) + "/ports/check", jsonOf()); load() }
                catch (e: CancellationException) { throw e } catch (e: Exception) { toast(errText(e)); load() }
                finally { testing = false }
            }
        }
        if (!running) Muted("サーバーを起動してから使えます(動いているサーバーにつないで確かめます)")
        val fails = mutableListOf<String>()
        FAM.forEach { (k, t) ->
            if (k !in fam) { KV(t, "使わない(使用IP で外しています)"); return@forEach }
            val e = ext[k]?.obj()?.takeIf { it.isNotEmpty() }
            val ip = e?.str("ip").orEmpty()
            val addr = if (e != null) (if (ip.isEmpty()) "—" else if (k == "v6") "[$ip]:${ext.int("port")}" else "$ip:${ext.int("port")}") else pub.str(k) ?: "—"
            if (e != null && !e.bool("ok")) fails.add(k)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Muted(t, Modifier.weight(0.2f)); Text(addr, color = C.text, modifier = Modifier.weight(0.6f))
                Text(if (e == null) "" else if (e.bool("ok")) "✅" else "❌")
                SmallBtn("コピー", enabled = addr != "—") { clip.setText(AnnotatedString(addr)); toast("$t のアドレスをコピーしました") }
            }
        }
        if (fails.isNotEmpty()) Muted(FAILS, color = C.warn)
    }
    Card {
        Title("使用ポート")
        x.a("ports").map { it.obj() }.forEach { p ->
            val sv = p.o("status"); val v4 = sv.s("v4") == "open"; val v6 = sv.s("v6") == "open"
            val (t, col) = when {
                !upnp -> "手動で開ける" to C.muted
                !running -> "閉じています(停止中)" to C.muted
                v4 || v6 -> "● ルーターで開放(${if (v4 && v6) "IPv4・IPv6" else if (v4) "IPv4" else "IPv6"})" to C.accent
                "error" in listOf(sv.s("v4"), sv.s("v6")) -> "● 開けられません" to C.danger
                else -> "● 開けています…" to C.muted
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("${p.s("name")}  ${p.int("port") ?: ""}/${p.s("proto")}", color = C.text, fontWeight = FontWeight.Bold)
                    Muted(t, color = col); if (p.s("source").isNotEmpty()) Muted(p.s("source"))
                }
                if (adm && p.bool("extra")) SmallBtn("外す", enabled = online) {
                    scope.go(toast) { if (ui.confirm("ポートを外す", "「${p.s("name")}」のポートを一覧から外しますか?(開いていれば閉じます)", "外す", true)) post("", jsonOf("remove" to p.int("index"))) }
                }
            }
            Divider()
        }
        if (adm) Btn("+ ポートを追加", enabled = online) { scope.go(toast) { addPort(x, ui, toast) { post("", jsonOf("add" to it)) } } }
    }
    Card {
        Title("手動開放")
        Muted("ルーターの設定画面の「ポート転送」「ポートマッピング」などに、次の内容を入れてください。")
        KV("転送先(このPCのIP)", "このPCのIP")
        x.a("ports").map { it.obj() }.forEach { p -> KV("ポート(${p.s("name")})", "${p.int("port")} / ${p.s("proto")}") }
        Muted("Windows ファイアウォールの設定は、PC の MCSM から行ってください(PC で管理者の確認が出るため)。", size = 13)
    }
}

private suspend fun addPort(d: JsonObject, ui: SaveUi, toast: (String) -> Unit, send: (Map<String, Any?>) -> Unit) {
    val protos = d.strs("protos").ifEmpty { listOf("TCP", "UDP", "TCP/UDP") }
    val a = ui.ask(
        "ポートを追加", listOf("プラグインなどで使うポートを足します。UPnP がオンなら、サーバーを起動している間一緒に開けます。"),
        protos.map { (if (it == "TCP/UDP") "TCP と UDP" else it) to false }, listOf("名前(例: Simple Voice Chat)" to "", "ポート" to "24454"),
    )
    if (a.index < 0) return
    val nm = a.values[0].trim()
    val port = a.values[1].trim().toIntOrNull()
    if (nm.isEmpty()) { toast("名前を入れてください"); return }
    if (port == null || port !in 1..65535) { toast("ポートは 1〜65535 で入れてください"); return }
    send(mapOf("name" to nm, "port" to port, "proto" to protos[a.index]))
}

private suspend fun howto(d: JsonObject, ui: SaveUi) {
    val rows = listOf("宛先 IPv6 アドレス: " + d.s("ipv6_addr").ifEmpty { "(このPCの IPv6 アドレス)" }) +
        d.a("ports").map { it.obj() }.map { "宛先ポート(${it.s("name")}): ${it.int("port")} / ${it.s("proto")}" } + "方向: 外 → 内(受信)・許可"
    ui.ask(
        "IPv6 の設定のしかた",
        listOf(
            "このルーターは、MCSM から自動で IPv6 を開けられません(UPnP 非対応)。ルーターの設定画面で、次のどちらかを1回だけ設定してください。そのあとは、MCSM が Windows ファイアウォールで、このサーバーだけを通します。",
            "A. IPv6 をルーターで通す(かんたん): ルーターの設定画面で「IPv6 パケットフィルタ」「IPv6 ファイアウォール」「IPv6 セキュリティ」などを探して、外からの IPv6 を通す設定にします。守りは Windows ファイアウォールになります。",
            "B. このポートだけルーターで通す(より安全): 「フィルタエントリー(IPv6)」などに、次の例外を追加します。PC の IPv6 アドレスやポートが変わったら、直す必要があります。",
        ) + rows + "設定したら、「接続テスト」で確かめられます。",
        listOf("閉じる" to false),
    )
}
