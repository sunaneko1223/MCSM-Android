package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.Pc
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.coroutines.launch

/** PC を選んで入る。今の PC と違うときは、送信中の作業をやめてから切り替える。 */
@Composable
fun rememberPcPicker(): (Pc, () -> Unit) -> Unit {
    val nav = LocalNav.current
    val jobs = LocalJobs.current
    val session = McsmApp.instance.session
    return { p, done ->
        jobs.switchPc(p.id)
        session.select(p)
        done()
        // シートと一緒に消えないよう、アプリの scope で確かめる
        session.scope.launch { checkAuth(nav) }
    }
}

/** PC の一覧(名前・アドレス・最後に使った日)と「PC を追加」。画面とシートで同じものを使う。 */
@Composable
fun PcRows(onPick: (Pc) -> Unit, onAdd: () -> Unit) {
    val session = McsmApp.instance.session
    val pc by session.pc.collectAsState()
    var pcs by remember { mutableStateOf(McsmApp.instance.store.pcs) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    val jobs = LocalJobs.current
    val nav = LocalNav.current
    ConfirmDialog(confirm) { confirm = null }
    val now = System.currentTimeMillis() / 1000
    Btn("＋ PC を追加(QR を読む)", Modifier.fillMaxWidth(), Kind.PRIMARY, onClick = onAdd)
    pcs.sortedByDescending { it.lastUsed }.forEach { p ->
        Card(onClick = { onPick(p) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(p.name, color = C.text, fontWeight = FontWeight.Bold)
                        if (p.id == pc?.id) Pill("使用中", C.accent, Color(0xFF123A2C))
                    }
                    Muted(p.urls.firstOrNull() ?: "")
                    Muted(if (p.lastUsed > 0) "最後に使った: " + Logic.ago(p.lastUsed / 1000, now) else "まだ使っていません")
                }
                SmallBtn("外す", danger = true) {
                    confirm = Confirm("PC を外す", "${p.name} をこのアプリから外します(PC の MCSM には何もしません)。", "外す", true) {
                        val wasCurrent = p.id == pc?.id
                        session.forget(p.id)
                        pcs = McsmApp.instance.store.pcs
                        if (wasCurrent) {
                            jobs.switchPc(session.pc.value?.id)
                            nav.replace(Route.PcList) // 使っていた PC を外したら、PC の一覧から選び直す
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PcsScreen() {
    val nav = LocalNav.current
    val pick = rememberPcPicker()
    Column(Modifier.fillMaxSize()) {
        Header("PC の一覧", back = if (nav.stack.size > 1) ({ nav.back() }) else null)
        TabBody {
            PcRows(onPick = { pick(it) {} }, onAdd = { nav.go(Route.AddPc) })
        }
    }
}

/** 上の 🖥 ▾ から、下から出す PC の一覧。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PcSwitchSheet(onClose: () -> Unit) {
    val nav = LocalNav.current
    val pick = rememberPcPicker()
    ModalBottomSheet(onDismissRequest = onClose, containerColor = C.panel) {
        Column(Modifier.padding(14.dp, 0.dp, 14.dp, 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Title("PC を切り替える")
            PcRows(onPick = { pick(it, onClose) }, onAdd = { onClose(); nav.go(Route.AddPc) })
        }
    }
}
