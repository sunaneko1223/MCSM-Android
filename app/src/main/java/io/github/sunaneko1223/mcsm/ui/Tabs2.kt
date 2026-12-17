package io.github.sunaneko1223.mcsm.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.fmtMb
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.data.strs
import io.github.sunaneko1223.mcsm.data.enc
import kotlinx.serialization.json.JsonObject

// ================= 設定(server.properties など)=================
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsTab(s: JsonObject) {
    val name = s.s("name")
    val (d, reload) = rememberLoad(name) { api().get(sp(name) + "/settings").obj() }
    val run = rememberRunner()
    val toast = LocalToast.current
    val adm = can("admin")
    val edits = remember(d) { mutableStateMapOf<String, String>() }
    TabScroll {
        if (d == null) { Loading(); return@TabScroll }
        val items = d.a("items").map { it.obj() }
        if (items.isEmpty()) {
            Card { Muted(if (!d.bool("exists")) "設定ファイルは最初の起動で作られます。一度起動してから変更してください。" else "このサーバーの設定は、PC の MCSM か設定ファイルで変えてください。", size = 13) }
        }
        for (g in d.strs("groups")) {
            val gi = items.filter { it.s("group") == g }
            if (gi.isEmpty()) continue
            Card {
                Title(g)
                gi.forEach { i ->
                    val key = i.s("key")
                    val cur = edits[key] ?: i.s("value")
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        when (i.s("kind")) {
                            "bool" -> SetRow(i.s("label"), i.s("desc")) { Toggle(cur == "true", enabled = adm) { edits[key] = it.toString() } }
                            "enum" -> {
                                Text(i.s("label"), color = C.text, fontWeight = FontWeight.Bold)
                                if (i.s("desc").isNotEmpty()) Muted(i.s("desc"))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    i.a("options").forEach { o ->
                                        val pair = o.arr()
                                        val v = pair.getOrNull(0)?.prim()?.content ?: ""
                                        val l = pair.getOrNull(1)?.prim()?.content ?: v
                                        Chip(l, cur == v) { if (adm) edits[key] = v }
                                    }
                                }
                            }
                            else -> {
                                Text(i.s("label"), color = C.text, fontWeight = FontWeight.Bold)
                                if (i.s("desc").isNotEmpty()) Muted(i.s("desc"))
                                Field(cur, { edits[key] = it }, key, number = i.s("kind") == "int", enabled = adm)
                            }
                        }
                        Divider()
                    }
                }
            }
        }
        if (adm && items.isNotEmpty()) {
            val changes = edits.filter { (k, v) -> items.firstOrNull { it.s("key") == k }?.s("value") != v }
            Btn(if (changes.isEmpty()) "変更はありません" else "保存(${changes.size}件)", Modifier.fillMaxWidth(), Kind.PRIMARY, enabled = changes.isNotEmpty()) {
                run.run(onError = null) {
                    val r = api().post(sp(name) + "/properties", jsonOf("changes" to changes, "fingerprint" to d.str("fingerprint"))).obj()
                    edits.clear()
                    reload()
                    toast(if (r.bool("restart_needed")) "保存しました。再起動すると反映されます" else "保存しました")
                }
            }
        }
        val launch = d.o("launch")
        if (adm && launch.int("xmx_mb") != null && d.o("kind").s("runtime") != "native") {
            var xmx by remember(launch) { mutableStateOf(launch.int("xmx_mb").toString()) }
            Card {
                Title("起動の設定")
                Field(xmx, { xmx = it.filter(Char::isDigit) }, "最大メモリ(MB)", number = true)
                Muted("Java の場所などは PC の MCSM で変えてください。")
                Btn("保存", enabled = (xmx.toIntOrNull() ?: 0) >= 512) {
                    val x = xmx.toInt()
                    run.run("保存しました") { api().post(sp(name) + "/launch", jsonOf("xmx_mb" to x, "xms_mb" to minOf(x, launch.int("xms_mb") ?: 1024))); reload() }
                }
            }
        }
    }
}

// ================= ポート =================
@Composable
fun PortsTab(s: JsonObject) {
    val name = s.s("name")
    val (d, reload) = rememberLoad(name, setOf("ports"), name) { api().get(sp(name) + "/ports").obj() }
    val run = rememberRunner()
    val adm = can("admin")
    TabScroll {
        if (d == null) { Loading(); return@TabScroll }
        Card {
            SetRow("自動開放(UPnP)", "サーバーの状態に合わせて、ルーターのポートを開け閉めします。") {
                Toggle(d.bool("upnp"), enabled = adm) { on -> run.run("変えました") { api().post(sp(name) + "/ports", jsonOf("upnp" to on)); reload() } }
            }
        }
        Card {
            Title("使うポート")
            d.a("ports").map { it.obj() }.forEach { p ->
                val st = p.o("status")
                fun l(x: String?) = when (x) { "open" -> "開いている"; "error" -> "失敗"; "closed" -> "閉じている"; else -> "-" }
                Column {
                    Text("${p.s("name")}  ${p.int("port") ?: ""}/${p.s("proto")}", color = C.text, fontWeight = FontWeight.Bold)
                    Muted("IPv4 ${l(st.str("v4"))} ・ IPv6 ${l(st.str("v6"))}")
                }
                Divider()
            }
            d.str("error")?.takeIf { it.isNotBlank() }?.let { Muted(it, color = C.warn) }
        }
        Card {
            Title("外から入れるか")
            val ext = d.o("external")
            if (ext.isEmpty()) Muted("まだ確かめていません")
            listOf("v4" to "IPv4", "v6" to "IPv6").forEach { (k, l) ->
                ext[k]?.let { e -> val o = e.obj(); Muted("$l ${o.s("ip")} ${if (o.bool("ok")) "✅ 入れる" else "❌ 入れない"}", size = 13) }
            }
            if (adm) Btn("接続テスト", enabled = s.s("state") == "RUNNING") { run.run("確かめました") { api().post(sp(name) + "/ports/check"); reload() } }
            if (s.s("state") != "RUNNING") Muted("サーバーを起動してから確かめられます")
        }
        Muted("Windows ファイアウォールの設定は、PC の MCSM から行ってください(PC で管理者の確認が出るため)。")
    }
}
