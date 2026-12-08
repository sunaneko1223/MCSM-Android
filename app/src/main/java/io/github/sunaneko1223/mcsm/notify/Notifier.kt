package io.github.sunaneko1223.mcsm.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import io.github.sunaneko1223.mcsm.MainActivity
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.R
import io.github.sunaneko1223.mcsm.data.NotifyMode
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.TimeUnit

object Notifier {
    const val EXTRA_SERVER = "server"
    const val CH_SERVER = "server"
    const val CH_PLAYERS = "players"
    const val CH_ADMIN = "admin"
    const val CH_SERVICE = "service"
    const val SERVICE_ID = 1
    private var nextId = 100

    fun createChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_SERVER, "サーバーが落ちた・起動した", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_PLAYERS, "プレイヤーが入った・出た", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_ADMIN, "確認・新しい端末", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(
            NotificationChannel(CH_SERVICE, "MCSM 接続中(常駐)", NotificationManager.IMPORTANCE_MIN).apply {
                description = "通知を受け取るために PC とつないでいる間に出ます。オフにしても通知は届きます。"
            },
        )
    }

    /** 設定どおりに、常駐(すぐ届く)・15分ごと・オフを切り替える。 */
    fun applyMode(c: Context) {
        val app = McsmApp.instance
        val pc = app.store.current
        val mode = if (pc == null || pc.token.isEmpty()) NotifyMode.OFF else app.store.notify.modeEnum
        val wm = WorkManager.getInstance(c)
        if (mode == NotifyMode.POLL) {
            wm.enqueueUniquePeriodicWork("poll", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<PollWorker>(15, TimeUnit.MINUTES).build())
        } else {
            wm.cancelUniqueWork("poll")
        }
        val svc = Intent(c, EventService::class.java)
        if (mode == NotifyMode.LIVE) {
            runCatching { ContextCompat.startForegroundService(c, svc) }
        } else {
            c.stopService(svc)
        }
    }

    fun openIntent(c: Context, server: String?): PendingIntent {
        val i = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (server != null) i.putExtra(EXTRA_SERVER, server)
        return PendingIntent.getActivity(c, server?.hashCode() ?: 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun post(c: Context, channel: String, title: String, text: String, server: String? = null) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val n = NotificationCompat.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openIntent(c, server))
            .build()
        NotificationManagerCompat.from(c).notify(nextId++, n)
    }

    // ---- お知らせ → 通知(常駐で受けたもの)----
    private val online = mutableMapOf<String, Set<String>>()

    fun handle(c: Context, e: JsonObject) {
        val st = McsmApp.instance.store.notify
        val server = e.s("server")
        when (e.s("type")) {
            "state" -> if (st.serverState) stateChanged(c, server, e.s("old"), e.s("new"))
            "players" -> {
                val now = e["online"].arr().mapNotNull { it.prim()?.content }.toSet()
                val before = online[server]
                online[server] = now
                if (before != null && st.players) playersChanged(c, server, before, now)
            }
            "web_pending" -> if (st.admin) {
                val p = e.o("pending")
                val what = if (p.s("kind") == "account") "新しいアカウント" else "新しい端末"
                post(c, CH_ADMIN, "$what: ${p.s("name")}", "確認コード ${p.s("code").chunked(3).joinToString(" ")} ・ ${p.s("label")}。PC の MCSM か、アプリの「API & Remote」で許可できます。")
            }
            "update" -> if (st.serverState) when (e.s("state")) {
                "available" -> post(c, CH_SERVER, "「$server」: 新しいバージョンがあります", "${e.s("latest")}(今は ${e.s("current")})。アプリのダッシュボードからアップデートできます。", server)
                "done" -> post(c, CH_SERVER, "「$server」を ${e.s("latest")} にアップデートしました", e.s("message").ifEmpty { "参加できます。" }, server)
                "failed" -> post(c, CH_SERVER, "「$server」をアップデートできませんでした", e.s("message"), server)
            }
            "ai_confirm" -> if (st.admin) post(c, CH_ADMIN, "AIの操作の確認(${e.s("client").ifEmpty { "AI" }})", "${e.s("title")}\n${e.s("text")}\nPC の MCSM で はい/いいえ を選んでください。")
        }
    }

    fun stateChanged(c: Context, server: String, old: String, new: String) {
        when {
            new == "CRASHED" -> post(c, CH_SERVER, "「$server」が落ちました", "サーバーが止まりました(クラッシュ)。開くとログを見られます。", server)
            new == "RUNNING" && old != "RUNNING" -> post(c, CH_SERVER, "「$server」が起動しました", "参加できます。", server)
        }
    }

    fun playersChanged(c: Context, server: String, before: Set<String>, now: Set<String>) {
        val joined = now - before
        val left = before - now
        if (joined.isNotEmpty()) post(c, CH_PLAYERS, "${joined.joinToString("、")} が入りました", "「$server」 ・ ${now.size}人", server)
        if (left.isNotEmpty()) post(c, CH_PLAYERS, "${left.joinToString("、")} が出ました", "「$server」 ・ ${now.size}人", server)
    }
}
