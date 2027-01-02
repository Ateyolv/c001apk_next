package com.example.c001apk.ui.feed

import android.app.Application
import android.os.Looper
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.widget.FrameLayout
import com.example.c001apk.BuildConfig
import com.example.c001apk.MyApplication
import com.example.c001apk.R
import com.example.c001apk.adapter.AppAdapter
import com.example.c001apk.adapter.ItemListener
import com.example.c001apk.diagnostics.WorkProbe
import com.example.c001apk.logic.model.HomeFeedResponse
import com.example.c001apk.logic.network.LenientGson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class FeedRowBindingProbeTest {
    private lateinit var parent: FrameLayout
    private val listener = object : ItemListener {}

    @Before fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        MyApplication.context = app
        parent = FrameLayout(ContextThemeWrapper(app, R.style.Theme_C001apk))
    }

    @Test fun fullRowBindRecordsStaticStagesAndBindsBodySynchronously() {
        val body = "Synthetic feed body that must never be written to diagnostics"
        val adapter = AppAdapter(listener)
        adapter.submitList(listOf(feed(101, body)))
        val holder = adapter.createViewHolder(parent, adapter.getItemViewType(0)) as AppAdapter.FeedViewHolder

        assertSame(Looper.getMainLooper(), Looper.myLooper())
        WorkProbe.start(SystemClock.elapsedRealtime())
        try {
            WorkProbe.page("MainActivity/HomeFragment/HomeFeedFragment")
            adapter.onBindViewHolder(holder, 0)

            assertEquals(body, holder.binding.message.text.toString())
            val report = WorkProbe.report()
            assertFalse(report.toString().contains(body))
            if (BuildConfig.UI_DIAGNOSTICS) {
                assertEquals(1, calls(report, "feed.list.bind"))
                assertEquals(1, calls(report, "feed.row.holder"))
                assertEquals(1, calls(report, "feed.row.holder.video"))
                assertEquals(1, calls(report, "feed.row.holder.extra"))
                assertEquals(1, calls(report, "feed.row.flush"))
            } else {
                // The ordinary release test variant disables timing in WorkProbe; the
                // same real holder bind still verifies synchronous DataBinding behavior.
                assertEquals(0, calls(report, "feed.list.bind"))
                assertEquals(0, calls(report, "feed.row.holder"))
                assertEquals(0, calls(report, "feed.row.holder.video"))
                assertEquals(0, calls(report, "feed.row.holder.extra"))
                assertEquals(0, calls(report, "feed.row.flush"))
            }
        } finally {
            WorkProbe.stop()
        }
    }

    @Test fun nonEmptyLikePayloadDoesNotRecordFullRowStages() {
        val body = "Synthetic payload body that must never enter the probe report"
        val adapter = AppAdapter(listener)
        adapter.submitList(listOf(feed(202, body)))
        val holder = adapter.createViewHolder(parent, adapter.getItemViewType(0)) as AppAdapter.FeedViewHolder
        adapter.onBindViewHolder(holder, 0)
        assertEquals(body, holder.binding.message.text.toString())

        assertSame(Looper.getMainLooper(), Looper.myLooper())
        WorkProbe.start(SystemClock.elapsedRealtime())
        try {
            WorkProbe.page("MainActivity/HomeFragment/HomeFeedFragment")
            adapter.onBindViewHolder(holder, 0, mutableListOf<Any>(true))

            val report = WorkProbe.report()
            assertFalse(report.toString().contains(body))
            if (BuildConfig.UI_DIAGNOSTICS) {
                assertEquals(1, calls(report, "feed.list.payload"))
            } else {
                assertEquals(0, calls(report, "feed.list.payload"))
            }
            assertEquals(0, calls(report, "feed.list.bind"))
            assertEquals(0, calls(report, "feed.row.holder"))
            assertEquals(0, calls(report, "feed.row.holder.video"))
            assertEquals(0, calls(report, "feed.row.holder.extra"))
            assertEquals(0, calls(report, "feed.row.flush"))
        } finally {
            WorkProbe.stop()
        }
    }

    private fun calls(report: org.json.JSONObject, operation: String): Int {
        val operations = report.getJSONArray("operations")
        for (index in 0 until operations.length()) {
            val item = operations.getJSONObject(index)
            if (item.getString("group").substringAfterLast('/') == operation) {
                return item.getInt("calls")
            }
        }
        return 0
    }

    private fun feed(id: Int, body: String): HomeFeedResponse.Data = LenientGson.gson.fromJson(
        """{"id":"$id","entityType":"feed","entityId":"$id","dateline":1700000000,"message":${LenientGson.gson.toJson(body)}}""",
        HomeFeedResponse.Data::class.java
    )
}
