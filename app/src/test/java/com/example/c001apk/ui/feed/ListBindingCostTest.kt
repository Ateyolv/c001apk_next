package com.example.c001apk.ui.feed

import android.app.Application
import android.graphics.drawable.Drawable
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.c001apk.MyApplication
import com.example.c001apk.R
import com.example.c001apk.adapter.AppAdapter
import com.example.c001apk.adapter.ItemListener
import com.example.c001apk.adapter.setLike
import com.example.c001apk.databinding.ItemHomeFeedBinding
import com.example.c001apk.logic.model.HomeFeedResponse
import com.example.c001apk.logic.model.TotalReplyResponse
import com.example.c001apk.logic.network.LenientGson
import com.example.c001apk.ui.feed.reply.reply2reply.Reply2ReplyTotalAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.IdentityHashMap

// Also run unchanged on the preceding performance build. Count real instances, not CPU time or FPS.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class ListBindingCostTest {
    private lateinit var parent: FrameLayout
    private val listener = object : ItemListener {}

    @Before fun setup() {
        val app = RuntimeEnvironment.getApplication()
        MyApplication.context = app
        parent = FrameLayout(ContextThemeWrapper(app, R.style.Theme_C001apk))
    }

    @Test fun replyWindow() {
        // Fixed eight-row window: recycle the outgoing row before asking for the next one.
        val adapter = Reply2ReplyTotalAdapter(listener)
        adapter.submitList(List(100) { replyFixture(it) })
        val pool = RecyclerView.RecycledViewPool()
        val window = ArrayDeque<Reply2ReplyTotalAdapter.ReplyViewHolder>()
        var created = 0
        for (i in 0 until adapter.itemCount) {
            if (window.size == 8) pool.putRecycledView(window.removeFirst())
            val type = adapter.getItemViewType(i)
            val holder = pool.getRecycledView(type) as? Reply2ReplyTotalAdapter.ReplyViewHolder
                ?: adapter.createViewHolder(parent, type).also { created++ }
            adapter.bindViewHolder(holder, i)
            assertEquals("Body $i", holder.binding.message.text.toString())
            window.addLast(holder)
        }
        println("List cost: rows=${adapter.itemCount} window=8 createdHolders=$created")
    }

    @Test fun freshComment() {
        val holder = FeedReplyAdapter(listener).createViewHolder(parent, 0)
        val preview = holder.itemView.findViewById<View>(R.id.replyLayout)
        fun views(v: View?): Int = when (v) {
            null -> 0
            is ViewGroup -> 1 + (0 until v.childCount).sumOf { views(v.getChildAt(it)) }
            else -> 1
        }
        println("List cost: freshCommentPreviewViews=${views(preview)}")
    }

    @Test fun miniCardRebinds() {
        val adapter = AppAdapter(listener)
        adapter.submitList(List(20) { cardFixture(it) })
        val holder = adapter.createViewHolder(parent, adapter.getItemViewType(0)) as AppAdapter.IconMiniScrollCardViewHolder
        val adapters = IdentityHashMap<RecyclerView.Adapter<*>, Unit>()
        val managers = IdentityHashMap<RecyclerView.LayoutManager, Unit>()
        repeat(adapter.itemCount) { index ->
            adapter.onBindViewHolder(holder, index)
            val list = holder.binding.recyclerView
            adapters[requireNotNull(list.adapter)] = Unit
            managers[requireNotNull(list.layoutManager)] = Unit
            assertEquals(1, list.adapter!!.itemCount)
        }
        println("List cost: miniCardBinds=20 adapters=${adapters.size} managers=${managers.size}")
    }

    @Test fun feedRowUsesCardAsRoot() {
        val binding = ItemHomeFeedBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        assertSame(binding.root, binding.blurContainer)
    }

    @Test fun feedMoreButtonTracksReusedBody() {
        fun feed(id: Int, lines: Int): HomeFeedResponse.Data = LenientGson.gson.fromJson(
            """{"id":"$id","entityType":"feed","entityId":"$id","dateline":1700000000,"message":${LenientGson.gson.toJson((1..lines).joinToString("\n") { "Line $it" })}}""",
            HomeFeedResponse.Data::class.java
        )
        val adapter = AppAdapter(listener)
        adapter.submitList(listOf(feed(1, 5), feed(2, 6), feed(3, 7), feed(4, 5), feed(5, 0)))
        val holder = adapter.createViewHolder(parent, adapter.getItemViewType(0)) as AppAdapter.FeedViewHolder
        fun layoutBody() {
            val body = holder.binding.message
            body.measure(
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            body.layout(0, 0, body.measuredWidth, body.measuredHeight)
            body.viewTreeObserver.dispatchOnPreDraw()
        }
        for (i in 0..3) {
            adapter.onBindViewHolder(holder, i)
            if (i == 2) assertEquals(View.VISIBLE, holder.binding.messageMore.visibility)
            layoutBody()
            assertEquals(if (i in 1..2) View.VISIBLE else View.GONE, holder.binding.messageMore.visibility)
        }
        adapter.onBindViewHolder(holder, 1)
        layoutBody()
        adapter.onBindViewHolder(holder, 4)
        assertEquals(View.GONE, holder.binding.messageMore.visibility)
    }

    @Test fun likeIconRebinds() {
        val view = TextView(parent.context)
        val icons = IdentityHashMap<Drawable, Unit>()
        repeat(100) {
            setLike(view, it % 2)
            icons[requireNotNull(view.compoundDrawables[0])] = Unit
        }
        println("List cost: likeBinds=100 drawables=${icons.size}")
    }
}

internal fun replyFixture(index: Int): TotalReplyResponse.Data = TotalReplyResponse.Data(
    lastupdate = 10L, extraKey = null, entityType = "feed_reply", id = "$index", ruid = null,
    uid = "user$index", feedUid = "owner", username = "Author $index", rusername = null,
    message = "Body $index", pic = null, picArr = emptyList(), dateline = 1700000000L,
    likenum = "$index", replynum = "3", userAvatar = "", replyRows = null, replyRowsMore = 0,
    userAction = TotalReplyResponse.UserAction(index % 2), userInfo = TotalReplyResponse.UserInfo("Author $index")
)

internal fun cardFixture(index: Int, template: String = "iconMiniScrollCard"): HomeFeedResponse.Data =
    LenientGson.gson.fromJson(
        """{"entityType":"card","entityId":"$index","entityTemplate":"$template","title":"Card $index",
            "entities":[{"entityType":"product","title":"Child $index","url":"/same","logo":"","pic":""}]}""",
        HomeFeedResponse.Data::class.java
    )
