package com.example.c001apk.ui.feed

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.DrawableImageViewTarget
import com.example.c001apk.MyApplication
import com.example.c001apk.R
import com.example.c001apk.adapter.AppAdapter
import com.example.c001apk.adapter.ItemListener
import com.example.c001apk.adapter.avatarImage
import com.example.c001apk.adapter.setCover
import com.example.c001apk.adapter.setFavorite
import com.example.c001apk.adapter.setImage
import com.example.c001apk.adapter.setLike
import com.example.c001apk.logic.model.HomeFeedResponse
import com.google.android.material.color.MaterialColors
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class CardBindingReuseTest {
    private lateinit var parent: FrameLayout
    private val listener = object : ItemListener {}

    @Before fun setup() {
        val app = RuntimeEnvironment.getApplication()
        MyApplication.context = app
        parent = FrameLayout(ContextThemeWrapper(app, R.style.Theme_C001apk))
    }

    @Test fun sameTemplateReusesInfrastructureEvenWhenUrlsRepeatAndContentChanges() {
        for (template in listOf("iconMiniScrollCard", "imageTextScrollCard", "imageSquareScrollCard",
            "iconMiniLinkGridCard", "iconScrollCard", "listCard")) {
            val adapter = AppAdapter(listener)
            val first = cardFixture(1, template)
            val next = cardFixture(2, template)
            adapter.submitList(listOf(first, next))
            val holder = adapter.createViewHolder(parent, adapter.getItemViewType(0))
            holder.bind(first)
            val list = holder.itemView.findViewById<RecyclerView>(R.id.recyclerView)
            val inner = list.adapter as ListAdapter<*, *>
            val manager = list.layoutManager
            val decorations = list.itemDecorationCount
            holder.bind(next)
            assertSame(template, inner, list.adapter)
            assertSame(template, manager, list.layoutManager)
            assertEquals(template, decorations, list.itemDecorationCount)
            assertEquals("Child 2", (inner.currentList.single() as HomeFeedResponse.Entities).title)
            // A caller may replace, clear or reuse the mutable DTO list.
            next.entities!!.clear()
            assertEquals(1, inner.itemCount)
            holder.bind(next)
            assertEquals(0, inner.itemCount)
            holder.bind(first)
            assertEquals(1, inner.itemCount)
            assertSame(inner, list.adapter)
        }
    }

    @Test fun nestedChangesAreNotMaskedByAnUnchangedTimestampOrLikePayload() {
        val diff = com.example.c001apk.adapter.HomeFeedDiffCallback()
        val first = cardFixture(1, "imageTextScrollCard")
        val fresh = cardFixture(1, "imageTextScrollCard")
        assertTrue(diff.areContentsTheSame(first, fresh))
        fresh.entities = cardFixture(2).entities
        assertTrue(diff.areItemsTheSame(first, fresh))
        assertFalse(diff.areContentsTheSame(first, fresh))
        fresh.likenum = "12"
        assertNull(diff.getChangePayload(first, fresh))
    }

    @Test fun switchingFromHorizontalToGridRemovesOnlyHorizontalSpacing() {
        val adapter = AppAdapter(listener)
        val image = cardFixture(1, "imageScrollCard")
        val grid = cardFixture(2, "iconGridCard")
        adapter.submitList(listOf(image, grid))
        val holder = adapter.createViewHolder(parent, adapter.getItemViewType(0))
        val list = holder.itemView.findViewById<RecyclerView>(R.id.recyclerView)
        repeat(3) {
            holder.bind(image)
            assertEquals(1, list.itemDecorationCount)
            val inner = list.adapter
            holder.bind(grid)
            assertNotSame(inner, list.adapter)
            assertEquals(0, list.itemDecorationCount)
            assertEquals(4, (list.layoutManager as GridLayoutManager).spanCount)
        }
    }

    @Test fun actionIconsAreLocalToOneViewAndTrackChangesToSizeColorAndResource() {
        val first = TextView(parent.context)
        val second = TextView(parent.context)
        setLike(first, 0)
        val icon = first.compoundDrawables[0]!!
        setLike(second, 1)
        assertNotSame(icon, second.compoundDrawables[0])
        setLike(first, 1)
        assertSame(icon, first.compoundDrawables[0])
        assertEquals(MaterialColors.getColor(parent.context, androidx.appcompat.R.attr.colorPrimary, 0), first.currentTextColor)
        first.textSize = 24f
        setLike(first, 0)
        assertSame(icon, first.compoundDrawables[0])
        assertEquals(first.textSize.toInt(), icon.bounds.width())
        assertEquals(parent.context.getColor(android.R.color.darker_gray), first.currentTextColor)
        setFavorite(first, true)
        val star = first.compoundDrawables[0]
        assertNotSame(icon, star)
        setFavorite(first, false)
        assertSame(star, first.compoundDrawables[0])
    }

    @Test fun noImageClearsPendingLoadWithoutOverridingChatAvatarVisibility() {
        val view = ImageView(parent.context)
        val target = DrawableImageViewTarget(view)
        val manager = Glide.with(view)
        manager.pauseRequests()
        try {
            val url = "file:///local-test.jpg"
            setImage(view, url)
            assertNotNull(target.request)
            setImage(view, null)
            assertNull(target.request)
            assertEquals(View.GONE, view.visibility)
            setCover(view, url, null)
            assertNotNull(target.request)
            setCover(view, "", null)
            assertNull(target.request)
            view.visibility = View.INVISIBLE
            avatarImage(view, url)
            assertNotNull(target.request)
            avatarImage(view, null)
            assertEquals(View.INVISIBLE, view.visibility)
            assertNull(target.request)
            assertNull(view.drawable)
        } finally {
            manager.clear(view)
            manager.resumeRequests()
        }
    }
}
