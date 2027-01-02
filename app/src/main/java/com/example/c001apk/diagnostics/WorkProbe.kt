package com.example.c001apk.diagnostics

import android.os.Looper
import android.os.SystemClock
import com.example.c001apk.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque

/** Static operation counters. Never receives or inspects user data or object identities. */
internal object WorkProbe {
    private const val MAX_KEYS = 64
    private const val MAX_SLOW = 128
    private const val SLOW_MS = 1.0
    private const val MAX_LABEL = 48
    @PublishedApi
    @Volatile internal var active = false
    @Volatile private var started = false
    @Volatile private var currentPage = "unknown"
    private var startedAt = 0L
    private val totals = linkedMapOf<String, Stats>()
    private val slow = ArrayDeque<Slow>()
    private var discarded = 0L
    private var wrongThread = 0L
    private var late = 0L

    private data class Stats(var calls: Long = 0, var totalNs: Long = 0, var maxNs: Long = 0,
                             var slow: Long = 0, val bins: LongArray = LongArray(32)) {
        fun add(ns: Long) {
            calls++
            totalNs += ns
            maxNs = maxOf(maxNs, ns)
            if (ns >= SLOW_MS * 1_000_000) slow++
            val bin = bucket(ns)
            bins[bin]++
        }
    }
    private data class Slow(val at: Long, val page: String, val op: String, val ms: Double)

    fun page(page: String?) {
        if (page == null) {
            active = false
            currentPage = "unknown"
            return
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            synchronized(this) { wrongThread++ }
            return
        }
        if (!started) return
        currentPage = if (page.isEmpty()) "unknown" else safeLabel(page)
        active = true
    }

    @Synchronized fun start(startedAtMs: Long) {
        totals.clear()
        slow.clear()
        discarded = 0
        wrongThread = 0
        late = 0
        started = true
        active = false
        startedAt = startedAtMs
        currentPage = "unknown"
    }

    @Synchronized fun stop() { active = false; started = false }

    // Only set and restored on the main thread, around a synchronous full-row flush.
    @PublishedApi
    internal var insideFeedRowFlush = false

    inline fun <T> measure(
        operation: String,
        includeInTimeline: Boolean = true,
        action: () -> T
    ): T {
        if (!BuildConfig.UI_DIAGNOSTICS || !active || Looper.myLooper() != Looper.getMainLooper()) return action()
        val t0 = SystemClock.elapsedRealtimeNanos()
        try { return action() }
        finally { record(operation, SystemClock.elapsedRealtimeNanos() - t0, includeInTimeline) }
    }

    inline fun <T> measureFeedRowFlush(action: () -> T): T {
        if (!BuildConfig.UI_DIAGNOSTICS || !active || Looper.myLooper() != Looper.getMainLooper()) return action()
        val previous = insideFeedRowFlush
        insideFeedRowFlush = true
        try { return measure("feed.row.flush", action = action) }
        finally { insideFeedRowFlush = previous }
    }

    inline fun <T> measureFeedRowAdapter(operation: String, action: () -> T): T {
        if (!BuildConfig.UI_DIAGNOSTICS || !insideFeedRowFlush) return action()
        // Keep nested callback aggregates without evicting existing slow events faster.
        return measure(operation, includeInTimeline = false, action = action)
    }

    @PublishedApi
    @Synchronized internal fun record(operation: String, ns: Long, includeInTimeline: Boolean = true) {
        if (!active) { late++; return }
        if (Looper.myLooper() != Looper.getMainLooper()) { wrongThread++; return }
        if (!OP.matches(operation) || operation.length > MAX_LABEL) { discarded++; return }
        val key = "$currentPage/$operation"
        var stats = totals[key]
        if (stats == null) {
            if (totals.size >= MAX_KEYS) {
                discarded++
                return
            }
            stats = Stats()
            totals[key] = stats
        }
        val duration = ns.coerceAtLeast(0L)
        stats.add(duration)
        if (includeInTimeline && duration >= SLOW_MS * 1_000_000) {
            if (slow.size >= MAX_SLOW) { slow.removeFirst(); discarded++ }
            slow.addLast(Slow((SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L),
                currentPage, operation, duration / 1e6))
        }
    }

    @Synchronized fun report(): JSONObject {
        val copy = totals.toList()
        val longEvents = slow.toList()
        return JSONObject().apply {
            put("thresholdMs", SLOW_MS)
            put("measurement", "elapsedRealtimeNanos; duration includes nested calls")
            put("timingThread", "main")
            put("operations", JSONArray().apply {
                copy.forEach { (key, s) ->
                    val sorted = s.bins
                    var remaining = kotlin.math.ceil(s.calls * 0.95).toLong()
                    var p95 = 0.0
                    for (i in sorted.indices) if (remaining > 0) {
                        remaining -= sorted[i]
                        p95 = upper(i)
                    }
                    put(JSONObject().put("group", key).put("calls", s.calls)
                        .put("totalMs", s.totalNs / 1e6).put("meanMs", if (s.calls == 0L) 0.0 else s.totalNs / 1e6 / s.calls)
                        .put("p95UpperMs", p95).put("maxMs", s.maxNs / 1e6).put("over1ms", s.slow))
                }
            })
            put("slowEvents", JSONArray().apply {
                longEvents.forEach { put(JSONObject().put("atMs", it.at).put("page", it.page)
                    .put("operation", it.op).put("durationMs", it.ms)) }
            })
            put("omittedGroupsOrSlowEvents", discarded)
            put("wrongThreadCalls", wrongThread)
            put("callsAfterStop", late)
        }
    }

    private fun safeLabel(raw: String): String = raw.take(144).map { c ->
        if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '_' || c == '/') c else '_'
    }.joinToString("")

    private fun bucket(ns: Long): Int {
        val ms = ns / 1_000_000.0
        if (ms <= 0.5) return 0
        return kotlin.math.ceil(kotlin.math.log2(ms / 0.5)).toInt().coerceIn(1, 31)
    }

    private fun upper(bucket: Int): Double = if (bucket == 0) 0.5 else 0.5 * Math.pow(2.0, bucket.toDouble())
    private val OP = Regex("[a-z][a-zA-Z0-9_.]{0,47}")
}
