package io.github.sunaneko1223.mcsm

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import io.github.sunaneko1223.mcsm.notify.Notifier
import io.github.sunaneko1223.mcsm.ui.AppRoot
import io.github.sunaneko1223.mcsm.ui.McsmTheme

class MainActivity : ComponentActivity() {
    /** 開いている間に押された通知。 */
    private var opened by mutableStateOf<Notifier.Open?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        // 通知から開いたときは、その PC に切り替えてからサーバーを開く(画面を回しただけのときはしない)
        val open = if (savedInstanceState == null) Notifier.readOpen(intent) else null
        McsmApp.instance.store.pcs.firstOrNull { it.id == open?.pcId }?.let { McsmApp.instance.session.select(it) }
        setContent { McsmTheme { AppRoot(open?.server, opened) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Notifier.readOpen(intent)?.takeIf { o -> McsmApp.instance.store.pcs.any { it.id == o.pcId } }?.let { opened = it }
    }

    override fun onStart() {
        super.onStart()
        Notifier.applyMode(this) // 通知の受け方(常駐・15分ごと)を設定どおりに
        McsmApp.instance.session.resumeEvents()
    }

    override fun onStop() {
        // 画面を閉じている間は、画面用の接続を切る(画面を回しただけのときは切らない)
        if (!isChangingConfigurations) McsmApp.instance.session.pauseEvents()
        super.onStop()
    }
}
