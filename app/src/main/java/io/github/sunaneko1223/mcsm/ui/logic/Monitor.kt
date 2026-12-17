package io.github.sunaneko1223.mcsm.ui.logic

import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.prim
import kotlinx.serialization.json.JsonObject

/** グラフ 1 枚ぶん。series は (時刻, 値)。値が null の所は線をつながない。 */
class MonChart(
    val t0: Double, val t1: Double, val empty: String, val series: List<Pair<Double, Double?>>,
    val top: Double, val limit: Double?, val limitLabel: String, val color: Long, val fmt: (Double) -> String,
)

class MonView(val now: String, val sub: String, val chart: MonChart)

/** /metrics の答えから、今の値・説明・グラフを作る(Web 版 tab_live.js の monView と同じ言葉)。 */
object Monitor {
    val KINDS = listOf("メモリ", "CPU", "プレイヤー", "TPS")
    val RANGES = listOf("600" to "10分", "3600" to "1時間", "86400" to "24時間", "start" to "起動してから")
    private val WORDS = mapOf("600" to "この10分", "3600" to "この1時間", "86400" to "この24時間", "start" to "起動してから")
    private val COL = intArrayOf(2, 1, 3, 4)
    private val KEY = arrayOf("mem_mb", "cpu", "players", "tps")

    private fun r(v: Double) = Math.round(v).toString()
    private fun f1(v: Double) = String.format(java.util.Locale.ROOT, "%.1f", v)

    fun view(d: JsonObject, k: Int, range: String): MonView {
        val pts = d["points"].arr().map { p -> p.arr().map { it.prim()?.content?.toDoubleOrNull() } }
        var series = pts.mapNotNull { p -> p.getOrNull(0)?.let { it to p.getOrNull(COL[k]) } }
        val vals = series.mapNotNull { it.second }
        val sm = (d["summary"] as? JsonObject)?.get(KEY[k]) as? JsonObject
        val words = WORDS[range] ?: range
        var empty = if (range == "start" && !d.bool("running")) "サーバーが止まっています" else "まだ記録がありません"
        val t0 = d.dbl("t0") ?: 0.0
        val t1 = d.dbl("t1") ?: 0.0
        fun chart(top: Double, limit: Double?, label: String, color: Long, fmt: (Double) -> String) =
            MonChart(t0, t1, empty, series, top, limit, label, color, fmt)
        val now = sm?.dbl("now") ?: 0.0
        val avg = sm?.dbl("avg") ?: 0.0
        val max = sm?.dbl("max") ?: 0.0
        return when (k) {
            0 -> {
                val xmx = d.dbl("xmx_mb") ?: 0.0
                val need = maxOf(xmx, vals.maxOrNull() ?: 0.0) / 1024
                fun mb(v: Double) = Logic.memPair(Math.round(v).toDouble(), null)
                MonView(
                    if (sm != null) mb(now) else "—",
                    if (sm != null) "/ 最大 ${mb(xmx)} ・ 平均 ${mb(avg)} ・ いちばん多い ${mb(max)}($words)" else "",
                    chart(maxOf(4.0, 4 * Math.ceil(need / 4)) * 1024, xmx.takeIf { it != 0.0 }, "最大 ${Logic.memPair(xmx, null)}(-Xmx)", 0xFF34D399) { Logic.memPair(it, null) },
                )
            }
            1 -> MonView(
                if (sm != null) "${r(now)}%" else "—",
                if (sm != null) "PC全体に対して ・ 平均 ${r(avg)}% ・ いちばん高い ${r(max)}%($words)" else "",
                chart(100.0, null, "", 0xFFF59E0B) { "${r(it)}%" },
            )
            2 -> MonView(
                if (sm != null) "${r(now)}人" else "—",
                if (sm != null) "平均 ${f1(avg)}人 ・ いちばん多い ${r(max)}人($words)" else "",
                chart(4 * Math.ceil(maxOf(5.0, vals.maxOrNull() ?: 0.0) / 4), null, "", 0xFFA78BFA) { "${r(it)}人" },
            )
            else -> {
                if (!d.bool("tps_supported")) {
                    empty = "このサーバーでは TPS を取れません(プロキシ、1.20.2 以前の Vanilla・Fabric など)"
                    series = emptyList()
                }
                val has = sm != null && series.isNotEmpty()
                MonView(
                    if (has) f1(now) else "—",
                    if (has) "TPS ・ 平均 ${f1(avg)} ・ いちばん低い ${f1(sm?.dbl("min") ?: 0.0)}($words) ・ 20 が正常" else "",
                    chart(20.0, 20.0, "20(正常)", 0xFF60A5FA) { String.format(java.util.Locale.ROOT, "%.0f", it) },
                )
            }
        }
    }
}
