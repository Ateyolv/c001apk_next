package com.example.c001apk.view

import android.app.Application
import android.text.Editable
import android.text.Spanned
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.widget.TextView
import com.example.c001apk.MyApplication
import com.example.c001apk.R
import com.example.c001apk.util.PrefManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class LinkTextViewRenderCacheTest {
    private lateinit var context: ContextThemeWrapper

    @Before fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        MyApplication.context = app
        context = ContextThemeWrapper(app, R.style.Theme_C001apk)
    }

    private fun feedText() = LinkTextView(context).apply { reuseRepeatedText = true }

    @Test fun sameSourceAndRenderInputsKeepTheExistingLink() {
        val view = feedText()
        val source = "<a href=\"/u/123\">作者</a>"
        view.setText(source, TextView.BufferType.SPANNABLE)
        val rendered = view.text as Spanned
        assertEquals("作者", rendered.toString())
        assertEquals(1, rendered.getSpans(0, rendered.length, MyURLSpan::class.java).size)

        view.setText(source, TextView.BufferType.SPANNABLE)

        assertSame(rendered, view.text)
    }

    @Test fun repeatedTextWithoutOptInStillReplacesTheBuffer() {
        val view = LinkTextView(context)
        view.setText("same source", TextView.BufferType.SPANNABLE)
        val previous = view.text

        view.setText("same source", TextView.BufferType.SPANNABLE)

        assertNotSame(previous, view.text)
    }

    @Test fun selectableTextStillReplacesTheBuffer() {
        val view = feedText().apply { setTextIsSelectable(true) }
        view.setText("same source", TextView.BufferType.SPANNABLE)
        val previous = view.text

        view.setText("same source", TextView.BufferType.SPANNABLE)

        assertNotSame(previous, view.text)
    }

    @Test fun changedSourceRendersAndReplacesTheBuffer() {
        val view = feedText()
        view.setText("first source", TextView.BufferType.SPANNABLE)
        val previous = view.text

        view.setText("second source", TextView.BufferType.SPANNABLE)

        assertEquals("second source", view.text.toString())
        assertNotSame(previous, view.text)
    }

    @Test fun changedTextSizeRendersTheSameSourceAgain() {
        val view = feedText()
        view.setText("same source", TextView.BufferType.SPANNABLE)
        val previous = view.text

        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, view.textSize + 1f)
        view.setText("same source", TextView.BufferType.SPANNABLE)

        assertNotSame(previous, view.text)
    }

    @Test fun literalAndHtmlEncodedBadgesFollowTheCurrentEmojiPreference() {
        val original = PrefManager.showEmoji
        try {
            for (source in listOf("[置顶]", "&#91;置顶&#93;")) {
                val view = feedText()
                for ((enabled, expectedSpans) in listOf(false to 0, true to 1, false to 0)) {
                    PrefManager.showEmoji = enabled
                    view.setText(source, TextView.BufferType.SPANNABLE)
                    val rendered = view.text as Spanned
                    assertEquals("[置顶]", rendered.toString())
                    assertEquals(
                        source, expectedSpans,
                        rendered.getSpans(0, rendered.length, CenteredImageSpan::class.java).size
                    )
                }
            }
        } finally {
            PrefManager.showEmoji = original
        }
    }

    @Test fun editableBufferIsResetWhenTheSameSourceIsSetAgain() {
        val view = feedText()
        view.setText("same source", TextView.BufferType.EDITABLE)
        (view.text as Editable).replace(0, view.text.length, "user edit")

        view.setText("same source", TextView.BufferType.EDITABLE)

        assertEquals("same source", view.text.toString())
    }

    @Test fun changedBufferTypeRendersTheSameSourceAgain() {
        val view = feedText()
        view.setText("same source", TextView.BufferType.NORMAL)
        val previous = view.text

        view.setText("same source", TextView.BufferType.SPANNABLE)

        assertNotSame(previous, view.text)
    }
}
