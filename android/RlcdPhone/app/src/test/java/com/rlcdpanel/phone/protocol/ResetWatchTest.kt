package com.rlcdpanel.phone.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResetWatchTest {
    private val watch = ResetWatch()

    private fun reset(count: Int?, reason: String = "PANIC") = ResetState(reason, count)

    @Test
    fun higherCountGivesNotice() {
        watch.update(reset(1))
        assertEquals("Panel restarted after TASK_WDT", watch.update(reset(2, "TASK_WDT")))
        assertNull(watch.update(reset(2, "TASK_WDT")))
    }

    @Test
    fun equalCountGivesNoNotice() {
        watch.update(reset(3))
        assertNull(watch.update(reset(3)))
    }

    @Test
    fun lowerCountGivesNoNoticeAndRebases() {
        watch.update(reset(5))
        assertNull(watch.update(reset(2)))
        assertEquals("Panel restarted after PANIC", watch.update(reset(3)))
    }

    @Test
    fun firstReadGivesNoNotice() {
        assertNull(watch.update(reset(4)))
    }

    @Test
    fun dashesGiveNoNoticeAndKeepCount() {
        watch.update(reset(1))
        assertNull(watch.update(reset(null)))
        assertEquals("Panel restarted after PANIC", watch.update(reset(2)))
    }

    @Test
    fun missingLineGivesNoNoticeAndKeepsCount() {
        assertNull(watch.update(null))
        watch.update(reset(1))
        assertNull(watch.update(null))
        assertEquals("Panel restarted after BROWNOUT", watch.update(reset(2, "BROWNOUT")))
    }
}
