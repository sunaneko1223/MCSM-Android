package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.sunaneko1223.mcsm.BuildConfig
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.R
import io.github.sunaneko1223.mcsm.data.NotifyMode
import io.github.sunaneko1223.mcsm.data.NotifySettings
import io.github.sunaneko1223.mcsm.notify.Notifier
import io.github.sunaneko1223.mcsm.ui.logic.AppSettingsLogic
import io.github.sunaneko1223.mcsm.update.Updater
import kotlinx.coroutines.launch

private val MODES = listOf(
    NotifyMode.LIVE to ("すぐ届く(常駐)" to "PC とつなぎっぱなしにします。通知欄に「MCSM 接続中」が出続けます(長押し → その通知だけオフにすると隠せます)。"),
    NotifyMode.POLL to ("15分ごとに確認" to "常駐しません。電池にやさしいですが、最大15分くらい遅れます。"),
    NotifyMode.OFF to ("オフ" to "アプリを開いているときだけ受け取ります。"),
)

@Composable
fun AppSettingsScreen() {
    val nav = LocalNav.current
    val app = McsmApp.instance
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberPcPicker()
    val cur by app.session.pc.collectAsState() // PC の通知を切り替えたら読み直す
    var n by remember { mutableStateOf(app.store.notify) }
    var pcs by remember(cur) { mutableStateOf(app.store.pcs) }
    var update by remember { mutableStateOf("バージョン ${BuildConfig.VERSION_NAME}") }
    var licenses by remember { mutableStateOf(false) }
    fun save(x: NotifySettings) {
        n = x
        app.store.notify = x
        Notifier.applyMode(ctx)
    }
    Column(Modifier.fillMaxSize()) {
        Header("アプリ設定")
        TabScroll {
            Card {
                Title("アプリを閉じているときの受け方")
                MODES.forEach { (m, t) ->
                    SetRow(t.first, t.second, onClick = { save(n.copy(mode = m.name)) }) { Chip(if (n.modeEnum == m) "選択中" else "選ぶ", n.modeEnum == m) { save(n.copy(mode = m.name)) } }
                    Divider()
                }
            }
            Card {
                Title("知らせること")
                SetRow("サーバーが落ちた・起動した") { Toggle(n.serverState) { save(n.copy(serverState = it)) } }
                Divider()
                SetRow("プレイヤーが入った・出た") { Toggle(n.players) { save(n.copy(players = it)) } }
                if (AppSettingsLogic.showApprovalToggle(pcs)) {
                    Divider()
                    SetRow("確認が必要なこと", "AIの操作の確認・新しい端末。オーナーの PC だけに届きます。") { Toggle(n.admin) { save(n.copy(admin = it)) } }
                }
            }
            Card {
                Title("通知する PC")
                pcs.forEach { p ->
                    SetRow(p.name, p.urls.firstOrNull() ?: "") { Toggle(p.notify) { app.session.setNotify(p.id, it); pcs = app.store.pcs } }
                    Divider()
                }
                Muted("オンの PC が増えるほど、裏でつながる数が増えて、電池と通信を多く使います。")
            }
            Card(padding = PaddingValues(horizontal = 14.dp)) {
                SetRow("アプリの更新", update, onClick = {
                    update = "確かめています…"
                    scope.launch {
                        val r = Updater.check()
                        if (r == null) update = "確かめられませんでした(ネットにつながっているか確かめてください)"
                        else if (!r.newer) update = "バージョン ${BuildConfig.VERSION_NAME} ・ 最新です"
                        else {
                            update = "${r.version} があります。ダウンロードしています…"
                            update = Updater.downloadAndInstall(ctx, r)
                        }
                    }
                }) { Muted("›", size = 18) }
            }
            Muted("PC の一覧")
            PcRows(onPick = { pick(it) {}; pcs = app.store.pcs }, onAdd = { nav.go(Route.AddPc) })
            Card {
                SetRow("アプリについて", "MCSM Android ${BuildConfig.VERSION_NAME} ・ MIT License")
                Divider()
                SetRow("使っている部品のライセンス", onClick = { licenses = true }) { Muted("›", size = 18) }
            }
        }
    }
    if (licenses) LicensesDialog { licenses = false }
}

@Composable
private fun LicensesDialog(onClose: () -> Unit) {
    val res = LocalContext.current.resources
    val text = remember { res.openRawResource(R.raw.licenses).bufferedReader().use { it.readText() } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("使っている部品のライセンス") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Muted(text) } },
        confirmButton = { TextButton(onClose) { Text("閉じる", color = C.accent) } },
        containerColor = C.card,
    )
}
