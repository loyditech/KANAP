package com.example.kanap

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class MapLocationTest {
    @Test fun acceptsCoordinatesAndTrimsWhitespace() {
        assertEquals(StallLocation(13.785, 121.073), parseStallLocation(" 13.785 ", "121.073"))
        assertEquals(StallLocation(0.0, 0.0), parseStallLocation("0", "0"))
        assertNotNull(parseStallLocation("-85", "-180"))
        assertNotNull(parseStallLocation("85", "180"))
    }

    @Test fun rejectsInvalidCoordinatesInsteadOfProducingMisleadingPins() {
        listOf("", "NaN", "Infinity", "85.01", "-85.01", "hello").forEach {
            assertNull(parseStallLocation(it, "121"))
        }
        listOf("", "NaN", "Infinity", "180.01", "-180.01", "hello").forEach {
            assertNull(parseStallLocation("13", it))
        }
    }

    @Test fun decimalSeparatorsAreIndependentOfDeviceLocale() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            assertEquals("-13.785000,121.073000", StallLocation(-13.785, 121.073).coordinateText())
        } finally { Locale.setDefault(original) }
    }
}
