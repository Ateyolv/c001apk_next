package com.example.c001apk.view

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.children
import androidx.media3.ui.PlayerView
import com.example.c001apk.MyApplication
import com.example.c001apk.R
import com.example.c001apk.adapter.setRows
import com.example.c001apk.logic.model.HomeFeedResponse.RelationRows
import com.example.c001apk.util.FeedExtra
import com.example.c001apk.util.FeedVideo
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class FeedSlotReuseTest {
    private lateinit var context: ContextThemeWrapper

    @Before fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        MyApplication.context = app
        context = ContextThemeWrapper(app, R.style.Theme_C001apk)
    }

    @Test fun posterDoesNotInflatePlayerOrDuplicateControls() {
        val view = FeedVideoView(context)
        view.bind(null as FeedVideo?)
        assertEquals(0, view.childCount)
        val video = FeedVideo("https://example.org/video.mp4", "", "0:30", "test")
        view.bind(video)
        assertTrue(view.isClickable)
        assertTrue(view.childCount > 0)
        assertFalse(view.children.any { it is PlayerView })
        val controls = view.children.toList()
        view.bind(null as FeedVideo?)
        assertEquals(View.GONE, view.visibility)
        view.bind(video.copy(url = "", duration = "0:45"))
        assertFalse(view.isClickable)
        assertEquals(controls, view.children.toList())
        assertEquals("0:45", view.children.filterIsInstance<TextView>().single().text.toString())
    }

    @Test fun extraBlocksCreatedOnDemandAndReusedInVisualOrder() {
        val view = FeedExtraView(context)
        view.bind(null as FeedExtra?)
        assertEquals(0, view.childCount)
        val goods = FeedExtra.Goods("first", "/goods/1", "")
        val rating = FeedExtra.Rating("4", "8", listOf(FeedExtra.Rating.Dim("续航", 7)))
        val sale = FeedExtra.Ershou("Phone", "50", "", "", "", "", "/sale", "")
        view.bind(FeedExtra(goods = goods))
        assertEquals(1, view.childCount)
        val goodsBlock = view.getChildAt(0)
        view.bind(FeedExtra(rating = rating, ershou = sale, goods = goods))
        assertSame(goodsBlock, view.getChildAt(2))
        val chips = (view.getChildAt(0) as LinearLayout).getChildAt(1) as LinearLayout
        val chip = chips.getChildAt(0)
        view.bind(FeedExtra(rating = rating.copy(items = listOf(FeedExtra.Rating.Dim("显示", 9)))))
        assertSame(chip, chips.getChildAt(0))
        assertEquals("显示 9", (chip as TextView).text.toString())
        assertEquals(listOf(View.VISIBLE, View.GONE, View.GONE), view.children.map { it.visibility }.toList())
        var opened = ""
        view.onOpen = { url, _ -> opened = url }
        view.bind(FeedExtra(goods = goods.copy(url = "/goods/2")))
        goodsBlock.performClick()
        assertEquals("/goods/2", opened)
        view.bind(null as FeedExtra?)
        assertEquals(View.GONE, view.visibility)
    }

    @Test fun relationChipsRebindAndShrinkWithoutInflatingTheSharedPrefix() {
        val row = LinearLayout(context)
        val a = RelationRows("1", null, "one", "/t/1", "topic")
        val b = RelationRows("2", null, "two", "/t/2", "topic")
        setRows(row, null, arrayListOf(a, b), false)
        val first = row.getChildAt(0)
        setRows(row, null, arrayListOf(b), false)
        assertEquals(1, row.childCount)
        assertSame(first, row.getChildAt(0))
        assertEquals("two", first.findViewById<TextView>(R.id.title).text.toString())
        setRows(row, null, null, false)
        assertEquals(0, row.childCount)
    }
}
