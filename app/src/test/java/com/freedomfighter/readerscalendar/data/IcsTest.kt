package com.freedomfighter.readerscalendar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class IcsTest {
    private val zurich = ZoneId.of("Europe/Zurich")
    private fun file(vararg events: String, head: String = "") = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\n$head" + events.joinToString("") { "BEGIN:VEVENT\r\n$it\r\nEND:VEVENT\r\n" } + "END:VCALENDAR\r\n"
    private fun one(event: String, head: String = "") = parseIcs(file(event, head = head), zurich).single()

    @Test fun `hours in UTC are read in the phone's zone`() {
        val e = one("UID:a\r\nSUMMARY:Dentist\r\nDTSTART:20261204T130000Z\r\nDTEND:20261204T140000Z").details
        assertEquals("Dentist", e.title)
        assertEquals(LocalDateTime.of(2026, 12, 4, 14, 0), e.start)
        assertEquals(LocalDateTime.of(2026, 12, 4, 15, 0), e.end)
        assertEquals(false, e.allDay)
    }

    @Test fun `hours of a named zone are brought to the phone's`() {
        val e = one("SUMMARY:Call\r\nDTSTART;TZID=America/New_York:20260706T090000\r\nDURATION:PT45M").details
        assertEquals(LocalDateTime.of(2026, 7, 6, 15, 0), e.start)
        assertEquals(LocalDateTime.of(2026, 7, 6, 15, 45), e.end)
    }

    @Test fun `hours with no zone stay as written`() {
        val e = one("SUMMARY:Lunch\r\nDTSTART:20260706T120000").details
        assertEquals(LocalDateTime.of(2026, 7, 6, 12, 0), e.start)
        assertEquals(LocalDateTime.of(2026, 7, 6, 13, 0), e.end)     // no end given: an hour
    }

    @Test fun `a zone the file describes itself, as Outlook writes them`() {
        val zone = "BEGIN:VTIMEZONE\r\nTZID:Eastern Standard Time\r\nBEGIN:STANDARD\r\nDTSTART:16011104T020000\r\nRRULE:FREQ=YEARLY;BYDAY=1SU;BYMONTH=11\r\nTZOFFSETFROM:-0400\r\nTZOFFSETTO:-0500\r\nEND:STANDARD\r\n" +
            "BEGIN:DAYLIGHT\r\nDTSTART:16010311T020000\r\nRRULE:FREQ=YEARLY;BYDAY=2SU;BYMONTH=3\r\nTZOFFSETFROM:-0500\r\nTZOFFSETTO:-0400\r\nEND:DAYLIGHT\r\nEND:VTIMEZONE\r\n"
        // summer: New York is 6 h behind Zurich; in January too; in the week America has changed and Europe has not, 5 h
        assertEquals(LocalDateTime.of(2026, 7, 6, 15, 0), one("DTSTART;TZID=\"Eastern Standard Time\":20260706T090000", zone).details.start)
        assertEquals(LocalDateTime.of(2026, 1, 15, 15, 0), one("DTSTART;TZID=Eastern Standard Time:20260115T090000", zone).details.start)
        assertEquals(LocalDateTime.of(2026, 3, 16, 14, 0), one("DTSTART;TZID=Eastern Standard Time:20260316T090000", zone).details.start)
    }

    @Test fun `a whole day ends on its last day`() {
        val e = one("SUMMARY:Holiday\r\nDTSTART;VALUE=DATE:20260801\r\nDTEND;VALUE=DATE:20260804").details
        assertTrue(e.allDay)
        assertEquals(LocalDateTime.of(2026, 8, 1, 0, 0), e.start)
        assertEquals(LocalDateTime.of(2026, 8, 3, 0, 0), e.end)
        assertEquals(LocalDateTime.of(2026, 8, 1, 0, 0), one("DTSTART;VALUE=DATE:20260801").details.end)
    }

    @Test fun `folded lines, escapes, the place and the notes`() {
        val e = one("SUMMARY:Dinner\\, at eight\r\nLOCATION:Rue du Lac 3\\; Vevey\r\nDESCRIPTION:Bring wine.\\nAnd bre\r\n ad.\r\nDTSTART:20260706T180000Z").details
        assertEquals("Dinner, at eight", e.title)
        assertEquals("Rue du Lac 3; Vevey", e.location)
        assertEquals("Bring wine.\nAnd bread.", e.description)
    }

    @Test fun `a series keeps its rule and the dates it skips`() {
        val ev = one("UID:s\r\nSUMMARY:Yoga\r\nDTSTART;TZID=Europe/Zurich:20261103T180000\r\nDTEND;TZID=Europe/Zurich:20261103T190000\r\nRRULE:FREQ=WEEKLY;BYDAY=TU;UNTIL=20261231T225959Z\r\nEXDATE;TZID=Europe/Zurich:20261110T180000,20261117T180000")
        assertEquals("WEEKLY", ev.details.repeat)
        assertEquals("FREQ=WEEKLY;BYDAY=TU;UNTIL=20261231T225959Z", ev.details.rrule)
        assertEquals("20261110T170000Z,20261117T170000Z", ev.exdate)
    }

    @Test fun `an occurrence changed on its own is an event, and its series skips the date`() {
        val all = parseIcs(file(
            "UID:s\r\nSUMMARY:Yoga\r\nDTSTART:20261103T170000Z\r\nDTEND:20261103T180000Z\r\nRRULE:FREQ=WEEKLY",
            "UID:s\r\nSUMMARY:Yoga (later)\r\nRECURRENCE-ID:20261110T170000Z\r\nDTSTART:20261110T190000Z\r\nDTEND:20261110T200000Z",
            "UID:s\r\nSUMMARY:Yoga\r\nRECURRENCE-ID:20261117T170000Z\r\nDTSTART:20261117T170000Z\r\nSTATUS:CANCELLED"), zurich)
        assertEquals(listOf("Yoga", "Yoga (later)"), all.map { it.details.title })
        assertEquals("20261110T170000Z,20261117T170000Z", all[0].exdate)
        assertEquals("", all[1].details.repeat)
        assertNull(all[1].exdate)
    }

    @Test fun `the first reminder, in minutes before the start`() {
        assertEquals(15, one("DTSTART:20260706T180000Z\r\nBEGIN:VALARM\r\nACTION:DISPLAY\r\nTRIGGER:-PT15M\r\nEND:VALARM\r\nBEGIN:VALARM\r\nTRIGGER:-P1D\r\nEND:VALARM").details.reminderMinutes)
        assertEquals(1440, one("DTSTART:20260706T180000Z\r\nBEGIN:VALARM\r\nTRIGGER;RELATED=START:-P1D\r\nEND:VALARM").details.reminderMinutes)
        assertNull(one("DTSTART:20260706T180000Z").details.reminderMinutes)
    }

    @Test fun `events come soonest first, and a file that is no calendar gives none`() {
        val all = parseIcs(file("SUMMARY:b\r\nDTSTART:20260707T180000Z", "SUMMARY:a\r\nDTSTART:20260706T180000Z", "SUMMARY:no date"), zurich)
        assertEquals(listOf("a", "b"), all.map { it.details.title })
        assertTrue(parseIcs("%PDF-1.4 not a calendar", zurich).isEmpty())
        assertTrue(parseIcs("", zurich).isEmpty())
    }
}
