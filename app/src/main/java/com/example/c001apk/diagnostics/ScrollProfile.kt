package com.example.c001apk.diagnostics

import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque

/** Bounded, content-free movement summary for a page/list pair. */
internal class ScrollProfile {
    private data class Session(
        val startedAtMs: Long,
        var state: Int,
        var stateStartedAtMs: Long,
        var dxPx: Long = 0L,
        var dyPx: Long = 0L,
        var callbacks: Long = 0L,
        var dragMs: Long = 0L,
        var settlingMs: Long = 0L,
        var dragDyPx: Long = 0L,
        var settlingDyPx: Long = 0L,
    )

    private data class Completed(
        val startedAtMs: Long,
        val durationMs: Long,
        val dxPx: Long,
        val dyPx: Long,
        val callbacks: Long,
        val dragMs: Long,
        val settlingMs: Long,
        val dragDyPx: Long,
        val settlingDyPx: Long,
    )

    private var active: Session? = null
    private val recent = ArrayDeque<Completed>()
    private var sessionCount = 0L
    private var activeMs = 0L
    private var totalDxPx = 0L
    private var totalDyPx = 0L
    private var totalCallbacks = 0L
    private var sessionDxPx = 0L
    private var sessionDyPx = 0L
    private var sessionCallbacks = 0L
    private var totalDragMs = 0L
    private var totalSettlingMs = 0L
    private var sessionDragDyPx = 0L
    private var sessionSettlingDyPx = 0L

    fun onStateChanged(newState: Int, atMs: Long) {
        val current = active
        if (current == null) {
            if (newState != RecyclerView.SCROLL_STATE_IDLE) {
                active = Session(atMs, newState, atMs)
            }
            return
        }
        if (newState == current.state) return
        addStateTime(current, current.state, atMs - current.stateStartedAtMs)
        if (newState == RecyclerView.SCROLL_STATE_IDLE) {
            complete(current, atMs)
            active = null
        } else {
            current.state = newState
            current.stateStartedAtMs = atMs
        }
    }

    fun onScrolled(dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        val absX = kotlin.math.abs(dx.toLong())
        val absY = kotlin.math.abs(dy.toLong())
        totalDxPx += absX
        totalDyPx += absY
        totalCallbacks++
        active?.apply {
            dxPx += absX
            dyPx += absY
            callbacks++
            when (state) {
                RecyclerView.SCROLL_STATE_DRAGGING -> dragDyPx += absY
                RecyclerView.SCROLL_STATE_SETTLING -> settlingDyPx += absY
            }
        }
    }

    /** Close an in-progress gesture when recording stops or its window is detached. */
    fun finish(atMs: Long) {
        val current = active ?: return
        addStateTime(current, current.state, atMs - current.stateStartedAtMs)
        complete(current, atMs)
        active = null
    }

    private fun addStateTime(session: Session, state: Int, elapsedMs: Long) {
        val safe = elapsedMs.coerceAtLeast(0L)
        when (state) {
            RecyclerView.SCROLL_STATE_DRAGGING -> session.dragMs += safe
            RecyclerView.SCROLL_STATE_SETTLING -> session.settlingMs += safe
        }
    }

    private fun complete(session: Session, endedAtMs: Long) {
        val duration = (endedAtMs - session.startedAtMs).coerceAtLeast(0L)
        sessionCount++
        activeMs += duration
        totalDragMs += session.dragMs
        totalSettlingMs += session.settlingMs
        sessionDxPx += session.dxPx
        sessionDyPx += session.dyPx
        sessionCallbacks += session.callbacks
        sessionDragDyPx += session.dragDyPx
        sessionSettlingDyPx += session.settlingDyPx
        if (recent.size >= MAX_RECENT_SESSIONS) recent.removeFirst()
        recent.addLast(
            Completed(
                session.startedAtMs,
                duration,
                session.dxPx,
                session.dyPx,
                session.callbacks,
                session.dragMs,
                session.settlingMs,
                session.dragDyPx,
                session.settlingDyPx,
            )
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("sessions", sessionCount)
        put("activeMs", activeMs)
        put("dxAbsPx", totalDxPx)
        put("dyAbsPx", totalDyPx)
        put("scrollCallbacks", totalCallbacks)
        put("sessionDxAbsPx", sessionDxPx)
        put("sessionDyAbsPx", sessionDyPx)
        put("sessionScrollCallbacks", sessionCallbacks)
        put("dragMs", totalDragMs)
        put("settlingMs", totalSettlingMs)
        put("dragDyAbsPx", sessionDragDyPx)
        put("settlingDyAbsPx", sessionSettlingDyPx)
        put("dragDyPxPerSecond", if (totalDragMs > 0L) sessionDragDyPx * 1000.0 / totalDragMs else 0.0)
        put("settlingDyPxPerSecond", if (totalSettlingMs > 0L) sessionSettlingDyPx * 1000.0 / totalSettlingMs else 0.0)
        put(
            "meanDyPxPerSecond",
            if (activeMs > 0L) sessionDyPx * 1000.0 / activeMs else 0.0
        )
        put("speedMeaning", "absolute vertical RecyclerView movement / active scrolling time; includes drag and fling")
        put("recentSessions", JSONArray().apply {
            recent.forEach { session ->
                put(JSONObject().apply {
                    put("startedAtMs", session.startedAtMs)
                    put("durationMs", session.durationMs)
                    put("dxAbsPx", session.dxPx)
                    put("dyAbsPx", session.dyPx)
                    put("scrollCallbacks", session.callbacks)
                    put("dragMs", session.dragMs)
                    put("settlingMs", session.settlingMs)
                    put("dragDyAbsPx", session.dragDyPx)
                    put("settlingDyAbsPx", session.settlingDyPx)
                    put("dragDyPxPerSecond", if (session.dragMs > 0L) session.dragDyPx * 1000.0 / session.dragMs else 0.0)
                    put("settlingDyPxPerSecond", if (session.settlingMs > 0L) session.settlingDyPx * 1000.0 / session.settlingMs else 0.0)
                    put(
                        "dyPxPerSecond",
                        if (session.durationMs > 0L)
                            session.dyPx * 1000.0 / session.durationMs else 0.0
                    )
                })
            }
        })
    }

    private companion object {
        const val MAX_RECENT_SESSIONS = 24
    }
}
