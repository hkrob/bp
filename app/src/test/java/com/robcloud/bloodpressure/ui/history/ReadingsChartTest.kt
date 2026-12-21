package com.robcloud.bloodpressure.ui.history

import com.robcloud.bloodpressure.data.Arm
import com.robcloud.bloodpressure.data.Reading
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class ReadingsChartTest {
    @Test
    fun `the axis hugs the data in whole tens`() {
        assertEquals(50.0..150.0, chartYRange(59.0, 142.0))
        assertEquals(60.0..90.0, chartYRange(70.0, 80.0))
    }

    @Test
    fun `a flat line still gets a span, and the axis never goes below zero`() {
        assertEquals(60.0..80.0, chartYRange(70.0, 70.0))
        assertEquals(0.0, chartYRange(3.0, 40.0).start, 0.0)
    }

    @Test
    fun `the description gives the span of each line`() {
        fun reading(sys: Int, dia: Int, hr: Int) = Reading(
            systolicMmHg = sys, diastolicMmHg = dia, heartRateBpm = hr, arm = Arm.LEFT,
            takenAt = Instant.parse("2026-01-01T08:00:00Z")
        )
        assertEquals(
            "Chart of 2 readings. Systolic 118 to 131, diastolic 74 to 82, heart rate 61 to 70.",
            chartDescription(listOf(reading(118, 82, 70), reading(131, 74, 61)))
        )
    }
}
