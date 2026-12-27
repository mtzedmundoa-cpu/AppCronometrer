package com.cronoplan.app.domain

import com.cronoplan.app.data.model.ActivityEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UrgencyCalculatorTest {

    @Test
    fun greenWhenMoreThanHalfAndMoreThanTwoHoursLeft() {
        val now = 1_000_000_000L
        val hour = 3_600_000L
        val activity = ActivityEntity(
            title = "Proyecto",
            startTimeMillis = now,
            endTimeMillis = now + 6 * hour
        )
        val snap = UrgencyCalculator.calculate(activity, now + hour)
        assertEquals(UrgencyLevel.GREEN, snap.urgency)
        assertTrue(snap.remainingFraction > 0.5f)
    }

    @Test
    fun yellowWhenUnderTwoHoursLeft() {
        val now = 1_000_000_000L
        val hour = 3_600_000L
        val activity = ActivityEntity(
            title = "Presentación",
            startTimeMillis = now - hour,
            endTimeMillis = now + 90 * 60_000L
        )
        val snap = UrgencyCalculator.calculate(activity, now)
        assertEquals(UrgencyLevel.YELLOW, snap.urgency)
    }

    @Test
    fun redWhenUnderThirtyMinutesLeft() {
        val now = 1_000_000_000L
        val activity = ActivityEntity(
            title = "Entrega urgente",
            startTimeMillis = now - 2 * 3_600_000L,
            endTimeMillis = now + 20 * 60_000L
        )
        val snap = UrgencyCalculator.calculate(activity, now)
        assertEquals(UrgencyLevel.RED, snap.urgency)
    }

    @Test
    fun overdueWhenPastDeadline() {
        val now = 1_000_000_000L
        val activity = ActivityEntity(
            title = "Vencida",
            startTimeMillis = now - 3_600_000L,
            endTimeMillis = now - 60_000L
        )
        val snap = UrgencyCalculator.calculate(activity, now)
        assertEquals(UrgencyLevel.OVERDUE, snap.urgency)
        assertEquals(0f, snap.remainingFraction)
    }
}
