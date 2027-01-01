package com.example.c001apk.view.ninegridimageview

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.DrawableImageViewTarget
import com.example.c001apk.MyApplication
import com.example.c001apk.R
import com.example.c001apk.util.dp
import com.example.c001apk.view.BadgedImageView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class NineGridImageViewTest {
    private fun grid(): NineGridImageView {
        val app = RuntimeEnvironment.getApplication()
        MyApplication.context = app
        return NineGridImageView(ContextThemeWrapper(app, R.style.Theme_C001apk))
    }

    private fun NineGridImageView.layoutAt(width: Int) {
        measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        layout(0, 0, width, measuredHeight)
    }

    @Test fun reusesCellsAndResetsSourceSpecificStateEvenIfTheCallerMutatesItsList() {
        val grid = grid()
        val urls = mutableListOf("file:///a@100x300.gif.s.jpg", "file:///b-uhdr@100x300.jpg.s.jpg")
        grid.setUrlList(urls)
        val first = grid.getChildAt(0) as BadgedImageView
        val second = grid.getChildAt(1) as BadgedImageView
        assertEquals("GIF", first.badgeText)
        assertEquals("HDR", second.badgeText)
        assertEquals(ImageView.ScaleType.CENTER_CROP, first.scaleType)

        grid.setUrlList(urls.toList())
        assertSame(first, grid.getImageViewAt(0))
        assertSame(second, grid.getImageViewAt(1))
        first.visibility = View.GONE
        first.setOnLongClickListener { true }
        urls[0] = "file:///c@300x100.jpg.s.jpg"
        urls.removeAt(1)
        grid.setUrlList(urls)
        assertSame(first, grid.getImageViewAt(0))
        assertNull(second.parent)
        assertEquals(View.VISIBLE, first.visibility)
        assertFalse(first.isLongClickable)
        assertNull(first.badgeText)
        assertEquals(ImageView.ScaleType.FIT_CENTER, first.scaleType)
        assertEquals(300, grid.imgWidth)
        assertEquals(100, grid.imgHeight)

        grid.setUrlList(listOf("file:///d@100x300.jpg.s.jpg"))
        assertEquals("长图", first.badgeText)
        grid.setUrlList(emptyList())
        grid.setUrlList(emptyList())
        grid.layoutAt(600)
        assertEquals(0, grid.childCount)
        assertEquals(0, grid.measuredHeight)
    }

    @Test fun requestsUseCurrentCellBoundsAndAreReleasedWhenCellsDisappear() {
        val grid = grid()
        val manager = Glide.with(grid)
        // Keep Glide's real target bookkeeping, but don't read files or wait for decoding.
        manager.pauseRequests()
        try {
            val urls = List(4) { "file:///photo$it@300x300.jpg.s.jpg" }
            grid.setUrlList(urls)
            val first = grid.getImageViewAt(0)!!
            val target = DrawableImageViewTarget(first)
            val removed = DrawableImageViewTarget(grid.getImageViewAt(3)!!)
            assertNull(target.request)
            grid.layoutAt(600)
            val request = target.request
            assertNotNull(request)
            assertNotNull(removed.request)
            val cell = (600 - 2 * 3.dp) / 3
            assertEquals(cell, first.width)
            assertEquals(cell + 3.dp, grid.getChildAt(3).left)
            assertEquals(cell + 3.dp, grid.getChildAt(3).top)

            grid.setUrlList(urls.toList())
            grid.layoutAt(600)
            assertSame(request, target.request)
            grid.setUrlList(urls.take(2))
            assertNull(removed.request)
            grid.layoutAt(600)
            assertEquals((600 - 3.dp) / 2, first.width)
            assertNotNull(target.request)
            assertNotSame(request, target.request)
            grid.setUrlList(emptyList())
            assertNull(target.request)
        } finally {
            grid.setUrlList(emptyList())
            manager.resumeRequests()
        }
    }
}
