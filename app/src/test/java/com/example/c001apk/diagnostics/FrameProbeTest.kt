package com.example.c001apk.diagnostics

import android.app.Application
import android.os.Handler
import android.os.HandlerThread
import android.view.Window
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class FrameProbeTest {
    @Test fun attachingSameWindowIsIdempotentAndReportIsBounded() {
        val thread = HandlerThread("frame-test").apply { start() }
        val controller = Robolectric.buildActivity(android.app.Activity::class.java).setup()
        try {
            val window: Window = controller.get().window
            val probe = FrameProbe(0, Handler(thread.looper))
            probe.attach(window, "Activity/Fragment", 60f)
            probe.attach(window, "Activity/Fragment", 120f)
            probe.update("Activity/Fragment", 120f, true)
            probe.detach()
            probe.detach()
            val result = probe.report()
            val attached = result.getLong("attachedWindows")
            val noHardware = result.getLong("noHardwareWindows")
            val failures = result.getLong("attachFailures")
            assertTrue(attached in 0L..1L)
            assertTrue(attached + noHardware + failures >= 1L)
            assertTrue(result.has("frames"))
            assertTrue(result.has("slowTimeline"))
            assertTrue(result.has("droppedReports"))
            assertTrue(probe.summary().isNotEmpty())
        } finally {
            controller.pause().stop().destroy()
            thread.quitSafely()
        }
    }
}
