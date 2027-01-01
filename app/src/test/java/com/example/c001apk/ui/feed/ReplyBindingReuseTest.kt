package com.example.c001apk.ui.feed

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.example.c001apk.MyApplication
import com.example.c001apk.R
import com.example.c001apk.adapter.ItemListener
import com.example.c001apk.logic.model.TotalReplyResponse
import com.example.c001apk.ui.feed.reply.reply2reply.Reply2ReplyDiffCallback
import com.example.c001apk.ui.feed.reply.reply2reply.Reply2ReplyTotalAdapter
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 31], application = Application::class)
class ReplyBindingReuseTest {
    private lateinit var parent: FrameLayout
    private var clicked = ""
    private val listener = object : ItemListener {
        override fun onReply(id: String, cuid: String, uid: String, username: String?, position: Int, rPosition: Int?) {
            clicked = "$id/$cuid/$uid/$username/$rPosition"
        }
        override fun showTotalReply(id: String, uid: String, position: Int, rPosition: Int?, intercept: Boolean) {
            clicked = "more/$id/$uid"
        }
    }

    @Before fun setup() {
        val app = RuntimeEnvironment.getApplication()
        MyApplication.context = app
        parent = FrameLayout(ContextThemeWrapper(app, R.style.Theme_C001apk))
    }

    @Test fun previewInflatesOnceAndRowClicksFollowCurrentData() {
        val adapter = FeedReplyAdapter(listener)
        val first = replyFixture(1).copy(replyRows = mutableListOf(replyFixture(2), replyFixture(3)))
        val second = replyFixture(4).copy(replyRows = mutableListOf(replyFixture(5)), replyRowsMore = 1)
        val moreOnly = replyFixture(6).copy(replyRows = mutableListOf(), replyRowsMore = 1)
        adapter.submitList(listOf(replyFixture(0), first, second, moreOnly))
        val holder = adapter.createViewHolder(parent, 0)
        val root = holder.itemView
        adapter.onBindViewHolder(holder, 0)
        assertNull(root.findViewById<View>(R.id.replyLayout))
        adapter.onBindViewHolder(holder, 1)
        val card = root.findViewById<View>(R.id.replyLayout)
        val params = card.layoutParams as ConstraintLayout.LayoutParams
        assertEquals(R.id.uname, params.startToStart)
        assertEquals(R.id.pubDate, params.topToBottom)
        val rows = card.findViewById<ViewGroup>(R.id.linearLayout)
        val more = card.findViewById<TextView>(R.id.totalReply)
        val text = rows.getChildAt(0) as TextView
        assertEquals(3, rows.childCount)
        assertEquals(View.GONE, more.visibility)
        adapter.onBindViewHolder(holder, 2)
        assertEquals(2, rows.childCount)
        assertSame(text, rows.getChildAt(0))
        assertEquals("Body 5", text.text.toString())
        text.performClick()
        assertEquals("5/user4/user5/Author 5/0", clicked)
        assertEquals(View.VISIBLE, more.visibility)
        more.performClick()
        assertEquals("more/4/user4", clicked)
        adapter.onBindViewHolder(holder, 0)
        assertEquals(View.GONE, card.visibility)
        assertEquals(1, rows.childCount)
        adapter.onBindViewHolder(holder, 3)
        assertSame(card, root.findViewById<View>(R.id.replyLayout))
        assertEquals(View.VISIBLE, card.visibility)
        assertSame(more, rows.getChildAt(0))
        assertEquals("查看更多回复(3)", more.text.toString())
        more.performClick()
        assertEquals("more/6/user6", clicked)
    }

    @Test fun mergedUpdatesRefreshBothSectionsAndUnknownPayloadFallsBackToFullBind() {
        val old = replyFixture(1)
        val liked = old.copy(likenum = "42", userAction = TotalReplyResponse.UserAction(0))
        val updated = liked.copy(replyRows = mutableListOf(replyFixture(9)))
        val diff = FeedReplyDiffCallback()
        assertTrue(diff.areContentsTheSame(old, old.copy(lastupdate = 100L)))
        assertFalse(diff.areContentsTheSame(liked, updated))
        val like = requireNotNull(diff.getChangePayload(old, liked))
        val rows = requireNotNull(diff.getChangePayload(liked, updated))
        val both = requireNotNull(diff.getChangePayload(old, updated))
        val adapter = FeedReplyAdapter(listener)
        adapter.submitList(listOf(old, updated, replyFixture(7)))
        val holder = adapter.createViewHolder(parent, 0)
        for (changes in listOf(listOf(like, rows), listOf(rows, like), listOf(both))) {
            adapter.onBindViewHolder(holder, 0)
            val body = holder.binding.message.text
            adapter.onBindViewHolder(holder, 1, changes.toMutableList())
            assertSame(body, holder.binding.message.text)
            assertEquals("42", holder.binding.like.text.toString())
            val container = holder.itemView.findViewById<ViewGroup>(R.id.linearLayout)
            assertEquals("Body 9", (container.getChildAt(0) as TextView).text.toString())
        }
        adapter.onBindViewHolder(holder, 2, mutableListOf(like, "unknown"))
        assertEquals("Body 7", holder.binding.message.text.toString())
        assertEquals(View.GONE, holder.itemView.findViewById<View>(R.id.replyLayout).visibility)
    }

    @Test fun updatesDoNotDropPinOrLikeStateWhenLikeCountIsUnchanged() {
        val old = replyFixture(1)
        val liked = old.copy(userAction = TotalReplyResponse.UserAction(0))
        val pinned = liked.copy(username = "Author 1 [置顶]", likenum = "8")
        for (callback in listOf(FeedReplyDiffCallback(), Reply2ReplyDiffCallback())) {
            assertTrue(callback.areContentsTheSame(old, old))
            assertFalse(callback.areContentsTheSame(old, liked))
            assertNotNull(callback.getChangePayload(old, liked))
            assertNull(callback.getChangePayload(old, pinned))
            assertFalse(callback.areContentsTheSame(old, old.copy(message = "Changed")))
        }
    }

    @Test fun onlyOriginalReplyHasASpecialTypeAndRecycledReplyUsesNewAuthor() {
        val adapter = Reply2ReplyTotalAdapter(listener)
        adapter.submitList(List(100, ::replyFixture))
        val types = (0 until adapter.itemCount).map(adapter::getItemViewType)
        assertNotEquals(types[0], types[1])
        assertEquals(1, types.drop(1).distinct().size)
        val staggered = RecyclerView(parent.context).apply {
            layoutManager = StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL)
        }
        val original = adapter.createViewHolder(staggered, types[0])
        val holder = adapter.createViewHolder(staggered, types[1])
        assertNull(original.itemView.foreground)
        assertNotNull(holder.itemView.foreground)
        adapter.onBindViewHolder(holder, 1)
        adapter.onBindViewHolder(holder, 99)
        assertEquals("Author 99", holder.binding.uname.text.toString())
        assertEquals("99", holder.binding.like.text.toString())
        holder.itemView.performClick()
        assertEquals("99/user99/user99/Author 99/null", clicked)
    }
}
