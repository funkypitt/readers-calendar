package com.freedomfighter.readerscalendar

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.freedomfighter.readerscalendar.ui.AgendaScreen
import com.freedomfighter.readerscalendar.ui.CalendarsScreen
import com.freedomfighter.readerscalendar.ui.DayScreen
import com.freedomfighter.readerscalendar.ui.EditScreen
import com.freedomfighter.readerscalendar.ui.EventScreen
import com.freedomfighter.readerscalendar.ui.LocalColors
import com.freedomfighter.readerscalendar.ui.MonthScreen
import com.freedomfighter.readerscalendar.ui.Nav
import com.freedomfighter.readerscalendar.ui.ReaderTheme
import com.freedomfighter.readerscalendar.ui.Screen
import com.freedomfighter.readerscalendar.ui.SettingsScreen
import com.freedomfighter.readerscalendar.ui.weekStart
import com.freedomfighter.readerscalendar.data.DefaultView
import com.freedomfighter.readerscalendar.data.looksLikeIcs
import com.freedomfighter.readerscalendar.data.parseIcs
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    private val nav = Nav()
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { nav.version++ }

    private var microphoneAnswer: ((Boolean) -> Unit)? = null
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> microphoneAnswer?.invoke(granted); microphoneAnswer = null }

    /** [then] with the microphone allowed or not: asked the first time a dictation is started, never before. */
    fun withMicrophone(then: (Boolean) -> Unit) {
        if (androidx.core.content.ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) { then(true); return }
        microphoneAnswer = then; microphone.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun askPermission() = permission.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val app = application as App
        if (!app.calendars.hasPermission()) askPermission()
        handle(intent, restored = savedInstanceState != null)
        // A cold start lands on the chosen view (the week unless set otherwise); the agenda
        // stays underneath as the root, one back away.
        if (savedInstanceState == null && nav.stack.size == 1) pushDefaultView(LocalDate.now())
        setContent {
            val settings by app.prefs.settings.collectAsState()
            ReaderTheme(settings) {
                Bars()
                when (val s = nav.current) {
                    Screen.Agenda -> AgendaScreen(nav, app)
                    is Screen.Month -> MonthScreen(nav, app, s.month)
                    is Screen.Week -> com.freedomfighter.readerscalendar.ui.WeekScreen(nav, app, s.start, s.workdays)
                    is Screen.Day -> DayScreen(nav, app, s.date)
                    is Screen.Event -> key(s.id, s.begin) { EventScreen(nav, app, s.id, s.begin) }
                    is Screen.Edit -> EditScreen(nav, app, s.id, s.date, s.time, s.begin, s.scope, s.draft)
                    is Screen.Import -> key(s.events) { com.freedomfighter.readerscalendar.ui.ImportScreen(nav, app, s.events) }
                    Screen.Calendars -> CalendarsScreen(nav, app)
                    Screen.Settings -> SettingsScreen(nav, app)
                    Screen.Assistant -> com.freedomfighter.readerscalendar.ui.AssistantScreen(nav, app)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent) }

    /** What the sync apps write while the app is open shows at once: a sync writes many rows, the
     *  views re-read once it has been quiet for half a second. */
    private val handler = Handler(Looper.getMainLooper())
    private val reread = Runnable { nav.version++ }
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) { handler.removeCallbacks(reread); handler.postDelayed(reread, 500) }
    }

    override fun onResume() {
        super.onResume()
        nav.version++
        if ((application as App).calendars.hasPermission()) runCatching { contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer) }
    }

    override fun onPause() {
        super.onPause()
        runCatching { contentResolver.unregisterContentObserver(observer) }
        handler.removeCallbacks(reread)
        com.freedomfighter.readerscalendar.widget.CalendarWidgets.refresh(this)
    }

    /** The view chosen in the settings (the week unless set otherwise), over the agenda root. */
    private fun pushDefaultView(date: LocalDate) {
        val settings = (application as App).prefs.settings.value
        when (settings.defaultView) {
            DefaultView.WEEK -> nav.push(Screen.Week(weekStart(date, settings.weekStartsMonday)))
            DefaultView.WORKDAYS -> nav.push(Screen.Week(weekStart(date, true), workdays = true))
            DefaultView.DAY -> nav.push(Screen.Day(date))
            DefaultView.MONTH -> nav.push(Screen.Month(java.time.YearMonth.from(date)))
            DefaultView.AGENDA -> {}
        }
    }

    /**
     * The calendar file (.ics) another app hands over — opened from the files, a mail, the browser,
     * or shared —, as text; null when the intent brings none. Read at once: the permission to read
     * it only lasts as long as this intent.
     */
    private fun calendarFile(intent: Intent?): String? {
        intent ?: return null
        val shared = intent.action == Intent.ACTION_SEND
        if (!shared && intent.action != Intent.ACTION_VIEW) return null
        @Suppress("DEPRECATION") val uri = if (shared) intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM) else intent.data
        if (uri == null) return if (shared) intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { looksLikeIcs(it) } else null
        if (uri.authority == CalendarContract.AUTHORITY) return null
        // a calendar file is small; one that is not is cut short rather than read whole
        return runCatching { contentResolver.openInputStream(uri)?.use { String(it.readNBytesCompat(4_000_000), Charsets.UTF_8) } }.getOrNull() ?: ""
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16384)
        while (out.size() < max) { val n = read(buf, 0, minOf(buf.size, max - out.size())); if (n < 0) break; out.write(buf, 0, n) }
        return out.toByteArray()
    }

    /** content://com.android.calendar/time/<millis> → that day; /events/<id> → the event; INSERT → new event; a calendar file → its events. */
    private fun handle(intent: Intent?, restored: Boolean = false) {
        val data = intent?.data
        // (an activity brought back by the system is handed its first intent again; the file of
        // that one can no longer be read, and is not announced as unreadable)
        val file = calendarFile(intent)?.takeUnless { restored && it.isEmpty() }
        when {
            // a calendar file: its events, over the chosen view on the first one's day — where it shows once added
            file != null -> {
                val events = runCatching { parseIcs(file) }.getOrDefault(emptyList())
                nav.home(); pushDefaultView(events.firstOrNull()?.details?.start?.toLocalDate() ?: LocalDate.now()); nav.push(Screen.Import(events))
            }
            // a new event asked from outside: once saved, it shows in the chosen view
            intent?.action == Intent.ACTION_INSERT -> { nav.home(); pushDefaultView(LocalDate.now()); nav.push(Screen.Edit(0L)) }
            // an event opened from a widget or a launcher tile: back leads to the chosen view, on the event's day
            data != null && data.path?.startsWith("/events/") == true -> runCatching { ContentUris.parseId(data) }.getOrNull()?.let {
                val begin = intent.getLongExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0L)
                nav.home()
                pushDefaultView(if (begin > 0L) Instant.ofEpochMilli(begin).atZone(ZoneId.systemDefault()).toLocalDate() else LocalDate.now())
                nav.push(Screen.Event(it, begin))
            }
            data != null && data.path?.startsWith("/time") == true -> {
                val millis = data.lastPathSegment?.toLongOrNull()
                val date = if (millis != null) Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate() else LocalDate.now()
                nav.home(); if (date != LocalDate.now()) nav.push(Screen.Day(date))
            }
        }
        intent?.action = null
    }
}

@Composable
private fun Bars() {
    val view = LocalView.current
    val colors = LocalColors.current
    LaunchedEffect(colors.isDark) {
        val window = (view.context as? ComponentActivity)?.window ?: return@LaunchedEffect
        WindowInsetsControllerCompat(window, view).apply { isAppearanceLightStatusBars = !colors.isDark; isAppearanceLightNavigationBars = !colors.isDark }
    }
}
