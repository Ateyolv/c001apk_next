package com.example.c001apk.view

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import com.example.c001apk.MyApplication
import com.example.c001apk.R
import com.example.c001apk.util.FeedExtra
import com.example.c001apk.util.FeedVideo
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// Also runs unchanged against the pinned upstream commit. Count descendants, not the two slot roots.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class FeedSlotCostTest {
    @Test fun ordinaryFeed() {
        val app = RuntimeEnvironment.getApplication()
        MyApplication.context = app
        val context = ContextThemeWrapper(app, R.style.Theme_C001apk)
        val video = FeedVideoView(context).apply { bind(null as FeedVideo?) }
        val extra = FeedExtraView(context).apply { bind(null as FeedExtra?) }
        val media = descendants(video)
        val others = descendants(extra)
        println("Feed slot views: video=$media extra=$others total=${media + others}")
    }

    private fun descendants(group: ViewGroup): Int {
        var count = group.childCount
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child is ViewGroup) count += descendants(child)
        }
        return count
    }
}
