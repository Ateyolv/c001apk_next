package com.example.c001apk.diagnostics

import android.app.Application
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class ScrollProfileTest {
    @Test fun reportsDragAndSettlingDistanceSeparately() {
        val profile = ScrollProfile()
        profile.onStateChanged(RecyclerView.SCROLL_STATE_DRAGGING, 100L)
        profile.onScrolled(0, 10)
        profile.onStateChanged(RecyclerView.SCROLL_STATE_SETTLING, 200L)
        profile.onScrolled(0, -90)
        profile.onStateChanged(RecyclerView.SCROLL_STATE_IDLE, 500L)

        val json = profile.toJson()
        assertEquals(1L, json.getLong("sessions"))
        assertEquals(400L, json.getLong("activeMs"))
        assertEquals(100L, json.getLong("dyAbsPx"))
        assertEquals(100L, json.getLong("dragMs"))
        assertEquals(300L, json.getLong("settlingMs"))
        assertEquals(10L, json.getLong("dragDyAbsPx"))
        assertEquals(90L, json.getLong("settlingDyAbsPx"))
        assertEquals(100.0, json.getDouble("dragDyPxPerSecond"), 0.001)
        assertEquals(300.0, json.getDouble("settlingDyPxPerSecond"), 0.001)
        assertEquals(250.0, json.getDouble("meanDyPxPerSecond"), 0.001)
        val session = json.getJSONArray("recentSessions").getJSONObject(0)
        assertEquals(2L, session.getLong("scrollCallbacks"))
        assertEquals(10L, session.getLong("dragDyAbsPx"))
        assertEquals(90L, session.getLong("settlingDyAbsPx"))
        assertEquals(100.0, session.getDouble("dragDyPxPerSecond"), 0.001)
        assertEquals(300.0, session.getDouble("settlingDyPxPerSecond"), 0.001)
        assertEquals(250.0, session.getDouble("dyPxPerSecond"), 0.001)
    }

    @Test fun finishClosesAnActiveSessionAndCapsRecentHistory() {
        val profile = ScrollProfile()
        profile.onScrolled(0, 10) // Programmatic movement is not part of a user scroll session.
        repeat(30) { index ->
            val start = index * 10L
            profile.onStateChanged(RecyclerView.SCROLL_STATE_DRAGGING, start)
            profile.onScrolled(0, 1)
            profile.onStateChanged(RecyclerView.SCROLL_STATE_IDLE, start + 5L)
        }
        profile.onStateChanged(RecyclerView.SCROLL_STATE_SETTLING, 400L)
        profile.onScrolled(0, 20)
        profile.finish(450L)

        val json = profile.toJson()
        assertEquals(31L, json.getLong("sessions"))
        assertEquals(60L, json.getLong("dyAbsPx"))
        assertEquals(50L, json.getLong("sessionDyAbsPx"))
        assertEquals(250.0, json.getDouble("meanDyPxPerSecond"), 0.001)
        assertEquals(24, json.getJSONArray("recentSessions").length())
        assertEquals(50L, json.getJSONArray("recentSessions").getJSONObject(23).getLong("durationMs"))
    }
}
