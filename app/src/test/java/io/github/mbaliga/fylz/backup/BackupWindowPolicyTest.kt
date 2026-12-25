package io.github.mbaliga.fylz.backup

import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupWindowPolicyTest {
    private val zone = ZoneOffset.UTC

    private fun run(hour: Int, minute: Int, status: BackupRunStatus = BackupRunStatus.SUCCEEDED) = BackupRunRecord(
        planId = "plan",
        trigger = BackupTrigger.DAILY_WINDOW,
        status = status,
        startedAtMillis = ZonedDateTime.of(2026, 12, 1, hour, minute, 0, 0, zone).toInstant().toEpochMilli(),
    )

    private fun drifted(hour: Int, minute: Int, run: BackupRunRecord?) =
        BackupWindowPolicy.hasDrifted(BackupSchedule(dailyEnabled = true, dailyHour = hour, dailyMinute = minute), run, zone)

    @Test
    fun `a run close to its hour is left alone`() {
        assertFalse(drifted(2, 0, run(2, 40)))
        assertFalse(drifted(23, 30, run(0, 10)))
        assertFalse(drifted(0, 10, run(23, 50)))
    }

    @Test
    fun `a run hours away from its hour is placed again`() {
        assertTrue(drifted(2, 0, run(5, 0)))
        assertTrue(drifted(23, 30, run(3, 0)))
    }

    @Test
    fun `nothing is placed again before the first run or during one`() {
        assertFalse(drifted(2, 0, null))
        assertFalse(drifted(2, 0, run(5, 0, BackupRunStatus.RUNNING)))
    }

    @Test
    fun `a plan without a daily window never drifts`() {
        assertFalse(BackupWindowPolicy.hasDrifted(BackupSchedule(dailyEnabled = false), run(5, 0), zone))
    }
}
