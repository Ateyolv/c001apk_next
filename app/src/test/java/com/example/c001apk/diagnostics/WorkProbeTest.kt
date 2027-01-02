package com.example.c001apk.diagnostics

import android.app.Application
import android.os.Looper
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class WorkProbeTest {
    @Test fun disabledProbePreservesReturnValueAndExceptions() {
        WorkProbe.stop()
        var ran = false
        val result = WorkProbe.measure("feed.list.bind") { ran = true; 7 }
        assertTrue(ran)
        assertEquals(7, result)
        try {
            WorkProbe.measure("feed.list.bind") { error("sentinel") }
            throw AssertionError("exception expected")
        } catch (e: IllegalStateException) {
            assertEquals("sentinel", e.message)
        }
    }

    @Test fun activeCountsOnlyStaticOperationsAndBoundsLabels() {
        assertEquals(Looper.getMainLooper(), Looper.myLooper())
        WorkProbe.start(android.os.SystemClock.elapsedRealtime())
        try {
            WorkProbe.page("TestActivity/TestFragment")
            repeat(6) { WorkProbe.record("feed.list.bind", 2_000_000L) }
            WorkProbe.record("private URL https://invalid", 0L)
            val report = WorkProbe.report()
            val operations = report.getJSONArray("operations")
            assertEquals(1, operations.length())
            val item = operations.getJSONObject(0)
            assertEquals("TestActivity/TestFragment/feed.list.bind", item.getString("group"))
            assertEquals(6, item.getInt("calls"))
            assertTrue(item.getDouble("totalMs") >= 6.0)
            assertTrue(item.getInt("over1ms") >= 6)
            assertEquals(1, report.getLong("omittedGroupsOrSlowEvents"))
            assertFalse(report.toString().contains("https://invalid"))
        } finally {
            WorkProbe.stop()
        }
        val after = WorkProbe.report()
        assertEquals(1, after.getJSONArray("operations").length())
        assertEquals(6, after.getJSONArray("operations").getJSONObject(0).getInt("calls"))
    }

    @Test fun nestedFeedBindStagesUseSeparateStaticGroups() {
        assertEquals(Looper.getMainLooper(), Looper.myLooper())
        WorkProbe.start(android.os.SystemClock.elapsedRealtime())
        try {
            WorkProbe.page("TestActivity/TestFragment")
            val result = WorkProbe.measure("feed.list.bind") {
                WorkProbe.measure("feed.row.holder") {
                    WorkProbe.measure("feed.row.holder.video") { Unit }
                    WorkProbe.measure("feed.row.holder.extra") { Unit }
                }
                WorkProbe.measure("feed.row.flush") { "bound" }
            }
            assertEquals("bound", result)

            val report = WorkProbe.report()
            val operations = report.getJSONArray("operations")
            val groups = (0 until operations.length()).associate { index ->
                val item = operations.getJSONObject(index)
                item.getString("group").substringAfterLast('/') to item.getInt("calls")
            }
            if (com.example.c001apk.BuildConfig.UI_DIAGNOSTICS) {
                assertEquals(
                    mapOf(
                        "feed.row.holder.video" to 1,
                        "feed.row.holder.extra" to 1,
                        "feed.row.holder" to 1,
                        "feed.row.flush" to 1,
                        "feed.list.bind" to 1
                    ),
                    groups
                )
                assertEquals(0L, report.getLong("omittedGroupsOrSlowEvents"))
            } else {
                // A non-diagnostic variant executes the same work without recording timings.
                assertTrue(groups.isEmpty())
            }
        } finally {
            WorkProbe.stop()
        }
    }

    @Test fun callbackAggregatesDoNotEvictParentSlowEvents() {
        WorkProbe.start(android.os.SystemClock.elapsedRealtime())
        try {
            WorkProbe.page("TestActivity")
            WorkProbe.record("feed.row.flush", 5_000_000L)
            repeat(150) {
                WorkProbe.record("feed.row.flush.grid", 2_000_000L, includeInTimeline = false)
            }

            val report = WorkProbe.report()
            val operations = report.getJSONArray("operations")
            assertEquals(2, operations.length())
            val grid = operations.getJSONObject(1)
            assertEquals("TestActivity/feed.row.flush.grid", grid.getString("group"))
            assertEquals(150, grid.getInt("calls"))
            assertEquals(150, grid.getInt("over1ms"))
            val slowEvents = report.getJSONArray("slowEvents")
            assertEquals(1, slowEvents.length())
            assertEquals("feed.row.flush", slowEvents.getJSONObject(0).getString("operation"))
            assertEquals(0L, report.getLong("omittedGroupsOrSlowEvents"))
        } finally {
            WorkProbe.stop()
        }
    }

    @Test fun callbackScopeEndsEvenIfFlushThrows() {
        WorkProbe.start(android.os.SystemClock.elapsedRealtime())
        try {
            WorkProbe.page("TestActivity")
            val failure = IllegalStateException("synthetic failure")
            val caught = runCatching {
                WorkProbe.measureFeedRowFlush { throw failure }
            }.exceptionOrNull()
            assertTrue(caught === failure)

            val result = WorkProbe.measureFeedRowAdapter("feed.row.flush.grid") { "bound" }
            assertEquals("bound", result)
            val operations = WorkProbe.report().getJSONArray("operations")
            if (com.example.c001apk.BuildConfig.UI_DIAGNOSTICS) {
                assertEquals(1, operations.length())
                assertEquals("TestActivity/feed.row.flush", operations.getJSONObject(0).getString("group"))
            } else {
                assertEquals(0, operations.length())
            }
        } finally {
            WorkProbe.stop()
        }
    }

    @Test fun exceptionTimingIsCountedWithoutChangingTheException() {
        WorkProbe.start(android.os.SystemClock.elapsedRealtime())
        WorkProbe.page("TestActivity")
        try {
            try {
                WorkProbe.measure("text.render") { throw UnsupportedOperationException("private input") }
                throw AssertionError("exception expected")
            } catch (e: UnsupportedOperationException) {
                assertEquals("private input", e.message)
            }
            val report = WorkProbe.report()
            if (com.example.c001apk.BuildConfig.UI_DIAGNOSTICS) {
                val item = report.getJSONArray("operations").getJSONObject(0)
                assertEquals("text.render", item.getString("group").substringAfterLast('/'))
                assertEquals(1, item.getInt("calls"))
            } else {
                assertEquals(0, report.getJSONArray("operations").length())
            }
            assertFalse(report.toString().contains("private input"))
        } finally { WorkProbe.stop() }
    }
}
