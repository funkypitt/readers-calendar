package com.freedomfighter.readerscalendar.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The assistant's tools over a calendar kept in memory, and its conversation with a stand-in service. */
class AssistantTest {
    private val zone = ZoneId.of("Europe/Zurich")
    private fun ms(t: String) = LocalDateTime.parse(t).atZone(zone).toInstant().toEpochMilli()

    /** A calendar in memory: single events, and one weekly series whose occurrences are worked out here. */
    private inner class Memory : Book {
        val events = LinkedHashMap<Long, EventDetails>()
        val log = ArrayList<String>()
        private var next = 1L
        fun add(e: EventDetails): Long { val id = next++; events[id] = e.copy(id = id); return id }
        override fun calendars() = listOf(CalendarInfo(1, "perso", "me", true), CalendarInfo(2, "famille", "me", true), CalendarInfo(3, "fériés", "", false))
        override fun occurrences(from: Long, to: Long, hidden: Set<Long>): List<Occurrence> = events.values.flatMap { e ->
            val starts = if (e.repeat == "WEEKLY") (0L until 60L).map { e.start.plusWeeks(it) } else listOf(e.start)
            starts.map { s ->
                val end = if (e.allDay) s.plusDays(java.time.Duration.between(e.start, e.end).toDays() + 1) else s.plus(java.time.Duration.between(e.start, e.end))
                Occurrence(e.id, e.calendarId, e.title, s.atZone(zone).toInstant().toEpochMilli(), end.atZone(zone).toInstant().toEpochMilli(), e.allDay, e.location)
            }
        }.filter { it.calendarId !in hidden && it.end > from && it.begin < to }.sortedWith(readingOrder)
        override fun event(id: Long, begin: Long): EventDetails? {
            val e = events[id] ?: return null
            if (begin <= 0L || e.repeat.isEmpty()) return e.copy(writable = e.calendarId != 3L)
            val start = java.time.Instant.ofEpochMilli(begin).atZone(zone).toLocalDateTime()
            return e.copy(start = start, end = start.plus(java.time.Duration.between(e.start, e.end)))
        }
        override fun repeats(id: Long) = events[id]?.repeat?.isNotEmpty() == true
        override fun isFirst(id: Long, begin: Long) = events[id]?.start?.atZone(zone)?.toInstant()?.toEpochMilli() == begin
        override fun save(e: EventDetails): Long { log += "save ${e.id}"; return if (e.id == 0L) add(e) else { events[e.id] = e; e.id } }
        override fun saveOccurrence(e: EventDetails, begin: Long, scope: Scope): Long { log += "occurrence ${e.id} $scope ${e.start}"; return add(e.copy(id = 0L, repeat = "", rrule = "")) }
        override fun moveToCalendar(e: EventDetails): Long { log += "move ${e.id} to ${e.calendarId}"; events.remove(e.id); return add(e.copy(id = 0L)) }
        override fun delete(id: Long) { log += "delete $id"; events.remove(id) }
        override fun deleteOccurrence(id: Long, begin: Long, scope: Scope) { log += "deleteOccurrence $id $scope" }
    }

    private inner class Host(var yes: Boolean = true) : AssistantHost {
        val asked = ArrayList<Proposal>(); val done = ArrayList<Done>(); var shown: Pair<LocalDate, String>? = null
        override val hiddenCalendars = emptySet<Long>()
        override val defaultCalendar = 1L
        override val defaultReminder = 10
        override fun whenText(start: LocalDateTime, end: LocalDateTime, allDay: Boolean) = if (allDay) "${start.toLocalDate()}..${end.toLocalDate()}" else "$start..$end"
        override fun reminderText(minutes: Int?) = minutes?.toString() ?: "none"
        override fun repeatText(rule: String) = rule
        override suspend fun confirm(p: Proposal): Boolean { asked += p; return yes }
        override fun did(d: Done) { done += d }
        override fun show(date: LocalDate, view: String) { shown = date to view }
    }

    private val book = Memory()
    private val host = Host()
    private val tools = AssistantTools(book, host) { zone }
    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject
    private fun call(name: String, json: String = "{}") = runBlocking { tools.call(name, args(json)) }
    private fun events(r: ToolResult) = Json.parseToJsonElement(r.text).jsonObject["events"]!!.jsonArray.map { it.jsonObject }
    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content

    private val dentist = book.add(EventDetails(calendarId = 1, title = "Dentiste Dr Favre", start = LocalDateTime.parse("2026-12-10T14:00"), end = LocalDateTime.parse("2026-12-10T15:00"), location = "Lausanne", description = "apporter la radio"))
    private val yoga = book.add(EventDetails(calendarId = 1, title = "Yoga", start = LocalDateTime.parse("2026-12-03T18:00"), end = LocalDateTime.parse("2026-12-03T19:00"), repeat = "WEEKLY", rrule = "FREQ=WEEKLY"))
    private val holiday = book.add(EventDetails(calendarId = 3, title = "Noël", allDay = true, start = LocalDateTime.parse("2026-12-25T00:00"), end = LocalDateTime.parse("2026-12-25T00:00")))

    @Test fun `the calendars say which takes new events and which is read-only`() {
        val c = Json.parseToJsonElement(call("list_calendars").text).jsonObject["calendars"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("c1", "c2", "c3"), c.map { it.s("id") })
        assertEquals("true", c[0].s("default")); assertNull(c[1]["default"]); assertEquals("false", c[2].s("writable"))
    }

    @Test fun `a week is read with its hours, its weekdays and what repeats`() {
        val e = events(call("find_events", """{"start":"2026-12-07","end":"2026-12-13"}"""))
        assertEquals(listOf("Dentiste Dr Favre", "Yoga"), e.map { it.s("title") })
        assertEquals("2026-12-10T14:00", e[0].s("start")); assertEquals("Thursday", e[0].s("weekday")); assertEquals("Lausanne", e[0].s("location"))
        assertEquals("true", e[1].s("repeats")); assertNull(e[0]["repeats"])
    }

    @Test fun `a query ignores accents and reads the notes`() {
        assertEquals(1, events(call("find_events", """{"start":"2026-12-01","end":"2026-12-31","query":"DENTISTE favre"}""")).size)
        assertEquals("Dentiste Dr Favre", events(call("find_events", """{"start":"2026-12-01","end":"2026-12-31","query":"radio"}""")).single().s("title"))
        val noel = events(call("find_events", """{"start":"2026-12-01","end":"2026-12-31","query":"noel"}""")).single()
        assertEquals("2026-12-25", noel.s("end")); assertEquals("true", noel.s("all_day")); assertEquals("true", noel.s("read_only"))
    }

    @Test fun `an event is created at once, one hour long, with the usual reminder`() {
        val r = call("create_event", """{"title":"Coiffeur","start":"2026-12-11T09:30"}""")
        assertFalse(r.isError); assertTrue(r.text, "Friday 2026-12-11 09:30–10:30" in r.text)
        val e = book.events.values.last()
        assertEquals(1L, e.calendarId); assertEquals(10, e.reminderMinutes); assertTrue(host.asked.isEmpty()); assertEquals("created", host.done.single().verb)
    }

    @Test fun `a day alone makes a whole day, and a rule is kept`() {
        call("create_event", """{"title":"Vacances","start":"2026-12-21","end":"2026-12-24","calendar":"c2","repeat":"rrule:freq=yearly"}""")
        val e = book.events.values.last()
        assertTrue(e.allDay); assertEquals(LocalDate.parse("2026-12-24"), e.end.toLocalDate()); assertEquals(2L, e.calendarId); assertEquals("FREQ=YEARLY", e.rrule); assertEquals("YEARLY", e.repeat)
        assertTrue(call("create_event", """{"title":"x","start":"2026-12-21T10:00","repeat":"every week"}""").isError)
        assertTrue(call("create_event", """{"title":"x","start":"2026-12-21","all_day":false}""").isError)
        assertTrue(call("create_event", """{"title":"x","start":"2026-12-21T10:00","calendar":"c3"}""").isError)
    }

    private fun ref(title: String, start: String = "2026-12-07", end: String = "2026-12-20") =
        events(call("find_events", """{"start":"$start","end":"$end"}""")).first { it.s("title") == title }.s("id")!!

    @Test fun `a change is shown first and written on a yes`() {
        val r = call("update_event", """{"event":"${ref("Dentiste Dr Favre")}","start":"2026-12-11"}""")
        assertFalse(r.text, r.isError)
        val p = host.asked.single()
        assertFalse(p.delete); assertNull(p.scope); assertEquals(listOf(Field.DAY), p.changes.map { it.field })
        // a day alone: that day, the same hours
        assertEquals(LocalDateTime.parse("2026-12-11T14:00"), book.events[dentist]!!.start); assertEquals(LocalDateTime.parse("2026-12-11T15:00"), book.events[dentist]!!.end)
    }

    @Test fun `a no writes nothing and is told to the model`() {
        host.yes = false
        val r = call("update_event", """{"event":"${ref("Dentiste Dr Favre")}","title":"Dentiste"}""")
        assertTrue(r.isError); assertTrue("refused" in r.text); assertEquals("Dentiste Dr Favre", book.events[dentist]!!.title); assertTrue(book.log.isEmpty())
        assertTrue(call("delete_event", """{"event":"${ref("Dentiste Dr Favre")}"}""").isError); assertTrue(dentist in book.events)
    }

    @Test fun `nothing to change asks nothing`() {
        val r = call("update_event", """{"event":"${ref("Dentiste Dr Favre")}","location":"Lausanne"}""")
        assertFalse(r.isError); assertTrue(host.asked.isEmpty()); assertTrue(book.log.isEmpty())
    }

    @Test fun `a series needs its scope`() {
        val id = ref("Yoga", "2026-12-14", "2026-12-20")
        assertTrue("scope" in call("update_event", """{"event":"$id","start":"2026-12-17T19:00"}""").text)
        assertTrue(call("delete_event", """{"event":"$id"}""").isError); assertTrue(host.asked.isEmpty())
        assertFalse(call("update_event", """{"event":"$id","scope":"this","start":"2026-12-17T19:00"}""").isError)
        assertEquals(Scope.THIS, host.asked.single().scope); assertEquals("occurrence $yoga THIS 2026-12-17T19:00", book.log.single())
        assertTrue(call("update_event", """{"event":"$id","scope":"this","repeat":"FREQ=DAILY"}""").isError)
        assertTrue(call("update_event", """{"event":"$id","scope":"following","calendar":"c2"}""").isError)
    }

    @Test fun `the whole series moves from the day it began`() {
        val id = ref("Yoga", "2026-12-14", "2026-12-20")
        assertFalse(call("update_event", """{"event":"$id","scope":"series","start":"2026-12-17T19:30","end":"2026-12-17T21:00"}""").isError)
        val e = book.events[yoga]!!
        assertEquals(LocalDateTime.parse("2026-12-03T19:30"), e.start); assertEquals(LocalDateTime.parse("2026-12-03T21:00"), e.end); assertEquals("FREQ=WEEKLY", e.rrule)
    }

    @Test fun `from the first occurrence on is the whole series`() {
        val first = ref("Yoga", "2026-12-01", "2026-12-06")
        call("delete_event", """{"event":"$first","scope":"following"}""")
        assertEquals(Scope.SERIES, host.asked.single().scope); assertEquals("delete $yoga", book.log.single())
        val later = events(call("find_events", """{"start":"2026-12-07","end":"2026-12-13"}""")).none { it.s("title") == "Yoga" }
        assertTrue(later)
    }

    @Test fun `an occurrence is deleted alone or with those after it`() {
        call("delete_event", """{"event":"${ref("Yoga", "2026-12-14", "2026-12-20")}","scope":"following"}""")
        assertEquals("deleteOccurrence $yoga FOLLOWING", book.log.single()); assertTrue(host.asked.single().delete)
    }

    @Test fun `another calendar is a move, a read-only event is left alone, an unknown id is said`() {
        assertFalse(call("update_event", """{"event":"${ref("Dentiste Dr Favre")}","calendar":"c2"}""").isError)
        assertEquals("move $dentist to 2", book.log.single())
        val noel = ref("Noël", "2026-12-25", "2026-12-25")
        assertTrue("read-only" in call("delete_event", """{"event":"$noel"}""").text)
        assertTrue("find_events" in call("get_event", """{"event":"e999"}""").text)
        assertTrue(call("nothing").isError)
    }

    @Test fun `get_event gives the notes, show_calendar reaches the screen`() {
        val e = Json.parseToJsonElement(call("get_event", """{"event":"${ref("Dentiste Dr Favre")}"}""").text).jsonObject
        assertEquals("apporter la radio", e.s("description")); assertEquals("-1", e.s("reminder_minutes"))
        call("show_calendar", """{"date":"2026-12-14","view":"month"}""")
        assertEquals(LocalDate.parse("2026-12-14") to "month", host.shown)
    }

    @Test fun `the context line names the coming days`() {
        val line = AssistantSpec.context(LocalDateTime.parse("2026-12-09T11:13"), zone, true)
        assertTrue(line, line.startsWith("[now: Wednesday 2026-12-09 11:13; time zone: Europe/Zurich; the week starts on Monday; coming days: Wed 2026-12-09 (today), Thu 2026-12-10,"))
    }

    // ---- the conversation

    private fun reply(stop: String, vararg blocks: String) = HttpReply(200, """{"content":[${blocks.joinToString(",")}],"stop_reason":"$stop"}""")

    @Test fun `tools are run until the answer, and the conversation is kept as it came`() {
        val sent = ArrayList<JsonObject>(); val headers = ArrayList<Map<String, String>>()
        val answers = ArrayDeque(listOf(
            reply("tool_use", """{"type":"thinking","thinking":"","signature":"s"}""", """{"type":"tool_use","id":"t1","name":"find_events","input":{"start":"2026-12-07","end":"2026-12-13"}}"""),
            reply("end_turn", """{"type":"text","text":"Jeudi : dentiste."}""")))
        val api = ClaudeApi { h, body -> headers += h; sent += Json.parseToJsonElement(body).jsonObject; answers.removeFirst() }
        val messages = ArrayList<JsonObject>()
        val out = runBlocking { api.ask("k", "opus", messages, "[now] cette semaine ?", { n, a -> tools.call(n, a) }) }
        assertEquals("", out.kind); assertEquals("Jeudi : dentiste.", out.text)
        assertEquals("claude-opus-5-5", sent[0].s("model")); assertEquals("default", sent[0].s("fallbacks")); assertEquals("k", headers[0]["x-api-key"]); assertEquals(AssistantSpec.FALLBACK_BETA, headers[0]["anthropic-beta"])
        assertEquals(7, sent[0]["tools"]!!.jsonArray.size)
        // user, assistant (thinking kept), tool result, assistant
        assertEquals(listOf("user", "assistant", "user", "assistant"), messages.map { it.s("role") })
        assertEquals("thinking", messages[1]["content"]!!.jsonArray[0].jsonObject.s("type"))
        val result = messages[2]["content"]!!.jsonArray.single().jsonObject
        assertEquals("t1", result.s("tool_use_id")); assertEquals("false", result.s("is_error")); assertTrue("Dentiste" in result.s("content")!!)
    }

    @Test fun `haiku is asked without the fallback, a refused key and a refusal leave the conversation as it was`() {
        val headers = ArrayList<Map<String, String>>()
        val messages = ArrayList<JsonObject>()
        var api = ClaudeApi { h, _ -> headers += h; HttpReply(401, """{"error":{"message":"invalid x-api-key"}}""") }
        var out = runBlocking { api.ask("k", "haiku", messages, "x", { _, _ -> ToolResult("") }) }
        assertEquals("login", out.kind); assertEquals("401 invalid x-api-key", out.detail); assertTrue(messages.isEmpty()); assertNull(headers[0]["anthropic-beta"])
        api = ClaudeApi { _, _ -> reply("refusal") }
        out = runBlocking { api.ask("k", "opus", messages, "x", { _, _ -> ToolResult("") }) }
        assertEquals("refusal", out.kind); assertTrue(messages.isEmpty())
        api = ClaudeApi { _, _ -> throw java.io.IOException("no route") }
        out = runBlocking { api.ask("k", "opus", messages, "x", { _, _ -> ToolResult("") }) }
        assertEquals("network", out.kind); assertTrue(messages.isEmpty())
        assertEquals("no-key", runBlocking { api.ask("", "opus", messages, "x", { _, _ -> ToolResult("") }) }.kind)
    }
}
