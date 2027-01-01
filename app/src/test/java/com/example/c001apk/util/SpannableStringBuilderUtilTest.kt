package com.example.c001apk.util

import android.app.Application
import android.text.Html
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.text.style.StyleSpan
import android.view.View
import com.example.c001apk.MyApplication
import com.example.c001apk.view.CenteredImageSpan
import com.example.c001apk.view.MyURLSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class SpannableStringBuilderUtilTest {
    private lateinit var context: Application

    @Before fun setUp() {
        context = RuntimeEnvironment.getApplication()
        MyApplication.context = context
        PrefManager.showEmoji = true
    }

    private fun render(text: String, chip: Boolean = false, onMore: (() -> Unit)? = null) =
        SpannableStringBuilderUtil.setText(context, text, 20f, null, linkAsChip = chip, showMoreReply = onMore)

    private fun Spanned.label(span: Any) = toString().substring(getSpanStart(span), getSpanEnd(span))

    @Test fun plainTextAndWhitespaceMatchCompactHtml() {
        listOf(
            "", "普通昵称", "一条回复 🙂", "尾部空格 ", "  行首和  连续空格",
            "换行\n  第二行", "制表\t符\r\n", "\uFEFF前缀", "&lt;实体&gt; &amp; &#33;", "<b>粗体</b>"
        ).forEach { input ->
            val html = Html.fromHtml(input.replace("\n", "<br/>"), Html.FROM_HTML_MODE_COMPACT)
            assertEquals(input, html.toString(), render(input).toString())
        }
        val bold = render("<b>粗体</b>")
        assertEquals(1, bold.getSpans(0, bold.length, StyleSpan::class.java).size)
    }

    @Test fun badgesUseDecodedTextAndTheCurrentPreference() {
        val input = "昵称 [][[楼主][楼主]&#91;图片&#93;[未闭合"
        val text = render(input)
        val images = text.getSpans(0, text.length, CenteredImageSpan::class.java).sortedBy { text.getSpanStart(it) }
        assertEquals(listOf("[楼主]", "[图片]"), images.map { text.label(it) })
        assertEquals(listOf(40, 26), images.map { it.drawable.bounds.width() })
        PrefManager.showEmoji = false
        val disabled = render(input)
        assertEquals(text.toString(), disabled.toString())
        assertTrue(disabled.getSpans(0, disabled.length, CenteredImageSpan::class.java).isEmpty())
    }

    @Test fun repeatedReplyLinksKeepTheirOwnCallbacksAndChipStyle() {
        val input = "<a href=\"/feed/replyList\">查看链接</a>"
        val calls = mutableListOf<Int>()
        val first = render(input, chip = true) { calls.add(1) }
        val second = render(input) { calls.add(2) }
        val firstLink = first.getSpans(0, first.length, MyURLSpan::class.java).single()
        val secondLink = second.getSpans(0, second.length, MyURLSpan::class.java).single()
        assertNotSame(firstLink, secondLink)
        assertEquals(1, first.getSpans(0, first.length, ReplacementSpan::class.java).size)
        assertTrue(second.getSpans(0, second.length, ReplacementSpan::class.java).isEmpty())
        val widget = View(context)
        secondLink.onClick(widget)
        firstLink.onClick(widget)
        assertEquals(listOf(2, 1), calls)
    }

    @Test fun punctuationIsTrimmedOnlyWhenTheLabelIsTheRawUrl() {
        val text = render("<a href=\"/foo)\">/foo)</a> <a href=\"/foo)\">/bar)</a>")
        val links = text.getSpans(0, text.length, MyURLSpan::class.java).sortedBy { text.getSpanStart(it) }
        assertEquals(listOf("/foo", "/bar)"), links.map { text.label(it) })
    }
}
