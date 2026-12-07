package io.github.sunaneko1223.mcsm.ui

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.fmtTime
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val ROLES = listOf("admin" to "管理者", "operator" to "オペレーター", "viewer" to "見るだけ")

@Composable
fun QrImage(text: String, sizeDp: Int = 180) {
    val bmp = remember(text) { runCatching { BarcodeEncoder().encodeBitmap(text, BarcodeFormat.QR_CODE, 600, 600) }.getOrNull() }
    if (bmp != null) Image(bmp.asImageBitmap(), "QR", Modifier.size(sizeDp.dp).background(androidx.compose.ui.graphics.Color.White))
}

/** API & Remote(スマホ): Web版のアカウント・端末・許可待ち・招待リンク。AI連携の設定は PC で。 */
@Composable
fun RemoteScreen() {
    val (d, reload) = rememberLoad("remote", setOf("web_pending")) { if (can("admin")) api().get("/web/overview").obj() else null }
    val run = rememberRunner()
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val toast = LocalToast.current
    var invite by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var edit by remember { mutableStateOf<JsonObject?>(null) }
    var approve by remember { mutableStateOf<JsonObject?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    Column(Modifier.fillMaxSize()) {
        Header("API & Remote")
        TabBody {
            if (!can("admin")) {
                Card { Muted("アカウント・端末の管理は管理者だけができます。", size = 13) }
                return@TabBody
            }
            Card {
                Title("招待リンク")
                Muted("友達や自分の別の端末のアカウントを作るリンクです。24時間・1人だけ使えます。作ったあと、許可が必要です。")
                val inv = invite
                if (inv == null) {
                    Btn("+ 招待リンクを作る", kind = Kind.PRIMARY) {
                        run.run { invite = api().post("/web/invites").obj()["urls"].arr().firstOrNull()?.prim()?.content }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { QrImage(inv) }
                    Text(inv, color = C.text, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallBtn("コピー") { clip.setText(AnnotatedString(inv)); toast("コピーしました") }
                        SmallBtn("送る") {
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, inv), "招待リンクを送る"))
                        }
                    }
                }
            }
            if (d == null) { Loading(); return@TabBody }
            val pending = d.a("pending").map { it.obj() }
            if (pending.isNotEmpty()) {
                Card {
                    Title("許可を待っています(${pending.size})")
                    pending.forEach { p ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text((if (p.s("kind") == "account") "新しいアカウント: " else "新しい端末: ") + p.s("name"), color = C.text, fontWeight = FontWeight.Bold)
                            Muted("${p.s("label")} ・ ${p.s("ip")} ・ 確認コード ${p.s("code").chunked(3).joinToString(" ")}")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SmallBtn("許可") { if (p.s("kind") == "account") approve = p else run.run("許可しました") { api().post("/web/pending/${p.s("id")}", jsonOf("approve" to true)); reload() } }
                                SmallBtn("拒否", danger = true) { run.run("拒否しました") { api().post("/web/pending/${p.s("id")}", jsonOf("approve" to false)); reload() } }
                            }
                            Divider()
                        }
                    }
                }
            }
            val accounts = d.a("accounts").map { it.obj() }
            Card {
                Title("アカウント(${accounts.size})")
                accounts.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(a.s("name"), color = C.text, fontWeight = FontWeight.Bold)
                                Pill(a.s("role_label"), C.accent, androidx.compose.ui.graphics.Color(0xFF123A2C))
                            }
                            val sv = (a["servers"] as? JsonPrimitive)?.content?.let { if (it == "*") "すべて" else it } ?: a["servers"].arr().mapNotNull { it.prim()?.content }.joinToString("・").ifEmpty { "なし" }
                            Muted("サーバー: $sv ・ 端末 ${a.int("devices") ?: 0}台")
                        }
                        SmallBtn("編集") { edit = a }
                        SmallBtn("削除", danger = true) {
                            confirm = Confirm("アカウントを削除", "${a.s("name")} を削除します。この人のすべての端末からも入れなくなります。", "削除", true) {
                                run.run("削除しました") { api().delete("/web/accounts/${a.s("id")}"); reload() }
                            }
                        }
                    }
                }
            }
            val devices = d.a("devices").map { it.obj() }
            Card {
                Title("ログインしている端末(${devices.size})")
                devices.forEach { dv ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(dv.s("label"), color = C.text, fontWeight = FontWeight.Bold)
                            Muted("${dv.s("account")} ・ 最後に使った: ${fmtTime(dv.dbl("last_seen"))} ・ ${dv.s("ip")}")
                        }
                        SmallBtn("外す") {
                            confirm = Confirm("端末を外す", "${dv.s("account")} の ${dv.s("label")} を外します。もう一度ログインと許可が必要になります。", "外す") {
                                run.run("外しました") { api().delete("/web/devices/${dv.s("id")}"); reload() }
                            }
                        }
                    }
                }
            }
            Card {
                Title("AI連携")
                Muted("AI アプリの追加と「AIにできること」の許可は、PC の MCSM で行います。", size = 13)
            }
        }
    }
    edit?.let { a ->
        RoleDialog("${a.s("name")} を編集", a.s("role"), a["servers"], { edit = null }) { role, servers ->
            run.run("保存しました") { api().put("/web/accounts/${a.s("id")}", jsonOf("role" to role, "servers" to servers)); reload() }
        }
    }
    approve?.let { p ->
        RoleDialog("${p.s("name")} を許可", "viewer", JsonPrimitive("*"), { approve = null }) { role, servers ->
            run.run("許可しました") { api().post("/web/pending/${p.s("id")}", jsonOf("approve" to true, "role" to role, "servers" to servers)); reload() }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoleDialog(title: String, role0: String, servers0: kotlinx.serialization.json.JsonElement?, onClose: () -> Unit, onSave: (String, Any) -> Unit) {
    val (list, _) = rememberServers()
    var role by remember { mutableStateOf(role0) }
    var all by remember { mutableStateOf((servers0 as? JsonPrimitive)?.content == "*") }
    var picked by remember { mutableStateOf(servers0.arr().mapNotNull { it.prim()?.content }.toSet()) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        containerColor = C.card,
        confirmButton = { TextButton({ onClose(); onSave(role, if (role == "admin" || all) "*" else picked.toList()) }) { Text("保存", color = C.accent) } },
        dismissButton = { TextButton(onClose) { Text("キャンセル", color = C.muted) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Muted("役割")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ROLES.forEach { (k, l) -> Chip(l, role == k) { role = k } } }
                if (role != "admin") {
                    Muted("サーバー")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("すべて", all) { all = true }
                        Chip("選んだものだけ", !all) { all = false }
                    }
                    if (!all) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        (list ?: emptyList()).map { it.s("name") }.forEach { n -> Chip(n, n in picked) { picked = if (n in picked) picked - n else picked + n } }
                    }
                }
            }
        },
    )
}
