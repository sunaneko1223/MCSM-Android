package io.github.sunaneko1223.mcsm.notify

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.R
import io.github.sunaneko1223.mcsm.data.Api
import io.github.sunaneko1223.mcsm.data.ApiException
import io.github.sunaneko1223.mcsm.data.JsonCodec
import io.github.sunaneko1223.mcsm.data.Pc
import io.github.sunaneko1223.mcsm.data.Store
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.toJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 常駐: PC とつなぎっぱなしにして、お知らせをすぐ通知にする。 */
class EventService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var key: List<String>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = NotificationCompat.Builder(this, Notifier.CH_SERVICE)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("MCSM 接続中")
            .setContentText("サーバーの状態を受け取っています")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setContentIntent(Notifier.openIntent(this, null))
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        // START_STICKY で裏から作り直されたとき、Android 12 以降は常駐を始められず落ちる。次に画面を開いたときに始め直す
        val started = runCatching { ServiceCompat.startForeground(this, Notifier.SERVICE_ID, n, type) }
        if (started.isFailure) {
            Log.w("EventService", "常駐を始められませんでした", started.exceptionOrNull())
            stopSelf()
            return START_NOT_STICKY
        }
        // つなぐ PC の顔ぶれが変わったときだけつなぎ直す(画面を開くたびに切ると、つなぎ直しの待ち時間が戻ってしまう)
        val k = Logic.notifyKey(McsmApp.instance.store.pcs)
        if (job?.isActive == true && k == key) return START_STICKY
        key = k
        job?.cancel()
        job = scope.launch { loop() }
        return START_STICKY
    }

    private suspend fun loop() {
        val store = McsmApp.instance.store
        val targets = Logic.notifyKey(store.pcs)
        if (targets.isEmpty()) { stopSelf(); return }
        // PC ごとにつなぐ。つなぎ直しの待ち方は PC ごとに別。job を止めれば全部止まる
        coroutineScope { targets.forEach { id -> launch { loopPc(store, id) } } }
        stopSelf()
    }

    private suspend fun loopPc(store: Store, pcId: String) {
        var wait = 2000L
        var stale: String? = null // 401 のときの鍵
        while (currentCoroutineContext().isActive) {
            val pc = store.pcs.firstOrNull { it.id == pcId && it.notify } ?: break
            // ログインし直すまで待つ。ほかの PC のループが動いていると、このループを抜けたら戻らないため抜けない
            if (Logic.waitForLogin(stale, pc.token)) { delay(60_000L); continue }
            stale = null
            val api = Api(pc) { store.mergeFromApi(it) }
            try {
                api.events().collect {
                    wait = 2000L
                    Notifier.handle(this, pc, it)
                }
            } catch (e: ApiException) {
                if (e.status == 401) { stale = pc.token; wait = 2000L; continue }
            } catch (_: Exception) {
            }
            delay(wait)
            wait = (wait * 2).coerceAtMost(60_000L)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

/** 15分ごと: サーバーの一覧を前回と比べて、変わったところを通知する(通知をオンにした PC ごと)。 */
class PollWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val store = McsmApp.instance.store
        var retry = false
        for (pc in Logic.notifyTargets(store.pcs).filter { it.token.isNotEmpty() }) {
            try {
                checkPc(store, pc)
            } catch (_: ApiException) {
            } catch (_: Exception) {
                retry = true
            }
        }
        return if (retry) Result.retry() else Result.success()
    }

    private suspend fun checkPc(store: Store, pc: Pc) {
        val api = Api(pc) { store.mergeFromApi(it) }
        val settings = store.notify
        val servers = api.get("/servers").arr().map { it.obj() }
        val now = servers.associate { s ->
            s.s("name") to mapOf("state" to s.s("state"), "online" to s["online"].arr().mapNotNull { it.prim()?.content })
        }
        val before = runCatching { JsonCodec.parseToJsonElement(store.snapshotOf(pc.id)).obj() }.getOrNull()
        if (before != null) {
            for ((name, cur) in now) {
                val b = before[name].obj()
                val oldState = b.s("state")
                val newState = cur["state"] as String
                if (settings.serverState && oldState.isNotEmpty() && oldState != newState) Notifier.stateChanged(applicationContext, name, oldState, newState, pc.id)
                @Suppress("UNCHECKED_CAST")
                val nowOnline = (cur["online"] as List<String>).toSet()
                val beforeOnline = b["online"].arr().mapNotNull { it.prim()?.content }.toSet()
                if (settings.players && b.isNotEmpty()) Notifier.playersChanged(applicationContext, name, beforeOnline, nowOnline, pc.id)
            }
            if (settings.admin && Logic.pendingNotifyAllowed(pc)) {
                val pend = runCatching { api.get("/web/overview").obj().a("pending").map { it.obj() } }.getOrDefault(emptyList())
                val known = before["_pending"].arr().mapNotNull { it.prim()?.content }.toSet()
                pend.filter { it.s("id") !in known }.forEach { p ->
                    Notifier.handle(applicationContext, pc, kotlinx.serialization.json.buildJsonObject {
                        put("type", kotlinx.serialization.json.JsonPrimitive("web_pending"))
                        put("pending", p)
                    })
                }
                store.setSnapshot(pc.id, toJson(now + ("_pending" to pend.map { it.s("id") })).toString())
                return
            }
        }
        store.setSnapshot(pc.id, toJson(now).toString())
    }
}

/** 電源を入れたとき・アプリを更新したとき: 通知の受け方を元に戻す。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Notifier.applyMode(context)
    }
}
