package com.pilotdredd.dreddzapret.update

import com.pilotdredd.dreddzapret.update.HolidayPolicy.Greeting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class HolidayPolicyTest {
    private fun at(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0, s: Int = 0) = GregorianCalendar(y, m, d, h, min, s)

    @Test fun greetsOnlyAroundNewYear() {
        assertNull(HolidayPolicy.greeting(at(2026, Calendar.DECEMBER, 27)))
        assertEquals(Greeting(2027, false), HolidayPolicy.greeting(at(2026, Calendar.DECEMBER, 28)))
        assertEquals(Greeting(2027, false), HolidayPolicy.greeting(at(2026, Calendar.DECEMBER, 31, 23, 59, 59)))
        assertEquals(Greeting(2027, true), HolidayPolicy.greeting(at(2027, Calendar.JANUARY, 1, 0)))
        assertEquals(Greeting(2027, true), HolidayPolicy.greeting(at(2027, Calendar.JANUARY, 10)))
        assertNull(HolidayPolicy.greeting(at(2027, Calendar.JANUARY, 11)))
    }

    @Test fun eachGreetingIsShownOnce() {
        val eve = at(2026, Calendar.DECEMBER, 31)
        val seen = setOf(HolidayPolicy.greeting(eve)!!.key)
        assertNull(HolidayPolicy.toShow(eve, seen))
        assertEquals(Greeting(2027, true), HolidayPolicy.toShow(at(2027, Calendar.JANUARY, 1), seen))
        assertEquals(Greeting(2028, false), HolidayPolicy.toShow(at(2027, Calendar.DECEMBER, 31), seen))
    }

    @Test fun countsDownToMidnight() {
        fun left(c: Calendar) = HolidayPolicy.countdown(HolidayPolicy.millisLeft(c, 2027))
        assertEquals("00:00:01", left(at(2026, Calendar.DECEMBER, 31, 23, 59, 59)))
        assertEquals("12:00:00", left(at(2026, Calendar.DECEMBER, 31)))
        assertEquals("3 д  12:00:00", left(at(2026, Calendar.DECEMBER, 28)))
        assertEquals("00:00:00", left(at(2027, Calendar.JANUARY, 1)))
    }
}
