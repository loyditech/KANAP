package com.example.kanap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReturnReminderTest {
    @Test fun leaveTimeIncludesWalkAndThreeMinuteAllowance() {
        assertEquals(50L * 60000, returnReminderTime(60L * 60000, 7))
    }

    @Test fun priceCheckUsesCampusDateAndAllowsMissingTimestamp() {
        assertEquals("Nov 28, 2026", priceCheckDate("2026-11-27T18:10:00.123+00:00"))
        assertNull(priceCheckDate(""))
    }

    @Test fun incompletePlanCannotScheduleReminder() {
        assertNull(returnReminderTime(null, 5))
        assertNull(returnReminderTime(1000, null))
        assertNull(returnReminderTime(1000, -1))
    }
}
