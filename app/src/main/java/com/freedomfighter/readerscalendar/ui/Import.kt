package com.freedomfighter.readerscalendar.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.freedomfighter.readerscalendar.App
import com.freedomfighter.readerscalendar.R
import com.freedomfighter.readerscalendar.data.CalendarInfo
import com.freedomfighter.readerscalendar.data.EventDetails
import com.freedomfighter.readerscalendar.data.IcsEvent
import com.freedomfighter.readerscalendar.data.forAnEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter

// ---------------------------------------------------------------------------------------------
// A calendar file (.ics) opened from the files, a mail or the browser: its event as a page, or
// its events as a list, each one tap away from the form that adds it to a calendar.
// ---------------------------------------------------------------------------------------------

private fun dateLine(e: EventDetails): String =
    if (e.start.toLocalDate() == e.end.toLocalDate()) e.start.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy")).lowercase()
    else e.start.format(DateTimeFormatter.ofPattern("d MMM")).lowercase() + " – " + e.end.format(DateTimeFormatter.ofPattern("d MMM yyyy")).lowercase()

/** The day of a line in the list: short, with the year when it is not this one. */
private fun shortDate(e: EventDetails): String {
    val year = if (e.start.year != java.time.LocalDate.now().year) " yyyy" else ""
    val first = e.start.format(DateTimeFormatter.ofPattern("EEE d MMM$year")).lowercase()
    return if (e.start.toLocalDate() == e.end.toLocalDate()) first else first + " – " + e.end.format(DateTimeFormatter.ofPattern("d MMM$year")).lowercase()
}

@Composable
fun ImportScreen(nav: Nav, app: App, events: List<IcsEvent>) {
    BackHandler { nav.pop() }
    val choose = remember { mutableStateOf<String?>(null) }      // "calendar" | "calendarAll": where they all go
    val error = remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Page {
        Column(Modifier.fillMaxSize()) {
            ScreenTitle(stringResource(R.string.import_title), onBack = { nav.pop() })
            when (events.size) {
                0 -> Small(stringResource(R.string.import_empty), Modifier.padding(horizontal = rowPadH, vertical = rowPadV), maxLines = 4)
                1 -> ImportedEvent(nav, app, events[0])
                else -> ImportedList(nav, app, events, choose, error)
            }
        }
        if (choose.value != null) AddAll(nav, app, events, choose, error, scope)
    }
}

/** One event of the file, as an event's page reads; what is under it adds it. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ImportedEvent(nav: Nav, app: App, event: IcsEvent) {
    val typo = LocalTypo.current
    val colors = LocalColors.current
    val f = timeFmt()
    val e = event.details
    // an event a sync has already brought: the page says where it is
    val held by produceState<CalendarInfo?>(null, event, nav.version) { value = withContext(Dispatchers.IO) { runCatching { app.calendars.holding(e) }.getOrNull() } }
    val head: @Composable () -> Unit = {
        T(e.title.ifBlank { stringResource(R.string.untitled) }, size = typo.big * 0.6f, lineHeightMul = 1.15f)
        T(dateLine(e), Modifier.padding(top = 14.dp), size = typo.title)
        T(if (e.allDay) stringResource(R.string.all_day) else e.start.format(f) + " – " + e.end.format(f), size = typo.title)
        if (e.repeat.isNotEmpty()) Small(repeatLabel(e.repeat), Modifier.padding(top = 4.dp))
        e.reminderMinutes?.let { Small(reminderLabel(it), Modifier.padding(top = 2.dp)) }
    }
    val body: @Composable () -> Unit = {
        if (e.location.isNotBlank()) { LinkedText(e.location, size = typo.title, wholeAs = placeUri(e.location)); Rule(Modifier.padding(vertical = 14.dp)) }
        if (e.description.isNotBlank()) LinkedText(e.description, size = typo.title, lineHeightMul = 1.4f)
        if (e.location.isBlank() && e.description.isBlank()) Small("—", color = colors.rule)
    }
    Box(Modifier.weight(1f)) { SelectionContainer {
        if (isLandscape()) Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(0.45f).verticalScroll(rememberScrollState()).padding(horizontal = rowPadH, vertical = 20.dp)) { head() }
            Box(Modifier.width(1.dp).fillMaxHeight().background(colors.rule))
            Column(Modifier.weight(0.55f).verticalScroll(rememberScrollState()).padding(horizontal = rowPadH, vertical = 20.dp)) { body() }
        } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = rowPadH, vertical = 20.dp)) {
            head(); if (e.location.isNotBlank() || e.description.isNotBlank()) Rule(Modifier.padding(vertical = 14.dp)); body()
        }
    } }
    Rule()
    held?.let { Small(stringResource(R.string.import_already, it.name), Modifier.padding(horizontal = rowPadH).padding(top = 12.dp), maxLines = 2) }
    TextRow(stringResource(R.string.import_add), inverted = held == null, size = typo.title) { nav.push(Screen.Edit(0L, draft = event)) }
    Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
}

/** Several events in one file: each opens as a page; the last line adds them all to one calendar. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ImportedList(nav: Nav, app: App, events: List<IcsEvent>, choose: MutableState<String?>, error: MutableState<String?>) {
    val context = LocalContext.current
    val settings by app.prefs.settings.collectAsState()
    val typo = LocalTypo.current
    val f = timeFmt()
    val allDay = stringResource(R.string.all_day)
    val calendars by produceState<List<CalendarInfo>>(emptyList(), settings.hiddenCalendars) { value = withContext(Dispatchers.IO) { app.calendars.calendars().forAnEvent(settings.hiddenCalendars) } }
    // those a calendar already holds — from a sync, or added a moment ago — say so
    val held by produceState<List<CalendarInfo?>>(emptyList(), events, nav.version) {
        value = withContext(Dispatchers.IO) { runCatching { app.calendars.holding(events.map { it.details }) }.getOrDefault(emptyList()) }
    }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
        itemsIndexed(events) { i, ev ->
            val e = ev.details
            val there = held.getOrNull(i)
            // one line: where it already is comes first, the part a long line would lose
            TextRow(e.title.ifBlank { stringResource(R.string.untitled) }, size = typo.title,
                secondary = (there?.let { stringResource(R.string.import_already, it.name) + " · " } ?: "") + shortDate(e) + " · " + (if (e.allDay) allDay else e.start.format(f) + " – " + e.end.format(f))) {
                nav.push(Screen.Import(listOf(ev)))
            }
        }
    }
    Rule()
    error.value?.let { Small(it, Modifier.padding(horizontal = rowPadH, vertical = 8.dp), color = LocalColors.current.fg) }
    // nothing left to add once a calendar holds them all
    if (held.size == events.size && held.all { it != null }) { Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars)); return }
    // a long file takes a moment to write
    if (choose.value == "working") { Small("…", Modifier.padding(horizontal = rowPadH, vertical = rowPadV)); Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars)); return }
    TextRow(stringResource(R.string.import_add_all), inverted = true, size = typo.title) { if (calendars.isNotEmpty()) choose.value = "calendar" else error.value = context.getString(R.string.read_only) }
    Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
}

/** The calendar they all go to, then each one written; those a calendar already holds are left alone. */
@Composable
private fun AddAll(nav: Nav, app: App, events: List<IcsEvent>, choose: MutableState<String?>, error: MutableState<String?>, scope: CoroutineScope) {
    val context = LocalContext.current
    val settings by app.prefs.settings.collectAsState()
    val calendars by produceState<List<CalendarInfo>>(emptyList(), settings.hiddenCalendars) { value = withContext(Dispatchers.IO) { app.calendars.calendars().forAnEvent(settings.hiddenCalendars) } }
    if (calendars.isEmpty() || choose.value == "working") return
    CalendarMenu(calendars, settings.hiddenCalendars, settings.defaultCalendar, all = choose.value == "calendarAll", onMore = { choose.value = "calendarAll" }, onPick = { calendar ->
        // each one as the form would write it: the usual reminder when the file names none
        val reminder = settings.defaultReminderMinutes.takeIf { it >= 0 }
        scope.launch {
            choose.value = "working"
            val added = ArrayList<EventDetails>()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val held = app.calendars.holding(events.map { it.details })
                    events.forEachIndexed { i, ev ->
                        if (held[i] != null) return@forEachIndexed
                        val e = ev.details.copy(calendarId = calendar, reminderMinutes = ev.details.reminderMinutes ?: reminder)
                        app.calendars.save(e, ev.exdate?.takeIf { e.repeat.isNotEmpty() }); added += e
                    }
                }
            }
            choose.value = null
            error.value = result.exceptionOrNull()?.let { saveFailed(context, it) }
            nav.version++
            if (result.isSuccess && nav.current is Screen.Import) { nav.pop(); nav.show(added.firstOrNull() ?: events.first().details, settings.weekStartsMonday) }
        }
    }, onDismiss = { if (choose.value != "working") choose.value = null })
}
