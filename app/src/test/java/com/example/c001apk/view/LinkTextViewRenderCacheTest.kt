package com.example.c001apk.view

import android.app.Application
import android.content.ContextThemeWrapper
import android.text.Editable
import android.util.TypedValue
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

    @Test fun sameSourceAndRenderInputsKeepTheExistingBuffer() {
        val view = LinkTextView(context)
        view.setText("same source", TextView.BufferType.SPANNABLE)
        val rendered = view.text

        view.setText("same source", TextView.BufferType.SPANNABLE)

        assertSame(rendered, view.text)
    }

    @Test fun changedSourceRendersAndReplacesTheBuffer() {
        val view = LinkTextView(context)
        view.setText("first source", TextView.BufferType.SPANNABLE)
        val previous = view.text

        view.setText("second source", TextView.BufferType.SPANNABLE)

        assertEquals("second source", view.text.toString())
        assertNotSame(previous, view.text)
    }

    @Test fun changedTextSizeRendersTheSameSourceAgain() {
        val view = LinkTextView(context)
        view.setText("same source", TextView.BufferType.SPANNABLE)
        val previous = view.text

        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, view.textSize + 1f)
        view.setText("same source", TextView.BufferType.SPANNABLE)

        assertNotSame(previous, view.text)
    }

    @Test fun changedEmojiPreferenceRendersTheSameSourceAgain() {
        val view = LinkTextView(context)
        val source = "same [emoji] source"
        val original = PrefManager.showEmoji
        try {
            PrefManager.showEmoji = !original
            view.setText(source, TextView.BufferType.SPANNABLE)
            val previous = view.text

            PrefManager.showEmoji = original
            view.setText(source, TextView.BufferType.SPANNABLE)

            assertNotSame(previous, view.text)
        } finally {
            PrefManager.showEmoji = original
        }
    }

    @Test fun editableBufferIsResetWhenTheSameSourceIsSetAgain() {
        val view = LinkTextView(context)
        view.setText("same source", TextView.BufferType.EDITABLE)
        (view.text as Editable).replace(0, view.text.length, "user edit")

        view.setText("same source", TextView.BufferType.EDITABLE)

        assertEquals("same source", view.text.toString())
    }

    @Test fun changedBufferTypeRendersTheSameSourceAgain() {
        val view = LinkTextView(context)
        view.setText("same source", TextView.BufferType.NORMAL)
        val previous = view.text

        view.setText("same source", TextView.BufferType.SPANNABLE)

        assertNotSame(previous, view.text)
    }
}
