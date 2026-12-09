package com.freedomfighter.readerscalendar

import android.app.Application
import com.freedomfighter.readerscalendar.data.CalendarStore
import com.freedomfighter.readerscalendar.data.Prefs

class App : Application() {
    lateinit var prefs: Prefs
    lateinit var calendars: CalendarStore
    /** The assistant: its key and model, its conversation, its dictation. */
    lateinit var assistant: AssistantPrefs
    val session by lazy { AssistantSession(this) }
    val dictation by lazy { Dictation(this) }
    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        calendars = CalendarStore(this)
        assistant = AssistantPrefs(this)
    }
}
