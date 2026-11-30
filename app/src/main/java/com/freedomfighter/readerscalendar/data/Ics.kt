package com.freedomfighter.readerscalendar.data

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/**
 * An event read from a calendar file (.ics): what the form can hold, with no calendar yet, the
 * dates its series skips in the form the phone's calendars keep them, and the name it bears
 * across calendars.
 */
data class IcsEvent(val details: EventDetails, val exdate: String? = null, val uid: String = "")

private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
private val UTC_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")

private class Prop(val name: String, val params: Map<String, String>, val value: String)

/** One "NAME;PARAM=x;PARAM="y:z":value" line; the colon that ends the name is the first outside quotes. */
private fun prop(line: String): Prop? {
    var quoted = false
    var colon = -1
    for ((i, c) in line.withIndex()) {
        if (c == '"') quoted = !quoted
        else if (c == ':' && !quoted) { colon = i; break }
    }
    if (colon <= 0) return null
    val head = ArrayList<String>()
    val part = StringBuilder()
    quoted = false
    for (c in line.substring(0, colon)) {
        if (c == '"') quoted = !quoted
        else if (c == ';' && !quoted) { head += part.toString(); part.clear() }
        else part.append(c)
    }
    head += part.toString()
    val params = head.drop(1).mapNotNull { p -> val i = p.indexOf('='); if (i > 0) p.substring(0, i).uppercase() to p.substring(i + 1) else null }.toMap()
    return Prop(head[0].uppercase(), params, line.substring(colon + 1))
}

private fun unescape(s: String): String {
    val out = StringBuilder()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '\\' && i + 1 < s.length) { val n = s[i + 1]; out.append(if (n == 'n' || n == 'N') '\n' else n); i += 2 }
        else { out.append(c); i++ }
    }
    return out.toString().trim()
}

/** A part of a time zone the file describes itself (Outlook's "W. Europe Standard Time"…): the
 *  offset it brings, and when it sets in — once, or every year on the nth weekday of a month. */
private class Observance(val offset: ZoneOffset, val start: LocalDateTime, val month: Int?, val nth: Int, val day: DayOfWeek?) {
    fun onset(year: Int): LocalDateTime? = when {
        month == null -> start.takeIf { it.year <= year }
        day == null -> runCatching { start.withYear(year) }.getOrNull()
        else -> LocalDate.of(year, month, 1).with(TemporalAdjusters.dayOfWeekInMonth(nth, day)).atTime(start.toLocalTime())
    }
}

private val DAYS = mapOf("MO" to DayOfWeek.MONDAY, "TU" to DayOfWeek.TUESDAY, "WE" to DayOfWeek.WEDNESDAY, "TH" to DayOfWeek.THURSDAY,
    "FR" to DayOfWeek.FRIDAY, "SA" to DayOfWeek.SATURDAY, "SU" to DayOfWeek.SUNDAY)

private fun offset(s: String): ZoneOffset? = runCatching {
    val t = s.trim()
    val sign = if (t.startsWith("-")) -1 else 1
    val d = t.trimStart('+', '-')
    ZoneOffset.ofTotalSeconds(sign * (d.substring(0, 2).toInt() * 3600 + d.substring(2, 4).toInt() * 60 + (d.drop(4).take(2).toIntOrNull() ?: 0)))
}.getOrNull()

private fun observance(lines: List<Prop>): Observance? {
    val to = lines.firstOrNull { it.name == "TZOFFSETTO" }?.let { offset(it.value) } ?: return null
    val start = lines.firstOrNull { it.name == "DTSTART" }?.let { runCatching { LocalDateTime.parse(it.value.trim().removeSuffix("Z"), STAMP) }.getOrNull() } ?: LocalDateTime.of(1970, 1, 1, 0, 0)
    val rule = lines.firstOrNull { it.name == "RRULE" }?.value?.uppercase()
        ?: return Observance(to, start, null, 0, null)
    val parts = rule.split(";").mapNotNull { p -> val i = p.indexOf('='); if (i > 0) p.substring(0, i) to p.substring(i + 1) else null }.toMap()
    val month = parts["BYMONTH"]?.toIntOrNull() ?: start.monthValue
    val by = parts["BYDAY"]?.let { Regex("([+-]?\\d+)?([A-Z]{2})").matchEntire(it) }
    val day = by?.let { DAYS[it.groupValues[2]] }
    return Observance(to, start, month, by?.groupValues?.get(1)?.toIntOrNull() ?: 1, day)
}

/** The offset a described zone has at a local time: that of the part which set in last before it. */
private fun offsetAt(parts: List<Observance>, local: LocalDateTime): ZoneOffset {
    var best: Pair<LocalDateTime, ZoneOffset>? = null
    for (o in parts) for (y in intArrayOf(local.year - 1, local.year)) {
        val on = o.onset(y) ?: continue
        if (!on.isAfter(local) && (best == null || on.isAfter(best.first))) best = on to o.offset
    }
    return best?.second ?: parts.first().offset
}

/**
 * The events of a calendar file, soonest first, in the hours of [zone]. Read: the title, the
 * place, the notes, a whole day or hours (in UTC, in a named zone, in a zone the file describes,
 * or with none), an end or a length, the rule of a series and the dates it skips, the first
 * reminder. An occurrence changed on its own comes as an event of its own, its date skipped by
 * the series; a cancelled event is left out.
 */
fun parseIcs(text: String, zone: ZoneId = ZoneId.systemDefault()): List<IcsEvent> {
    // long lines are folded: a line that starts with a space goes on from the one before
    val lines = ArrayList<String>()
    for (raw in text.removePrefix("﻿").split("\r\n", "\n", "\r")) {
        if ((raw.startsWith(" ") || raw.startsWith("\t")) && lines.isNotEmpty()) lines[lines.size - 1] = lines.last() + raw.substring(1)
        else if (raw.isNotBlank()) lines += raw
    }
    val zones = HashMap<String, List<Observance>>()
    val events = ArrayList<List<Prop>>()
    val alarms = HashMap<List<Prop>, Int>()
    var block: ArrayList<Prop>? = null            // the VEVENT being read
    var tzid: String? = null; var tzParts = ArrayList<Observance>(); var part: ArrayList<Prop>? = null
    var inZone = false; var inAlarm = false; var trigger: Int? = null
    for (line in lines) {
        val p = prop(line) ?: continue
        val v = p.value.trim().uppercase()
        when {
            p.name == "BEGIN" && v == "VTIMEZONE" -> { inZone = true; tzid = null; tzParts = ArrayList() }
            p.name == "END" && v == "VTIMEZONE" -> { inZone = false; tzid?.let { if (tzParts.isNotEmpty()) zones[it] = tzParts } }
            inZone && p.name == "BEGIN" -> part = ArrayList()
            inZone && p.name == "END" -> { part?.let { observance(it) }?.let { tzParts += it }; part = null }
            inZone && part != null -> part.add(p)
            inZone && p.name == "TZID" -> tzid = p.value.trim()
            p.name == "BEGIN" && v == "VEVENT" -> { block = ArrayList(); trigger = null }
            p.name == "END" && v == "VEVENT" -> { block?.let { b -> events += b; trigger?.let { alarms[b] = it } }; block = null }
            block != null && p.name == "BEGIN" && v == "VALARM" -> inAlarm = true
            block != null && p.name == "END" && v == "VALARM" -> inAlarm = false
            // the first reminder counted from the start, in minutes before it
            block != null && inAlarm -> if (p.name == "TRIGGER" && trigger == null && p.params["RELATED"]?.uppercase() != "END" && p.params["VALUE"]?.uppercase() != "DATE-TIME")
                duration(p.value)?.let { trigger = (-it.toMinutes()).toInt().coerceAtLeast(0) }
            block != null -> block.add(p)
        }
    }

    /** A date or a time of the file: the day for a whole day, else the hour it is in [zone]. */
    fun moment(p: Prop): Pair<LocalDateTime, Boolean>? = runCatching {
        val v = p.value.trim()
        if (p.params["VALUE"]?.uppercase() == "DATE" || v.length == 8) return@runCatching LocalDate.parse(v.take(8), DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay() to true
        val local = LocalDateTime.parse(v.removeSuffix("Z").take(15), STAMP)
        val id = p.params["TZID"]
        val instant: Instant? = when {
            v.endsWith("Z") -> local.toInstant(ZoneOffset.UTC)
            id == null -> null
            else -> runCatching { local.atZone(ZoneId.of(id)).toInstant() }.getOrNull() ?: zones[id]?.let { local.toInstant(offsetAt(it, local)) }
        }
        (instant?.atZone(zone)?.toLocalDateTime() ?: local) to false
    }.getOrNull()

    class Read(val event: IcsEvent, val recurrence: Pair<LocalDateTime, Boolean>?, val cancelled: Boolean, val skipped: ArrayList<String>)

    fun stamp(m: Pair<LocalDateTime, Boolean>): String =
        if (m.second) m.first.format(STAMP) + "Z" else m.first.atZone(zone).withZoneSameInstant(ZoneOffset.UTC).format(UTC_STAMP)

    val read = events.mapNotNull { b ->
        fun one(name: String) = b.firstOrNull { it.name == name }
        val (start, allDay) = one("DTSTART")?.let { moment(it) } ?: return@mapNotNull null
        val length = one("DURATION")?.let { duration(it.value) }
        var end = one("DTEND")?.let { moment(it) }?.first ?: length?.let { start.plus(it) }
        end = if (allDay) {
            // a file names the day after the last one; the form holds the last day itself
            val last = (end ?: start.plusDays(1)).toLocalDate().minusDays(1)
            (if (last.isBefore(start.toLocalDate())) start.toLocalDate() else last).atStartOfDay()
        } else if (end == null || !end.isAfter(start)) start.plusHours(1) else end
        val rule = one("RRULE")?.value?.trim().orEmpty()
        val skipped = ArrayList<String>()
        for (x in b.filter { it.name == "EXDATE" }) for (v in x.value.split(",")) moment(Prop("EXDATE", x.params, v))?.let { skipped += stamp(it) }
        val details = EventDetails(calendarId = 0L, title = unescape(one("SUMMARY")?.value.orEmpty()), allDay = allDay, start = start, end = end,
            location = unescape(one("LOCATION")?.value.orEmpty()), description = unescape(one("DESCRIPTION")?.value.orEmpty()),
            reminderMinutes = alarms[b], repeat = repeatOf(rule), rrule = rule)
        Read(IcsEvent(details, null, one("UID")?.value?.trim().orEmpty()), one("RECURRENCE-ID")?.let { moment(it) },
            one("STATUS")?.value?.trim()?.uppercase() == "CANCELLED", skipped)
    }
    // an occurrence changed or cancelled on its own: its series skips that date
    val series = read.filter { it.recurrence == null && it.event.uid.isNotEmpty() }.associateBy { it.event.uid }
    for (r in read) r.recurrence?.let { series[r.event.uid]?.skipped?.add(stamp(it)) }
    return read.filter { !it.cancelled }
        .map { r -> r.event.copy(exdate = r.skipped.takeIf { it.isNotEmpty() && r.event.details.repeat.isNotEmpty() }?.distinct()?.joinToString(",")) }
        .sortedBy { it.details.start }
}

/** "PT15M", "-P1D", "P1W": a length, negative when it counts back. */
private fun duration(value: String): Duration? {
    val m = Regex("([+-])?P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?").matchEntire(value.trim().uppercase()) ?: return null
    val (sign, w, d, h, mi, s) = m.destructured
    val seconds = (w.toLongOrNull() ?: 0) * 7 * 86400 + (d.toLongOrNull() ?: 0) * 86400 + (h.toLongOrNull() ?: 0) * 3600 + (mi.toLongOrNull() ?: 0) * 60 + (s.toLongOrNull() ?: 0)
    return Duration.ofSeconds(if (sign == "-") -seconds else seconds)
}

/** Whether a piece of text handed over by another app is a calendar file. */
fun looksLikeIcs(text: String): Boolean = text.contains("BEGIN:VCALENDAR", ignoreCase = true) || text.contains("BEGIN:VEVENT", ignoreCase = true)
