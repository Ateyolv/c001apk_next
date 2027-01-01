package com.example.c001apk.util

import android.app.Application
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import com.bumptech.glide.Priority
import com.bumptech.glide.load.data.DataFetcher
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class IconDataFetcherTest {
    private class Callback : DataFetcher.DataCallback<Drawable> {
        val results = mutableListOf<Drawable?>()
        val errors = mutableListOf<Exception>()
        override fun onDataReady(data: Drawable?) { results.add(data) }
        override fun onLoadFailed(e: Exception) { errors.add(e) }
    }

    @Test fun lookupFailureCompletesOnTheCallingWorkerAndCancellationSkipsLookup() {
        val failure = SecurityException("icon unavailable")
        var lookups = 0
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getPackageManager(): PackageManager {
                lookups++
                throw failure
            }
        }
        val failed = Callback()
        IconDataFetcher(context, "example.app").loadData(Priority.NORMAL, failed)
        assertEquals(1, lookups)
        assertSame(failure, failed.errors.single())
        assertTrue(failed.results.isEmpty())

        val cancelled = Callback()
        val fetcher = IconDataFetcher(context, "example.app")
        fetcher.cancel()
        fetcher.loadData(Priority.NORMAL, cancelled)
        assertEquals(1, lookups)
        assertNull(cancelled.results.single())
        assertTrue(cancelled.errors.isEmpty())
    }
}
