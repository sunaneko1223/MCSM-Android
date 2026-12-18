package io.github.sunaneko1223.mcsm.ui.logic

import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.s
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject

/** state: running / done / failed / cancelled。local は、この端末から送っているもの。 */
data class JobItem(val id: String, val label: String, val percent: Int?, val state: String, val local: Boolean)

/** 作業の帯に出すもの。この端末の送信(local)と、PC の /jobs(remote)を 1 つにまとめる。pc は今つないでいる PC。 */
class JobsState(private var pc: String? = null) {
    private val _items = MutableStateFlow<List<JobItem>>(emptyList())
    val items: StateFlow<List<JobItem>> = _items
    private val cancels = HashMap<String, () -> Unit>()

    fun startLocal(id: String, label: String, cancel: () -> Unit) {
        synchronized(cancels) { cancels[id] = cancel }
        _items.update { it.filter { j -> j.id != id } + JobItem(id, label, null, "running", true) }
    }

    fun progress(id: String, done: Long, total: Long) = change(id) {
        it.copy(percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else null)
    }

    fun finish(id: String, ok: Boolean, message: String) {
        synchronized(cancels) { cancels.remove(id) }
        change(id) { it.copy(label = message, state = if (ok) "done" else "failed", percent = if (ok) 100 else it.percent) }
    }

    /** PC の /jobs。動いているものだけ残し、この端末の送信は消さない。forPc は聞いた PC(切り替えたあとに届いた前の PC の答えは捨てる)。 */
    fun mergeRemote(forPc: String?, jobs: List<JsonObject>) {
        if (forPc != pc) return
        val remote = jobs.filter { it.s("state") == "running" }.map {
            JobItem(it.s("id"), "${it.s("name")}: ${it.s("stage").ifEmpty { "作業中" }}", it.int("percent"), "running", false)
        }
        _items.update { cur -> cur.filter { it.local } + remote }
    }

    /** PC を替えるとき: 送信中のものをやめ、前の PC の作業は消す。同じ PC なら何もしない。 */
    fun switchPc(to: String?) {
        if (to == pc) return
        pc = to
        val running = _items.value.filter { it.local && it.state == "running" }
        _items.update { cur -> cur.filter { it.local } }
        for (j in running) cancel(j.id)
    }

    /** 「やめる」: 送信を止めて、帯にも「やめました」と出す。2 度押しても止めるのは 1 回。 */
    fun cancel(id: String) {
        val stop = synchronized(cancels) { cancels.remove(id) }
        _items.update { cur -> cur.map { if (it.id == id && it.state == "running") it.copy(state = "cancelled", label = "やめました", percent = null) else it } }
        stop?.invoke()
    }

    /** 終わったもの(完了・失敗・やめた)を帯から消す。 */
    fun dismissFinished() = _items.update { cur -> cur.filter { it.state == "running" } }

    /** 動いているものだけ変える(やめた・終わったものは最初の結果のまま)。 */
    private fun change(id: String, f: (JobItem) -> JobItem) =
        _items.update { cur -> cur.map { if (it.id == id && it.state == "running") f(it) else it } }
}
