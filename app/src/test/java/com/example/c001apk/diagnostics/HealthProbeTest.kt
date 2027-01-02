package com.example.c001apk.diagnostics

import android.app.Application
import android.os.Handler
import android.os.HandlerThread
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class HealthProbeTest {
    @Test fun pauseCancelsSamplingAndReportContainsOnlyCounters() {
        val thread = HandlerThread("health-test").apply { start() }
        try {
            val probe = HealthProbe(0, Handler(thread.looper), RuntimeEnvironment.getApplication())
            probe.resume("FeedActivity/FeedFragment")
            probe.resume("FeedActivity/FeedFragment")
            probe.pause()
            probe.resume("FeedActivity/FeedFragment")
            probe.stop()
            probe.pause()
            val drained = CountDownLatch(1)
            Handler(thread.looper).post { drained.countDown() }
            assertTrue(drained.await(2, TimeUnit.SECONDS))
            val report = probe.report()
            assertEquals("mainLoopPingIntervalMs", 500L, report.getLong("mainLoopPingIntervalMs"))
            assertEquals("sampleIntervalMs", 1000L, report.getLong("sampleIntervalMs"))
            assertTrue(report.getLong("backgroundPauses") >= 1L)
            assertFalse(report.toString().contains("password"))
            assertEquals(0, report.getJSONArray("stalls").length())
        } finally {
            thread.quitSafely()
        }
    }
}
