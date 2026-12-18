package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.strs
import io.github.sunaneko1223.mcsm.ui.logic.AccountLogic
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountsCard(accounts: List<JsonObject>, names: List<String>, reload: () -> Unit) {
    val run = rememberRunner()
    val online = LocalOnline.current
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var edit by remember { mutableStateOf<JsonObject?>(null) }
    var reset by remember { mutableStateOf<JsonObject?>(null) }
    var ban by remember { mutableStateOf<JsonObject?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    val now = System.currentTimeMillis() / 1000
    Card {
        Title("アカウント(${accounts.size})")
        if (accounts.isEmpty()) Muted("まだアカウントがありません。")
        accounts.forEach { a ->
            val owner = a.bool("owner"); val admin = a.s("role") == "admin"
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text((if (owner) "👑 " else "") + a.s("name"), color = C.text, fontWeight = FontWeight.Bold)
                    Pill(if (owner) "オーナー" else a.s("role_label"), C.accent, androidx.compose.ui.graphics.Color(0xFF123A2C))
                }
                val sv = a["servers"]
                Muted("サーバー: " + AccountLogic.serversText(sv.arrStrs(), (sv as? JsonPrimitive)?.content == "*"))
                a.a("device_list").map { it.obj() }.forEach { dv ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Muted("${AccountLogic.deviceIcon(dv.s("label"))} ${dv.s("label")} ・ ${if (dv["session"].let { (it as? JsonPrimitive)?.content == "false" }) "ログアウト中 ・ " else ""}${Logic.ago(dv.dbl("last_seen")?.toLong() ?: now, now)} ・ ${Logic.whereText(dv.s("ip"))}", Modifier.weight(1f))
                        if (!owner) SmallBtn("ログアウト", enabled = online) {
                            confirm = Confirm("ログアウト", "${dv.s("label")} を外します。この端末はもう一度ログインと許可が必要になります。", "ログアウト", true) {
                                run.run("ログアウトしました") { try { api().delete("/web/devices/" + enc(dv.s("id"))) } finally { reload() } }
                            }
                        }
                    }
                }
                if (owner) Muted("自分の端末とパスワードは「アカウント」から")
                else if (admin) Muted("管理者のアカウントは PC の MCSM からだけ変えられます") // 管理者の行には操作を出さない
                else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallBtn("編集", enabled = online) { edit = a }
                    SmallBtn("パスワードを作り直す", enabled = online) { reset = a }
                    SmallBtn("BAN", danger = true, enabled = online) { ban = a }
                    SmallBtn("削除", danger = true, enabled = online) {
                        confirm = Confirm("アカウントを削除", "${a.s("name")} を削除します。この人のすべての端末からも入れなくなります(また招待すれば作り直せます)。", "削除", true) {
                            run.run("削除しました") { try { api().delete("/web/accounts/" + enc(a.s("id"))) } finally { reload() } }
                        }
                    }
                }
                Divider()
            }
        }
    }
    edit?.let { a ->
        val pick = remember(a) { Pick(a.s("role"), a["servers"]) }
        AlertDialog(
            onDismissRequest = { edit = null }, containerColor = C.card, title = { Text("${a.s("name")} を編集") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { RolePicker(pick, names) } },
            confirmButton = {
                TextButton({
                    edit = null
                    run.run("保存しました") { try { api().put("/web/accounts/" + enc(a.s("id")), jsonOf("role" to pick.role, "servers" to pick.servers())) } finally { reload() } }
                }) { Text("保存", color = C.accent) }
            },
            dismissButton = { TextButton({ edit = null }) { Text("キャンセル", color = C.muted) } },
        )
    }
    reset?.let { a -> ResetPasswordDialog(a, { reset = null }) }
    ban?.let { a -> BanDialog(a, run, { ban = null }, reload) }
}

private fun kotlinx.serialization.json.JsonElement?.arrStrs() = (this as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it.prim()?.content }

@Composable
private fun ResetPasswordDialog(a: JsonObject, close: () -> Unit) {
    val run = rememberRunner()
    val toast = LocalToast.current
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = close, containerColor = C.card, title = { Text("${a.s("name")} のパスワードを作り直す") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Field(pw, { pw = it }, "パスワード(8 文字以上)", password = true)
                Field(pw2, { pw2 = it }, "もう一度", password = true)
                if (msg.isNotEmpty()) Muted(msg, color = C.danger, size = 13)
                Muted("作り直すと、この人のすべての端末がログアウトします。新しいパスワードは本人に伝えてください。")
            }
        },
        confirmButton = {
            TextButton({
                val c = Logic.checkPassword(pw, pw2)
                msg = c.pw.ifEmpty { c.pw2 }
                if (msg.isEmpty()) run.run(onError = { msg = it.message ?: "変えられませんでした" }) {
                    api().put("/web/accounts/${enc(a.s("id"))}/password", jsonOf("password" to pw))
                    close(); toast("パスワードを変えました。すべての端末でログインし直してもらってください")
                }
            }) { Text("保存", color = C.accent) }
        },
        dismissButton = { TextButton(close) { Text("キャンセル", color = C.muted) } },
    )
}

@Composable
// run は AccountsCard のもの: ダイアログが閉じても POST が切れないように
private fun BanDialog(a: JsonObject, run: Runner, close: () -> Unit, reload: () -> Unit) {
    val ips = Logic.internetIps(a.a("device_list").map { it.obj().s("ip") })
    var withIp by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close, containerColor = C.card, title = { Text("${a.s("name")} を BAN します") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Muted("・アカウントを消し、すべての端末からログアウトさせます", size = 13)
                Muted("・解除するまで、この人の端末では招待リンクもアカウント作りも使えません", size = 13)
                Muted("・Discord でつないでいれば、Discord での操作もできなくなります", size = 13)
                Muted("・ほかの人の PC につないでいる分には関係しません", size = 13)
                if (ips.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(withIp, { withIp = it }, colors = CheckboxDefaults.colors(checkedColor = C.accent))
                    Text("IP も BAN する(${ips.joinToString("・")})", color = C.text, fontSize = 13.sp)
                }
                if (ips.isNotEmpty()) Muted("MCSM の Web版とアプリだけ止めます。マインクラフトには入れます。")
            }
        },
        confirmButton = {
            TextButton({
                close()
                run.run("${a.s("name")} を BAN しました") { try { api().post("/web/accounts/${enc(a.s("id"))}/ban", jsonOf("ip" to (ips.isNotEmpty() && withIp))) } finally { reload() } }
            }) { Text("BAN する", color = C.danger) }
        },
        dismissButton = { TextButton(close) { Text("キャンセル", color = C.muted) } },
    )
}

@Composable
fun BansCard(bans: List<JsonObject>, reload: () -> Unit) {
    val run = rememberRunner()
    val online = LocalOnline.current
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    Card {
        Title("BAN リスト")
        Muted("BAN した人はこの PC につなげません(ほかの人の PC には関係しません)。解除しても、アカウントは戻りません。")
        if (bans.isEmpty()) Muted("ありません。")
        bans.forEach { b ->
            val extra = listOf("端末 ${b.int("device_count") ?: 0}台") + b.strs("ips").let { if (it.isEmpty()) emptyList() else listOf("IP: " + it.joinToString("・")) } +
                b.a("discord").size.let { if (it == 0) emptyList() else listOf("Discord ${it}人") }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Muted("${b.s("name")}  (${Logic.fmtStamp(b.dbl("at")).take(10)}) ・ ${extra.joinToString(" ・ ")}", Modifier.weight(1f))
                SmallBtn("解除", enabled = online) {
                    confirm = Confirm("BAN を解除", "${b.s("name")} の BAN を解除します。アカウントは戻りません。", "解除") {
                        run.run("解除しました") { try { api().delete("/web/bans/" + enc(b.s("id"))) } finally { reload() } }
                    }
                }
            }
        }
    }
}
