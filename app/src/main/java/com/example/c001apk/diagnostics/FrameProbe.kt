package com.example.c001apk.diagnostics

import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import kotlin.math.roundToLong

/** Window operations run on main; all metrics and export run on [handler]. */
internal class FrameProbe(private val startedAtMs: Long, private val handler: Handler) {
    @Volatile private var active: Listener? = null
    @Volatile private var unavailable: String? = null
    private var attachFailures = 0L
    private var detachFailures = 0L
    private var noHardwareWindows = 0L
    private var attachedWindows = 0L
    private val totals = FrameTotals()

    // A unique identity per registration, even when reattaching the same window. No strong
    // reference back to the Activity, or from a stale listener to the recording session.
    private class Listener(owner: FrameProbe, window: Window, initial: FrameContext) :
        Window.OnFrameMetricsAvailableListener {
        private val ownerRef = WeakReference(owner)
        val target = WeakReference(window)
        @Volatile var context = initial

        override fun onFrameMetricsAvailable(window: Window, metrics: FrameMetrics, dropCount: Int) {
            val owner = ownerRef.get() ?: return
            val label = context
            if (owner.active !== this || target.get() !== window) return
            owner.totals.read(metrics, label, dropCount, owner.startedAtMs)
        }
    }

    fun attach(window: Window, page: String, refreshHz: Float) {
        val current = active
        if (current != null && current.target.get() === window) {
            update(page, refreshHz, current.context.scrolling)
            return
        }
        detach()
        try {
            if (softwareOnly(window)) return
            val listener = Listener(this, window, FrameContext(page, refreshHz, false))
            active = listener
            window.addOnFrameMetricsAvailableListener(listener, handler)
            attachedWindows++
            unavailable = null
        } catch (_: Exception) {
            detach()
            attachFailures++
            unavailable = "帧监听挂载失败"
        }
    }

    fun update(page: String, refreshHz: Float, scrolling: Boolean) {
        val current = active ?: return
        val window = current.target.get() ?: return detach()
        try {
            if (softwareOnly(window)) return
            val old = current.context
            if (old.page != page || old.hz != refreshHz || old.scrolling != scrolling) {
                current.context = FrameContext(page, refreshHz, scrolling)
            }
        } catch (_: Exception) {
            detach()
            attachFailures++
            unavailable = "帧监听更新失败"
        }
    }

    private fun softwareOnly(window: Window): Boolean {
        // Before attachment isHardwareAccelerated is always false; check again on update.
        val decor = window.peekDecorView() ?: return false
        if (!decor.isAttachedToWindow || decor.isHardwareAccelerated) return false
        detach()
        noHardwareWindows++
        unavailable = "窗口未启用硬件加速"
        return true
    }

    fun detach() {
        val listener = active ?: return
        active = null
        try {
            listener.target.get()?.removeOnFrameMetricsAvailableListener(listener)
        } catch (_: Exception) {
            detachFailures++
            unavailable = "帧监听解除失败"
        }
    }

    fun summary(): String {
        val status = unavailable
        val text = totals.summary()
        return when {
            status != null -> "$text · $status"
            active == null -> "$text · 未连接窗口"
            else -> text
        }
    }

    /** Call on the frame handler after detach, not on the UI thread. */
    fun report(): JSONObject = totals.json().apply {
        put("attachedWindows", attachedWindows)
        put("attachFailures", attachFailures)
        put("detachFailures", detachFailures)
        put("noHardwareWindows", noHardwareWindows)
    }
}

private const val MS = 1_000_000L
private const val MAX_PAGES = 32
private const val MAX_SAMPLES = 128
private val STAGES = arrayOf("unknownDelay", "input", "animation", "layout", "draw", "sync", "command", "swap", "gpu")
private val METRICS = intArrayOf(
    FrameMetrics.UNKNOWN_DELAY_DURATION, FrameMetrics.INPUT_HANDLING_DURATION,
    FrameMetrics.ANIMATION_DURATION, FrameMetrics.LAYOUT_MEASURE_DURATION, FrameMetrics.DRAW_DURATION,
    FrameMetrics.SYNC_DURATION, FrameMetrics.COMMAND_ISSUE_DURATION, FrameMetrics.SWAP_BUFFERS_DURATION
)

/** No FrameMetrics (platform-owned and reused), Window, JSON or View is stored per frame. */
private class FrameTotals {
    private val all = Group()
    private val first = Group()
    private val moving = Group()
    private val still = Group()
    private val pages = linkedMapOf<String, Group>()
    private val stages = Array(STAGES.size) { DurationStats() }
    private val slowStages = Array(STAGES.size) { DurationStats() }
    private val scratch = LongArray(STAGES.size)
    private val timeline = Array(MAX_SAMPLES) { Sample() }
    private var dropped = 0L
    private var invalid = 0L
    private var timelineNext = 0
    private var timelineSize = 0

    // Publish just three scalars to the UI. Never lock while reading metrics or building JSON.
    private var count = 0L
    private var slow = 0L
    private var peak = 0L

    @Synchronized fun summary(): String = if (count == 0L) "暂无非首帧数据"
        else "$count 帧 · 慢帧 $slow · 峰值 ${(peak / 100_000L) / 10.0} ms"

    fun read(metrics: FrameMetrics, context: FrameContext, lost: Int, startedAtMs: Long) {
        dropped += lost.coerceAtLeast(0)
        val total: Long
        val firstDraw: Boolean
        val deadline: Long
        try {
            total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            firstDraw = metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L
            deadline = if (Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.DEADLINE) else -1L
            if (!firstDraw) {
                for (i in METRICS.indices) scratch[i] = metrics.getMetric(METRICS[i])
                scratch[STAGES.lastIndex] = if (Build.VERSION.SDK_INT >= 31)
                    metrics.getMetric(FrameMetrics.GPU_DURATION) else -1L
            }
        } catch (_: Exception) {
            invalid++
            return
        }
        if (total <= 0L) {
            invalid++
            return
        }
        val budget = if (deadline > 0) deadline else context.refreshNs
        if (firstDraw) {
            first.add(total, budget, deadline, context)
            return
        }
        all.add(total, budget, deadline, context)
        (if (context.scrolling) moving else still).add(total, budget, deadline, context)
        val key = if (pages.size < MAX_PAGES || pages.containsKey(context.page)) context.page else "(other)"
        pages.getOrPut(key) { Group() }.add(total, budget, deadline, context)
        for (i in scratch.indices) {
            val ns = scratch[i]
            if (ns < 0L) continue // Unsupported is not a zero-duration observation.
            stages[i].add(ns)
            if (total > budget) slowStages[i].add(ns)
        }
        if (total > budget) {
            val sample = timeline[timelineNext]
            sample.atMs = (SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(0L)
            sample.page = key
            sample.scrolling = context.scrolling
            sample.hz = context.hz
            sample.deadline = deadline
            sample.total = total
            sample.budget = budget
            scratch.copyInto(sample.phases)
            timelineNext = (timelineNext + 1) % MAX_SAMPLES
            if (timelineSize < MAX_SAMPLES) timelineSize++
        }
        synchronized(this) {
            count++
            if (total > budget) slow++
            peak = maxOf(peak, total)
        }
    }

    fun json(): JSONObject = all.json().apply {
        put("slowRule", "total > positive API31+ deadline, else total > refresh period (fallback 60 Hz)")
        put("firstDrawExcluded", true)
        put("percentiles", "nearest-rank upper bounds: 0.25ms to 100ms, 2ms to 1000ms, then max")
        put("droppedReports", dropped) // Lost listener reports, NOT a count of displayed/dropped frames.
        put("invalidReports", invalid)
        put("firstDraw", first.json())
        put("scrolling", moving.json())
        put("nonScrolling", still.json())
        put("byPage", JSONArray().apply {
            pages.forEach { (key, stats) -> put(stats.json().put("page", key)) }
        })
        put("stages", phasesJson(stages))
        put("slowStages", phasesJson(slowStages))
        put("timelineClock", "callback elapsedRealtime - session start (ms); latest $MAX_SAMPLES slow frames")
        put("slowTimeline", JSONArray().apply {
            for (i in 0 until timelineSize) {
                put(timeline[(timelineNext + MAX_SAMPLES - timelineSize + i) % MAX_SAMPLES].json())
            }
        })
    }

    private fun phasesJson(data: Array<DurationStats>) = JSONObject().apply {
        for (i in data.indices) if (data[i].size > 0) {
            put(STAGES[i], data[i].json().put("samples", data[i].size))
        }
    }

    private class Sample {
        var atMs = 0L
        var page = ""
        var scrolling = false
        var hz = 0f
        var total = 0L
        var deadline = 0L
        var budget = 0L
        val phases = LongArray(STAGES.size)

        fun json() = JSONObject().apply {
            put("atMs", atMs)
            put("page", page)
            put("scrolling", scrolling)
            put("refreshHz", hz.toDouble())
            put("totalMs", total / 1e6)
            put("budgetMs", budget / 1e6)
            if (deadline > 0) put("deadlineMs", deadline / 1e6)
            for (i in phases.indices) if (phases[i] >= 0) put("${STAGES[i]}Ms", phases[i] / 1e6)
        }
    }
}

private class Group {
    private val duration = DurationStats()
    private var pageScrolling: PageScrollStats? = null
    private var slow = 0L
    private var scrolling = 0L
    private var scrollingSlow = 0L
    private var overRefresh = 0L
    private var deadlines = 0L
    private var missed = 0L
    private var frozen = 0L
    private val distribution = LongArray(4)

    fun add(total: Long, budget: Long, deadline: Long, context: FrameContext) {
        duration.add(total)
        if (context.scrolling) {
            scrolling++
            val stats = pageScrolling ?: PageScrollStats().also { pageScrolling = it }
            stats.add(total, context.refreshNs, deadline)
        }
        if (total > context.refreshNs) overRefresh++
        if (deadline > 0L) deadlines++
        if (total > 700 * MS) frozen++
        if (total > budget) {
            slow++
            if (context.scrolling) scrollingSlow++
            if (deadline > 0L) missed++
            val index = when ((total - 1) / budget) {
                1L -> 0
                2L -> 1
                in 3L..5L -> 2
                else -> 3
            }
            distribution[index]++
        }
    }

    fun json() = duration.json().apply {
        put("frames", duration.size)
        put("slowFrames", slow)
        put("scrollingFrames", scrolling)
        put("scrollingSlowFrames", scrollingSlow)
        put("overRefreshBudgetFrames", overRefresh)
        put("deadlineFrames", deadlines)
        put("missedDeadlineFrames", missed)
        put("frozenFrames", frozen)
        put("slowByBudget", JSONObject().apply {
            put("(1,2]", distribution[0])
            put("(2,3]", distribution[1])
            put("(3,6]", distribution[2])
            put("(6,+inf)", distribution[3])
        })
        put("scrolling", pageScrolling?.json() ?: JSONObject().put("frames", 0))
    }
}

/** Per-page scrolling metrics; allocated only after this page first scrolls. */
internal class PageScrollStats {
    private val duration = DurationStats()
    private var overRefresh = 0L
    private var deadlines = 0L
    private var missed = 0L

    fun add(total: Long, refreshNs: Long, deadlineNs: Long) {
        duration.add(total)
        if (total > refreshNs) overRefresh++
        if (deadlineNs > 0L) {
            deadlines++
            if (total > deadlineNs) missed++
        }
    }

    fun json() = duration.json().apply {
        put("frames", duration.size)
        put("overRefreshBudgetFrames", overRefresh)
        put("deadlineFrames", deadlines)
        put("missedDeadlineFrames", missed)
    }
}

/** Fixed histogram: exact peak and nearest-rank upper bounds capped at the observed peak. */
private class DurationStats {
    private val bins = LongArray(852)
    var size = 0L
        private set
    private var sumNs = 0.0
    private var maximum = 0L

    fun add(ns: Long) {
        val bin = when {
            ns == 0L -> 0
            ns <= 100 * MS -> 1 + ((ns - 1) / 250_000L).toInt()
            ns <= 1000 * MS -> 401 + ((ns - 100 * MS - 1) / (2 * MS)).toInt()
            else -> bins.lastIndex
        }
        bins[bin]++
        size++
        sumNs += ns
        maximum = maxOf(maximum, ns)
    }

    private fun percentile(p: Int): Double {
        var rank = (size * p + 99) / 100
        for (i in bins.indices) {
            rank -= bins[i]
            if (rank <= 0) {
                val upper = when {
                    i <= 400 -> i * 250_000L
                    i < bins.lastIndex -> 100 * MS + (i - 400) * 2 * MS
                    else -> maximum
                }
                return minOf(upper, maximum) / 1e6
            }
        }
        return maximum / 1e6
    }

    fun json() = JSONObject().apply {
        if (size > 0) {
            put("meanMs", sumNs / size / 1e6)
            put("p50Ms", percentile(50))
            put("p95Ms", percentile(95))
            put("p99Ms", percentile(99))
            put("maxMs", maximum / 1e6)
        }
    }
}

// Upper layer supplies static Activity/Fragment class labels only, never arguments or view text.
private class FrameContext(label: String, rate: Float, val scrolling: Boolean) {
    val page = if (label.length in 1..144 && PAGE.matches(label)) label else "unknown"
    val hz = if (rate in 1f..1000f) rate else 60f
    val refreshNs = (1_000_000_000.0 / hz).roundToLong()

    companion object {
        private val PAGE = Regex("[A-Za-z_][A-Za-z_0-9]{0,47}(/[A-Za-z_][A-Za-z_0-9]{0,47})*")
    }
}
