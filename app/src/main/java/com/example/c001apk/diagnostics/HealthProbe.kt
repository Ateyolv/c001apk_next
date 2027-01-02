package com.example.c001apk.diagnostics

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

/** Bounded, on-device resource and main-loop probe. No disk/network/context retention. */
internal class HealthProbe(
    private val startedAtMs: Long,
    private val handler: Handler,
    app: Application
) {
    private val application = app.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val mainThread = Looper.getMainLooper().thread
    private val generation = AtomicLong()
    private val points = ArrayDeque<Point>()
    private val stalls = ArrayDeque<Stall>()
    @Volatile private var enabled = false
    @Volatile private var stopped = false
    @Volatile private var page = "unknown"
    private var previousWall = 0L
    private var previousCpu = 0L
    private var lost = 0
    private var late = 0
    private var sampleCount = 0L
    private var cpuTotal = 0L
    private var javaPeak = 0L
    private var nativePeak = 0L
    private var backgroundSkips = 0L
    private var gcCountStart = runtimeStat(GC_COUNT)
    private var gcTimeStart = runtimeStat(GC_TIME)
    private var gcCountLast = gcCountStart
    private var gcTimeLast = gcTimeStart

    private data class Point(
        val at: Long, val page: String, val cpuPercent: Double,
        val cpuMs: Long, val javaBytes: Long, val nativeBytes: Long,
        val gcCount: Long, val gcTimeMs: Long
    )
    private data class Stall(val at: Long, val delayMs: Long, val page: String, val stack: List<String>)

    private fun at() = (SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(0L)
    private fun safePage(value: String) = if (PAGE.matches(value) && value.length <= 144) value else "unknown"

    private val sampleTask = object : Runnable {
        override fun run() {
            if (stopped || !enabled) return
            runCatching { sample() }.onFailure { lost++ }
            handler.postDelayed(this, SAMPLE_INTERVAL_MS)
        }
    }

    private val stallTask = object : Runnable {
        override fun run() {
            if (stopped || !enabled) return
            try {
                val token = generation.incrementAndGet()
                val start = SystemClock.elapsedRealtime()
                main.post {
                    val response = SystemClock.elapsedRealtime()
                    lastPongToken = token
                    lastPong = response
                    if (response - start >= STALL_THRESHOLD_MS) {
                        handler.post { recordStall(response - start, token) }
                    }
                }
                val watchdog = Runnable {
                    if (!stopped && enabled && lastPongToken < token) {
                        val delay = SystemClock.elapsedRealtime() - start
                        if (delay >= STALL_THRESHOLD_MS) recordStall(delay, token)
                    }
                }
                handler.postDelayed(watchdog, STALL_THRESHOLD_MS)
            } catch (_: Exception) { lost++ }
            handler.postDelayed(this, STALL_INTERVAL_MS)
        }
    }

    @Volatile private var lastPong = 0L
    @Volatile private var lastPongToken = 0L
    private var lastStallToken = 0L

    /** Main thread; safe to call repeatedly. Call only while the app is in foreground. */
    fun resume(page: String) {
        checkMain()
        if (stopped || enabled) {
            if (enabled) this.page = safePage(page)
            return
        }
        this.page = safePage(page)
        enabled = true
        val now = SystemClock.elapsedRealtime()
        previousWall = now
        previousCpu = Process.getElapsedCpuTime()
        handler.post(sampleTask)
        handler.post(stallTask)
    }

    /** Main thread; drops all pending heartbeats so a deliberate background period is not a hang. */
    fun pause() {
        checkMain()
        if (!enabled) return
        enabled = false
        handler.removeCallbacks(sampleTask)
        handler.removeCallbacks(stallTask)
        generation.incrementAndGet()
        backgroundSkips++
    }

    /** Main thread; idempotent. Must run before report(). */
    fun stop() {
        checkMain()
        if (stopped) return
        pause()
        stopped = true
        handler.removeCallbacks(sampleTask)
        handler.removeCallbacks(stallTask)
    }

    private fun checkMain() {
        check(Looper.myLooper() == Looper.getMainLooper()) { "HealthProbe lifecycle must run on main" }
    }

    private fun sample() {
        if (!enabled || stopped) return
        val wall = SystemClock.elapsedRealtime()
        val cpu = Process.getElapsedCpuTime()
        val wallDelta = (wall - previousWall).coerceAtLeast(1L)
        val cpuDelta = (cpu - previousCpu).coerceAtLeast(0L)
        previousWall = wall
        previousCpu = cpu
        val java = runCatching {
            (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()).coerceAtLeast(0L)
        }.getOrDefault(0L)
        val native = runCatching { Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L) }.getOrDefault(0L)
        val gcCount = runtimeStat(GC_COUNT).coerceAtLeast(gcCountLast)
        val gcTime = runtimeStat(GC_TIME).coerceAtLeast(gcTimeLast)
        if (gcCount >= 0) gcCountLast = gcCount
        if (gcTime >= 0) gcTimeLast = gcTime
        if (points.size >= MAX_POINTS) { points.removeFirst(); lost++ }
        val percent = cpuDelta * 100.0 / wallDelta
        points.addLast(Point(at(), page, percent, cpuDelta, java, native,
            (gcCount - gcCountStart).coerceAtLeast(0), (gcTime - gcTimeStart).coerceAtLeast(0)))
        sampleCount++
        cpuTotal += cpuDelta
        javaPeak = maxOf(javaPeak, java)
        nativePeak = maxOf(nativePeak, native)
    }

    private fun recordStall(delay: Long, token: Long) {
        if (!enabled || stopped || delay < STALL_THRESHOLD_MS || token <= lastStallToken) return
        lastStallToken = token
        if (stalls.size >= MAX_STALLS) { stalls.removeFirst(); lost++ }
        val safeStack = runCatching {
            mainThread.stackTrace.asSequence()
                .filter { it.className.startsWith("com.example.c001apk.") ||
                    it.className.startsWith("android.view.") ||
                    it.className == "android.view.Choreographer" }
                .take(MAX_STACK_FRAMES)
                .map { frame ->
                    val name = frame.className.take(112)
                    val method = frame.methodName.take(64).filter { it.isLetterOrDigit() || it in "_$" }
                    val line = frame.lineNumber.coerceAtLeast(-1)
                    "$name#$method:$line"
                }.toList()
        }.getOrDefault(emptyList())
        stalls.addLast(Stall(at(), delay.coerceAtMost(60_000L), page, safeStack))
        late++
    }

    /** Same worker Handler as FrameProbe; the upper layer invokes this after stop(). */
    fun report(): JSONObject {
        val pointsCopy = points.toList()
        val stallsCopy = stalls.toList()
        val cpuValues = pointsCopy.map { it.cpuPercent }.sorted()
        val gcCounts = pointsCopy.map { it.gcCount }
        val gcTimes = pointsCopy.map { it.gcTimeMs }
        val peakHeapJava = pointsCopy.maxOfOrNull { it.javaBytes } ?: javaPeak
        val peakHeapNative = pointsCopy.maxOfOrNull { it.nativeBytes } ?: nativePeak
        val memory = runCatching {
            val info = ActivityManager.MemoryInfo()
            (application.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.getMemoryInfo(info)
            JSONObject().put("availableBytes", info.availMem.coerceAtLeast(0L))
                .put("lowMemory", info.lowMemory)
        }.getOrElse { JSONObject().put("availableBytes", -1).put("lowMemory", false) }
        return JSONObject().apply {
            put("sampleIntervalMs", SAMPLE_INTERVAL_MS)
            put("mainLoopPingIntervalMs", STALL_INTERVAL_MS)
            put("stallThresholdMs", STALL_THRESHOLD_MS)
            put("samples", sampleCount)
            put("firstSampleAtMs", pointsCopy.firstOrNull()?.at ?: -1)
            put("lastSampleAtMs", pointsCopy.lastOrNull()?.at ?: -1)
            put("meanProcessCpuPercentOfOneCore", if (cpuValues.isEmpty()) 0.0 else cpuValues.average())
            put("p95ProcessCpuPercentOfOneCore", percentile(cpuValues, 0.95))
            put("processCpuMs", cpuTotal)
            put("javaHeapUsedBytesHighWater", peakHeapJava)
            put("nativeAllocatedBytesHighWater", peakHeapNative)
            put("gcCount", gcCounts.maxOrNull() ?: 0)
            put("gcTimeMs", gcTimes.maxOrNull() ?: 0)
            put("memory", memory)
            put("delayedPings", late)
            put("backgroundPauses", backgroundSkips)
            put("omittedSamplesAndStalls", lost)
            put("stalls", JSONArray().apply {
                stallsCopy.forEach { s -> put(JSONObject().put("atMs", s.at).put("delayMs", s.delayMs)
                    .put("page", s.page).put("frames", JSONArray(s.stack))) }
            })
            put("timeline", JSONArray().apply {
                pointsCopy.forEach { p -> put(JSONObject().put("atMs", p.at).put("page", p.page)
                    .put("processCpuPercentOfOneCore", p.cpuPercent).put("processCpuMs", p.cpuMs)
                    .put("javaAllocatedBytes", p.javaBytes).put("nativeAllocatedBytes", p.nativeBytes)
                    .put("gcCount", p.gcCount).put("gcTimeMs", p.gcTimeMs)) }
            })
        }
    }

    private fun percentile(values: List<Double>, q: Double): Double = if (values.isEmpty()) 0.0
        else values[(kotlin.math.ceil(values.size * q).toInt() - 1).coerceIn(0, values.lastIndex)]

    private fun runtimeStat(key: String): Long = runCatching {
        Debug.getRuntimeStats()[key]?.toLongOrNull() ?: -1L
    }.getOrDefault(-1L)

    private companion object {
        const val SAMPLE_INTERVAL_MS = 1000L
        const val STALL_INTERVAL_MS = 500L
        const val STALL_THRESHOLD_MS = 180L
        const val MAX_POINTS = 120
        const val MAX_STALLS = 100
        const val MAX_STACK_FRAMES = 24
        const val GC_COUNT = "art.gc.gc-count"
        const val GC_TIME = "art.gc.gc-time"
        val PAGE = Regex("[A-Za-z_][A-Za-z_0-9]{0,47}(/[A-Za-z_][A-Za-z_0-9]{0,47})*")
    }
}
