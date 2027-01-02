package com.example.c001apk.diagnostics

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.RecyclerView
import com.example.c001apk.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.WeakHashMap

private const val MAX_SCROLL_PROFILES = 32

/** Process-local, opt-in recorder. Only the completed value-only report outlives a session. */
internal object UiDiagnostics {
    const val LIMIT_MS = 120_000L
    private var current: Recording? = null
    var report: String? = null
        private set
    var status = "尚未录制"
        private set
    var busy = false
        private set
    val recording get() = current != null
    fun summary(): String = current?.summary() ?: status

    fun start(app: Application, showMarker: Boolean): Boolean {
        if (!BuildConfig.UI_DIAGNOSTICS || current != null || busy || report != null) return false
        val session = Recording(app, showMarker)
        current = session
        session.start()
        return true
    }

    fun stop(reason: String = "manual") {
        val session = current ?: return
        current = null
        busy = true
        status = "正在整理报告…"
        session.finish(reason) { json, desc ->
            report = json
            status = desc
            busy = false
        }
    }

    fun clear() {
        if (!busy && current == null) {
            report = null
            status = "尚未录制"
        }
    }
}

internal fun isRecordable(activity: Activity): Boolean {
    val name = activity.javaClass.name
    if (activity is DiagnosticsActivity || activity.isFinishing || activity.isDestroyed ||
        activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) return false
    return !name.contains(".login.") && !name.contains(".account.") && !name.contains(".onboarding.") &&
        !name.contains(".settings.params.") && !name.endsWith("SzlmIdActivity") &&
        !name.endsWith("BugHandlerActivity") && !name.endsWith("WebViewActivity")
}

/** Static class names, never Fragment tags, Intent extras, content or route strings. */
private fun Any.label(): String = javaClass.simpleName.take(48).ifEmpty { "Anonymous" }

private class Recording(private val app: Application, private val showMarker: Boolean) :
    Application.ActivityLifecycleCallbacks {
    private val startMs = SystemClock.elapsedRealtime()
    private val wallStartMs = System.currentTimeMillis()
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("ui-diagnostics").apply { start() }
    private val worker = Handler(thread.looper)
    private val frames = FrameProbe(startMs, worker)
    private val health = HealthProbe(startMs, worker, app)
    private var activity: Activity? = null
    private var window: Window? = null
    private var page = ""
    private var refreshHz = 60f
    private var ended = false
    private var marker: TextView? = null
    private var foregroundMs = 0L
    private var entered = 0L
    private var lastSample = -2000L
    private var scrollActive = false
    private var scrollMoves = 0L
    private var distancePx = 0L
    private var ignoredSnapshots = 0
    private var ignoredEvents = 0
    private var markers = 0
    private val lists = WeakHashMap<RecyclerView, Boolean>()
    private data class ScrollProfileEntry(
        val page: String,
        val adapter: String,
        val listIndex: Int,
        val stats: ScrollProfile
    )
    private val scrollProfiles = linkedMapOf<String, ScrollProfileEntry>()
    private val listProfiles = WeakHashMap<RecyclerView, ScrollProfileEntry>()
    private var nextScrollListIndex = 1
    private data class Note(val at: Long, val page: String, val kind: String, val value: Int)
    private data class Shot(val at: Long, val page: String, val why: String, val data: ViewSnapshot)
    private val events = ArrayDeque<Note>()
    private val samples = ArrayDeque<Shot>()
    private val details = ArrayDeque<Shot>()
    private val marks = ArrayDeque<Shot>()
    private fun elapsed() = SystemClock.elapsedRealtime() - startMs
    private fun event(kind: String, value: Int = 0) {
        if (events.size >= 400) { events.removeFirst(); ignoredEvents++ }
        events.addLast(Note(elapsed(), page, kind, value))
    }

    private fun scrollProfileFor(list: RecyclerView): ScrollProfileEntry? {
        val pageName = page.ifEmpty { "unknown" }.take(144)
        val adapterName = list.adapter?.javaClass?.name?.take(160) ?: "no-adapter"
        val cached = listProfiles[list]
        if (cached != null && cached.page == pageName && cached.adapter == adapterName) return cached
        cached?.stats?.finish(elapsed())
        if (scrollProfiles.size >= MAX_SCROLL_PROFILES) return null
        val listIndex = nextScrollListIndex++
        val key = "$pageName#$listIndex"
        val entry = ScrollProfileEntry(pageName, adapterName, listIndex, ScrollProfile())
        scrollProfiles[key] = entry
        listProfiles[list] = entry
        return entry
    }

    private val scroll = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (!lists.containsKey(recyclerView)) return
            scrollProfileFor(recyclerView)?.stats?.onStateChanged(newState, elapsed())
            lists[recyclerView] = newState != RecyclerView.SCROLL_STATE_IDLE
            updateScroll()
            event("scrollState", newState)
        }
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            if (dx != 0 || dy != 0) {
                scrollMoves++
                distancePx += kotlin.math.abs(dx.toLong()) + kotlin.math.abs(dy.toLong())
                scrollProfileFor(recyclerView)?.stats?.onScrolled(dx, dy)
            }
        }
    }

    private fun updateScroll() {
        val next = lists.containsValue(true)
        if (next != scrollActive) {
            scrollActive = next
            frames.update(page, refreshHz, next)
        }
    }

    private fun observe(list: RecyclerView) {
        if (!lists.containsKey(list)) {
            if (lists.size >= 24) return
            list.addOnScrollListener(scroll)
        }
        lists[list] = list.scrollState != RecyclerView.SCROLL_STATE_IDLE
    }

    private fun snapshot(why: String) {
        val root = window?.peekDecorView() ?: return
        if (!root.isAttachedToWindow || !root.isLaidOut || root.width == 0) return
        val now = elapsed()
        val detailed = why != "periodic"
        val bucket = when (why) { "mark" -> marks; "page" -> details; else -> samples }
        val limit = when (why) { "mark" -> 6; "page" -> 10; else -> 60 }
        val it = lists.keys.iterator()
        while (it.hasNext()) {
            val list = it.next()
            if (!list.isAttachedToWindow || !list.isShown || list.rootView !== root) {
                list.removeOnScrollListener(scroll)
                it.remove()
            }
        }
        if (bucket.size >= limit) { bucket.removeFirst(); ignoredSnapshots++ }
        val data = ViewProbe.capture(root, detailed, ::observe)
        bucket.addLast(Shot(now, page, why, data))
        lastSample = now
        updateScroll()
    }

    private val fragments = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentResumed(fm: FragmentManager, f: Fragment) = refreshSoon()
        override fun onFragmentPaused(fm: FragmentManager, f: Fragment) = refreshSoon()
        override fun onFragmentViewDestroyed(fm: FragmentManager, f: Fragment) = refreshSoon()
    }
    private val tick = object : Runnable {
        override fun run() {
            if (ended || activity == null) return
            if (elapsed() >= UiDiagnostics.LIMIT_MS) { UiDiagnostics.stop("timeout"); return }
            runCatching { refresh() }.onFailure { event("probeUnavailable") }
            main.postDelayed(this, 1000)
        }
    }
    private fun refreshSoon() {
        main.removeCallbacks(tick)
        if (activity != null && !ended) main.post(tick)
    }
    private val capturePage = Runnable {
        if (window != null && !ended) runCatching { snapshot("page") }.onFailure { ignoredSnapshots++ }
    }
    private val timeout = Runnable { UiDiagnostics.stop("timeout") }
    private val background = Runnable { if (activity == null) UiDiagnostics.stop("background") }

    fun start() {
        WorkProbe.start(startMs)
        app.registerActivityLifecycleCallbacks(this)
        main.postDelayed(timeout, UiDiagnostics.LIMIT_MS)
    }

    fun summary() = "${elapsed() / 1000} 秒 · ${frames.summary()} · 标记 $markers 次"

    private fun refresh() {
        val host = activity ?: return
        if (!isRecordable(host)) { detachWindow(); return }
        var target = host.window
        var label = host.label()
        var fm = (host as? FragmentActivity)?.supportFragmentManager
        // Follow the visible resumed branch, giving a DialogFragment its own rendering window.
        for (level in 0 until 5) {
            val children = fm?.fragments ?: break
            val dialog = children.lastOrNull { it is DialogFragment && it.isResumed && it.dialog?.isShowing == true } as? DialogFragment
            val top = dialog ?: children.lastOrNull { it.isResumed && it.isVisible && !it.isHidden && it.view?.isShown == true } ?: break
            if (dialog != null) target = dialog.dialog?.window ?: target
            label += "/" + top.label()
            fm = top.childFragmentManager
        }
        val root = target.peekDecorView()
        if (target.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 || root == null) {
            detachWindow(); return
        }
        val next = label.take(144)
        val changed = window !== target || next != page
        if (window !== target) {
            detachWindow()
            window = target
            page = next
            entered = elapsed()
            refreshHz = root.display?.refreshRate ?: 60f
            frames.attach(target, page, refreshHz)
            if (showMarker && root is FrameLayout) addMarker(root)
        }
        if (changed) {
            page = next
            WorkProbe.page(page)
            health.resume(page)
            event("page")
            main.removeCallbacks(capturePage)
            main.postDelayed(capturePage, 350)
        }
        refreshHz = root.display?.refreshRate ?: 60f
        frames.update(page, refreshHz, scrollActive)
        if (!changed && elapsed() - lastSample >= 2000) snapshot("periodic")
    }

    private fun addMarker(root: FrameLayout) {
        val density = root.resources.displayMetrics.density
        fun px(value: Int) = (value * density).toInt()
        val badge = TextView(root.context).apply {
            text = "● 标记"
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            elevation = px(12).toFloat()
            background = GradientDrawable().apply {
                setColor(0xe3a52737.toInt()); cornerRadius = px(20).toFloat()
            }
            contentDescription = "正在录制界面性能，点按标记，长按停止"
            setOnClickListener {
                if (!ended && window?.peekDecorView() === root) {
                    markers++
                    event("mark", markers)
                    runCatching { snapshot("mark") }.onFailure { ignoredSnapshots++ }
                    Toast.makeText(app, "已标记 #$markers · ${frames.summary()}", Toast.LENGTH_SHORT).show()
                }
            }
            setOnLongClickListener {
                val host = activity
                UiDiagnostics.stop()
                host?.startActivity(Intent(host, DiagnosticsActivity::class.java))
                true
            }
        }
        root.addView(badge, FrameLayout.LayoutParams(px(66), px(38), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = px(6)
        })
        marker = badge
    }

    private fun detachWindow() {
        main.removeCallbacks(capturePage)
        if (window == null) return
        foregroundMs += elapsed() - entered
        event("leave")
        frames.detach()
        health.pause()
        WorkProbe.page(null)
        marker?.let { (it.parent as? ViewGroup)?.removeView(it) }
        marker = null
        val stoppedAt = elapsed()
        listProfiles.values.forEach { it.stats.finish(stoppedAt) }
        listProfiles.clear()
        lists.keys.forEach { it.removeOnScrollListener(scroll) }
        lists.clear()
        scrollActive = false
        window = null
        page = ""
    }

    override fun onActivityResumed(a: Activity) {
        main.removeCallbacks(background)
        if (a is DiagnosticsActivity) {
            if (a !== activity) unbind()
            return
        }
        if (a !== activity) unbind()
        if (!isRecordable(a)) { event("excluded"); return }
        activity = a
        (a as? FragmentActivity)?.supportFragmentManager?.registerFragmentLifecycleCallbacks(fragments, true)
        runCatching { refresh() }.onFailure { event("probeUnavailable") }
        refreshSoon()
    }

    private fun unbind() {
        main.removeCallbacks(tick)
        (activity as? FragmentActivity)?.supportFragmentManager?.unregisterFragmentLifecycleCallbacks(fragments)
        detachWindow()
        activity = null
    }

    override fun onActivityPaused(a: Activity) {
        if (a === activity) unbind()
        if (activity == null) main.postDelayed(background, 3000)
    }
    override fun onActivityDestroyed(a: Activity) { if (a === activity) unbind() }
    override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
    override fun onActivityStarted(a: Activity) = Unit
    override fun onActivityStopped(a: Activity) = Unit
    override fun onActivitySaveInstanceState(a: Activity, state: Bundle) = Unit

    fun finish(reason: String, done: (String?, String) -> Unit) {
        ended = true
        app.unregisterActivityLifecycleCallbacks(this)
        main.removeCallbacksAndMessages(null)
        unbind()
        val stoppedAt = elapsed()
        scrollProfiles.values.forEach { it.stats.finish(stoppedAt) }
        health.stop()
        WorkProbe.stop()
        val duration = elapsed()
        worker.post {
            try {
                val stats = frames.report()
                val json = JSONObject().apply {
                    put("schema", "c001apk.ui.v1")
                    put("version", BuildConfig.VERSION_NAME)
                    put("startedAtEpochMs", wallStartMs)
                    put("endedAtEpochMs", wallStartMs + duration)
                    put("api", Build.VERSION.SDK_INT)
                    put("densityDpi", app.resources.displayMetrics.densityDpi)
                    put("fontScale", app.resources.configuration.fontScale.toDouble())
                    put("durationMs", duration)
                    put("foregroundMs", foregroundMs)
                    put("end", reason)
                    put("markerButton", showMarker)
                    put("marks", markers)
                    put("frames", stats)
                    put("health", health.report())
                    put("work", WorkProbe.report())
                    put("scrollCallbacks", scrollMoves)
                    put("scrollAbsPx", distancePx)
                    put("scrollProfiles", JSONArray().apply {
                        scrollProfiles.values.forEach { profile ->
                            put(profile.stats.toJson()
                                .put("page", profile.page)
                                .put("adapter", profile.adapter)
                                .put("listIndex", profile.listIndex))
                        }
                    })
                    put("omittedEvents", ignoredEvents)
                    put("omittedSnapshots", ignoredSnapshots)
                    put("events", JSONArray().apply {
                        events.forEach { put(JSONObject().put("atMs", it.at).put("page", it.page)
                            .put("kind", it.kind).put("value", it.value)) }
                    })
                    put("snapshots", JSONArray().apply {
                        (samples + details + marks).sortedBy { it.at }.forEach {
                            put(it.data.toJson().put("atMs", it.at).put("page", it.page).put("reason", it.why))
                        }
                    })
                }.toString()
                val description = "前台 ${foregroundMs / 1000} 秒 · ${frames.summary()}\n" +
                    "P95 ${stats.optDouble("p95Ms", 0.0)} ms · 标记 $markers 次 · 结构快照 ${samples.size + details.size + marks.size} 次"
                main.post { done(json, description) }
            } catch (_: Exception) {
                main.post { done(null, "报告生成失败，请缩短录制后重试") }
            } finally {
                thread.quitSafely()
            }
        }
    }
}
