package io.github.sunaneko1223.mcsm

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import io.github.sunaneko1223.mcsm.notify.Notifier
import io.github.sunaneko1223.mcsm.ui.AppRoot
import io.github.sunaneko1223.mcsm.ui.McsmTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        // 通知から開いたときは、その PC に切り替えてからサーバーを開く(画面を回しただけのときはしない)
        val fresh = savedInstanceState == null
        if (fresh) intent?.getStringExtra(Notifier.EXTRA_PC)?.let { id ->
            McsmApp.instance.store.pcs.firstOrNull { it.id == id }?.let { McsmApp.instance.session.select(it) }
        }
        val openServer = if (fresh) intent?.getStringExtra(Notifier.EXTRA_SERVER) else null
        setContent { McsmTheme { AppRoot(openServer) } }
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
