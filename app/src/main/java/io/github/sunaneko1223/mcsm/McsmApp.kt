package io.github.sunaneko1223.mcsm

import android.app.Application
import io.github.sunaneko1223.mcsm.data.Api
import io.github.sunaneko1223.mcsm.data.ApiException
import io.github.sunaneko1223.mcsm.data.Pc
import io.github.sunaneko1223.mcsm.data.Store
import io.github.sunaneko1223.mcsm.notify.Notifier
import io.github.sunaneko1223.mcsm.ui.logic.JobsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

class McsmApp : Application() {
    lateinit var store: Store
    lateinit var session: Session

    override fun onCreate() {
        super.onCreate()
        instance = this
        store = Store(this)
        session = Session(store)
        Notifier.createChannels(this)
    }

    companion object {
        lateinit var instance: McsmApp
    }
}

/** 今つないでいる PC。画面はここから PC と話す。 */
class Session(val store: Store) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _pc = MutableStateFlow(store.current)
    val pc: StateFlow<Pc?> = _pc
    /** 作業の帯。送信はアプリと同じ寿命なので、画面(Activity)が作り直されても消えないようここに持つ。 */
    val jobs = JobsState(store.current?.id)
    var api: Api? = store.current?.let { make(it) }
        private set

    /** PC からのお知らせ(状態・ログ・プレイヤーなど)。画面が見る。 */
    private val _events = MutableSharedFlow<JsonObject>(extraBufferCapacity = 256)
    val events: SharedFlow<JsonObject> = _events
    val connected = MutableStateFlow(false)
    private var eventJob: Job? = null
    private var paused = false

    private fun make(pc: Pc) = Api(pc) { changed ->
        val old = store.pcs.firstOrNull { it.id == changed.id }
        val m = store.mergeFromApi(changed) ?: return@Api
        if (_pc.value?.id == m.id) _pc.value = m
        if (m.notify && m.token != old?.token) applyNotify() // ログインして鍵がそろったら通知を始める
    }

    /** 通知の受け方を PC の一覧に合わせ直す(PC の追加・削除・通知の切り替えのあとに呼ぶ)。 */
    fun applyNotify() = Notifier.applyMode(McsmApp.instance)

    /** PC ごとの通知のオン・オフ。 */
    fun setNotify(id: String, on: Boolean) {
        store.update(id) { it.copy(notify = on) }
        if (_pc.value?.id == id) _pc.value = store.pcs.firstOrNull { it.id == id }
        applyNotify()
    }

    fun select(pc: Pc) {
        val isNew = store.pcs.none { it.id == pc.id }
        val used = pc.copy(lastUsed = System.currentTimeMillis())
        store.upsert(used)
        store.currentId = used.id
        store.lastPcId = used.id
        jobs.switchPc(used.id) // 前の PC への送信をやめる(画面・通知のどこから替えても)
        _pc.value = used
        api = make(used)
        restartEvents()
        if (isNew) applyNotify()
    }

    fun forget(id: String) {
        store.remove(id)
        val next = store.current
        jobs.switchPc(next?.id)
        _pc.value = next
        api = next?.let { make(it) }
        restartEvents()
        applyNotify()
    }

    fun saveAccount(pcId: String, name: String, role: String, owner: Boolean) {
        val p = store.pcs.firstOrNull { it.id == pcId } ?: return
        val n = p.copy(account = name, role = role, owner = owner)
        store.upsert(n)
        if (_pc.value?.id == pcId) _pc.value = n
    }

    /** PC が教えてくれたアドレスを足す(今つながっているものは先頭のまま)。名前も PC のものに。 */
    fun addUrls(pcId: String, urls: List<String>, pcName: String) {
        val p = store.pcs.firstOrNull { it.id == pcId } ?: return
        // インターネット越しの http は覚えない(鍵を平文で送る先を増やさないように)
        val merged = (p.urls + urls.map { it.trimEnd('/') }.filter { io.github.sunaneko1223.mcsm.data.NetPolicy.isAllowedBase(it) }).distinct()
        val n = p.copy(urls = merged, name = pcName.ifBlank { p.name })
        if (n == p) return
        store.upsert(n)
        if (_pc.value?.id != pcId) return
        _pc.value = n
        api = make(n)
    }

    /** ログインしている間、PC からのお知らせを受け続ける(切れたらつなぎ直す)。 */
    fun restartEvents() {
        paused = false
        eventJob?.cancel()
        connected.value = false // 前の PC の「つながっている」を引き継がない
        val a = api ?: return
        eventJob = scope.launch {
            var wait = 1000L
            var down = false
            while (isActive) {
                try {
                    a.events().collect {
                        connected.value = true
                        if (down) { down = false; _events.emit(resyncEvent()) } // 切れていた間の変化を画面に読み直させる
                        wait = 1000L
                        if (it !== io.github.sunaneko1223.mcsm.data.OPEN_EVENT) _events.emit(it)
                    }
                } catch (e: ApiException) {
                    connected.value = false
                    if (e.status == 401) { _events.emit(authEvent()); return@launch } // AppRoot がログインの画面に回す
                } catch (_: Exception) {
                    connected.value = false
                }
                connected.value = false
                down = true
                delay(wait)
                wait = (wait * 2).coerceAtMost(30_000L)
            }
        }
    }

    private fun authEvent() = kotlinx.serialization.json.buildJsonObject { put("type", kotlinx.serialization.json.JsonPrimitive("auth")) }

    private fun resyncEvent() = kotlinx.serialization.json.buildJsonObject { put("type", kotlinx.serialization.json.JsonPrimitive("resync")) }

    fun stopEvents() {
        eventJob?.cancel()
        eventJob = null
        connected.value = false
    }

    /** 画面を閉じたら止める(電池と通信の節約)。 */
    fun pauseEvents() {
        if (eventJob?.isActive != true) return
        stopEvents()
        paused = true
    }

    /** 画面に戻ったらつなぎ直して、止めていた間の変化を画面に読み直させる。 */
    fun resumeEvents() {
        if (!paused) return
        paused = false
        restartEvents()
        scope.launch { _events.emit(resyncEvent()) }
    }
}
