package io.github.sunaneko1223.mcsm.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.fmtBytes
import io.github.sunaneko1223.mcsm.data.fmtTime
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.data.strs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject

/** 読み込み → 表示。reload で読み直し。server のお知らせ(types)が来たら自動で読み直す。 */
@Composable
fun <T> rememberLoad(key: Any, events: Set<String> = emptySet(), server: String? = null, load: suspend () -> T): Pair<T?, () -> Unit> {
    var data by remember(key) { mutableStateOf<T?>(null) }
    var tick by remember(key) { mutableStateOf(0) }
    val toast = LocalToast.current
    LaunchedEffect(key, tick) {
        try {
            data = load()
        } catch (e: Exception) {
            toast(e.message ?: "読み込めませんでした")
        }
    }
    if (events.isNotEmpty()) {
        LaunchedEffect(key) {
            McsmApp.instance.session.events
                .filter { e -> e.s("type") == "resync" || (e.s("type") in events && (server == null || e.s("server") == server)) }
                .collectLatest { delay(300); tick++ } // 続けて来たら最後の1回だけ読み直す
        }
    }
    return data to { tick++ }
}

@Composable
fun Loading() = Empty("読み込み中…")

@Composable
fun KV(k: String, v: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Muted(k, Modifier.weight(0.4f))
        Text(v, color = C.text, modifier = Modifier.weight(0.6f))
    }
}

