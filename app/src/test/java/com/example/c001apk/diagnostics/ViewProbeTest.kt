package com.example.c001apk.diagnostics

import android.app.Activity
import android.app.Application
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class ViewProbeTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun detailIsAValueCopyWithOnlyStructuralMetadata() {
        val root = FrameLayout(app)
        val label = TextView(app).apply {
            id = android.R.id.title
            text = "private-body"
            contentDescription = "private-description"
            tag = "private-tag"
            isClickable = true
            layout(3, 7, 103, 47)
        }
        root.addView(label)
        root.addView(EditText(app).apply {
            setText("private-input")
            hint = "private-hint"
        })
        root.addView(WebView(app).apply {
            addView(View(app).apply { id = android.R.id.button1 })
        })
        root.addView(ImageView(app).apply {
            id = View.generateViewId()
            tag = "https://private-url.invalid"
            setImageDrawable(object : ColorDrawable() {
                override fun getIntrinsicWidth() = 42
                override fun getIntrinsicHeight() = 84
            })
        })
        val copy = ViewProbe.capture(root, true, {})
        label.isClickable = false
        label.layout(0, 0, 0, 0)
        root.removeAllViews()
        val result = FutureTask { copy.toJson() }
        Thread(result).start()
        val json = result.get(5, TimeUnit.SECONDS)
        assertFalse(json.getBoolean("truncated"))
        assertFalse(json.toString().contains("private-"))
        assertFalse(json.toString().contains("button1"))
        assertEquals(5, json.getInt("nodeCount"))
        assertEquals(1, json.getInt("maxDepth"))
        val nodes = json.getJSONArray("nodes")
        assertEquals(-1, nodes.getJSONObject(0).getInt("parent"))
        val row = nodes.getJSONObject(1)
        assertEquals(0, row.getInt("parent"))
        assertEquals(1, row.getInt("depth"))
        assertEquals("title", row.getString("id"))
        assertEquals(TextView::class.java.name, row.getString("type"))
        assertEquals(3, row.getInt("left"))
        assertEquals(7, row.getInt("top"))
        assertEquals(100, row.getInt("width"))
        assertEquals(40, row.getInt("height"))
        assertTrue(row.getBoolean("clickable"))
        assertFalse(row.has("textLength"))
        for (i in 2..3) {
            assertTrue(nodes.getJSONObject(i).getBoolean("opaque"))
            assertFalse(nodes.getJSONObject(i).has("childCount"))
        }
        val image = nodes.getJSONObject(4)
        assertFalse(image.has("id"))
        assertEquals(42, image.getInt("intrinsicWidth"))
        assertEquals(84, image.getInt("intrinsicHeight"))
    }

    @Test fun wideAndDeepTreesHaveHardLimitsEvenWithAFrozenClock() {
        val wide = FrameLayout(app)
        repeat(350) { wide.addView(View(app)) }
        val detail = ViewProbe.capture(wide, true, {}).toJson()
        assertEquals(300, detail.getJSONArray("nodes").length())
        assertTrue(detail.getBoolean("truncated"))
        val deep = FrameLayout(app)
        var parent = deep
        repeat(60) {
            val next = FrameLayout(app)
            parent.addView(next)
            parent = next
        }
        val summary = ViewProbe.capture(deep, false, {}).toJson()
        assertEquals(40, summary.getInt("maxDepth"))
        assertTrue(summary.getBoolean("truncated"))
        assertFalse(summary.has("nodes"))
    }

    @Test fun onlyVisibleNestedListsAreReportedAndSummaryOmitsHolders() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            val root = FrameLayout(activity)
            fun list() = RecyclerView(activity).apply { layoutManager = LinearLayoutManager(activity) }
            val inner = list().apply { adapter = Rows(20, 24) { View(activity) } }
            val outer = list().apply { adapter = Rows(1, 160) { inner } }
            root.addView(outer)
            root.addView(list().apply { visibility = View.INVISIBLE })
            root.addView(FrameLayout(activity).apply {
                addView(list())
                alpha = 0f
            })
            activity.setContentView(root)
            val decor = activity.window.decorView
            val exact = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY)
            decor.measure(exact, exact)
            decor.layout(0, 0, 300, 300)
            val seen = mutableListOf<RecyclerView>()
            val detail = ViewProbe.capture(decor, true, { seen.add(it) }, budgetMs = 20).toJson()
            assertEquals(listOf(outer, inner), seen)
            val lists = detail.getJSONArray("recyclers")
            assertEquals(2, lists.length())
            val second = lists.getJSONObject(1)
            assertEquals(20, second.getInt("itemCount"))
            assertEquals(inner.childCount, second.getInt("childCount"))
            assertEquals(RecyclerView.SCROLL_STATE_IDLE, second.getInt("scrollState"))
            assertEquals(LinearLayoutManager::class.java.name, second.getString("layout"))
            assertEquals(Row::class.java.name, second.getJSONArray("holders").getString(0))
            assertTrue(second.getJSONArray("holders").length() <= 4)
            val node = detail.getJSONArray("nodes").getJSONObject(second.getInt("node"))
            assertEquals(RecyclerView::class.java.name, node.getString("type"))
            seen.clear()
            val summary = ViewProbe.capture(decor, false, { seen.add(it) }, budgetMs = 20).toJson()
            assertEquals(listOf(outer, inner), seen)
            assertFalse(summary.has("nodes"))
            assertFalse(summary.getJSONArray("recyclers").getJSONObject(1).has("holders"))
            val failed = ViewProbe.capture(root, true, { error("private-exception") }, budgetMs = 20).toJson()
            assertTrue(failed.getBoolean("truncated"))
            assertFalse(failed.toString().contains("private-exception"))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private class Row(view: View) : RecyclerView.ViewHolder(view)

    private class Rows(
        private val count: Int,
        private val height: Int,
        private val create: () -> View
    ) : RecyclerView.Adapter<Row>() {
        override fun getItemCount() = count
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Row(create().apply {
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, this@Rows.height)
        })
        override fun onBindViewHolder(holder: Row, position: Int) = Unit
    }
}
