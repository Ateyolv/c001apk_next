package com.example.c001apk.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.SimpleTimeZone
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DateUtilsTest {
    private val originalLocale = Locale.getDefault(Locale.Category.FORMAT)
    private val originalZone = TimeZone.getDefault()
    private val now = 1_719_792_000L // 2024-07-01 00:00 UTC
    private val leapDay = 1_709_164_800L // 2024-02-29 00:00 UTC
    private val yearEnd = 1_704_045_600L // 2023-12-31 18:00 UTC

    @Before fun useUtc() {
        Locale.setDefault(Locale.Category.FORMAT, Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After fun restoreDefaults() {
        Locale.setDefault(Locale.Category.FORMAT, originalLocale)
        TimeZone.setDefault(originalZone)
    }

    @Test fun relativeCutoffsRetainInclusiveUpperBounds() {
        val cases = mapOf(
            -1L to "-1秒前", 0L to "刚刚", 1L to "1秒前", 59L to "59秒前", 60L to "1分钟前",
            3_600L to "60分钟前", 3_601L to "1小时前", 86_400L to "24小时前", 86_401L to "1天前",
            172_800L to "1天前", 172_801L to "2天前", 259_200L to "2天前", 259_201L to "3天前",
            2_592_000L to "30天前", 2_592_001L to "5月31日",
        )
        cases.forEach { (age, expected) ->
            assertEquals("age=$age", expected, DateUtils.fromTodayAt(now - age, now))
        }
    }

    @Test fun yearIsReevaluatedForEachBind() {
        assertEquals("2月29日", DateUtils.fromTodayAt(leapDay, now))
        assertEquals("2024年2月29日", DateUtils.fromTodayAt(leapDay, 1_735_689_600L)) // 2025-01-01 UTC
        assertEquals("2月29日", DateUtils.fromTodayAt(leapDay, now))
    }

    @Test fun changedTimeZoneAndFormatLocaleApplyOnTheSameThread() {
        TimeZone.setDefault(SimpleTimeZone(0, "test"))
        assertEquals("2023年12月31日", DateUtils.fromTodayAt(yearEnd, now))
        TimeZone.setDefault(SimpleTimeZone(8 * 3_600_000, "test"))
        assertEquals("1月1日", DateUtils.fromTodayAt(yearEnd, now))
        Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG"))
        val expected = SimpleDateFormat("M月d日").format(Date(yearEnd * 1000))
        assertEquals(expected, DateUtils.fromTodayAt(yearEnd, now))
    }

    @Test fun concurrentBindsDoNotShareMutableDates() {
        val pool = Executors.newFixedThreadPool(4)
        val start = CountDownLatch(1)
        try {
            val tasks = listOf(leapDay to "2月29日", yearEnd to "2023年12月31日", 0L to "1970年1月1日", 1_704_067_200L to "1月1日")
                .map { (time, expected) ->
                    pool.submit {
                        start.await()
                        repeat(200) { assertEquals(expected, DateUtils.fromTodayAt(time, now)) }
                    }
                }
            start.countDown()
            tasks.forEach { it.get(10, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }
}
