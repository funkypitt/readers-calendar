package com.freedomfighter.readerscalendar

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.net.Uri
import android.provider.OpenableColumns
import com.freedomfighter.readers.speech.audio.Pcm
import com.freedomfighter.readers.speech.share.ModelFiles
import com.freedomfighter.readers.speech.audio.Resample
import com.freedomfighter.readers.speech.whisper.Language
import com.freedomfighter.readers.speech.whisper.Model
import com.freedomfighter.readers.speech.whisper.Models
import com.freedomfighter.readers.speech.whisper.Prompts
import com.freedomfighter.readers.speech.whisper.Vad
import com.freedomfighter.readers.speech.whisper.WhisperSession
import com.freedomfighter.readerscalendar.data.AssistantHost
import com.freedomfighter.readerscalendar.data.AssistantSpec
import com.freedomfighter.readerscalendar.data.AssistantTools
import com.freedomfighter.readerscalendar.data.ClaudeApi
import com.freedomfighter.readerscalendar.data.Done
import com.freedomfighter.readerscalendar.data.HttpReply
import com.freedomfighter.readerscalendar.data.Proposal
import com.freedomfighter.readerscalendar.data.StoreBook
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * What the assistant keeps: the user's Anthropic API key and the model it answers with. In a file
 * of its own, left out of the phone's backups (see res/xml/backup_rules.xml): a key is not a setting.
 */
class AssistantPrefs(context: Context) {
    private val sp = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)
    /** An option: off until the settings turn it on. */
    var enabled by mutableStateOf(sp.getBoolean("enabled", false)); private set
    var key by mutableStateOf(sp.getString("key", "") ?: ""); private set
    var model by mutableStateOf(sp.getString("model", null)?.takeIf { it in AssistantSpec.MODELS } ?: "opus"); private set
    fun saveEnabled(on: Boolean) { enabled = on; sp.edit().putBoolean("enabled", on).apply() }
    fun saveKey(k: String) { key = k.trim(); sp.edit().putString("key", key).apply() }
    fun saveModel(m: String) { model = m; sp.edit().putString("model", m).apply() }
}

/** One line of the conversation. */
sealed class Line {
    class Asked(val text: String) : Line()
    class Answer(val text: String) : Line()
    /** Something that went wrong, already worded for the reader. */
    class Problem(val text: String) : Line()
    class Written(val done: Done) : Line()
    /** A change or a deletion put to the user; [yes] is null while it waits. */
    class Question(val proposal: Proposal) : Line() { var yes by mutableStateOf<Boolean?>(null) }
}

/**
 * The conversation with the assistant. It belongs to the app, not to the screen: an answer on its
 * way is not lost by a turn of the phone or a look at the calendar.
 */
class AssistantSession(private val app: App) : AssistantHost {
    val lines = mutableStateListOf<Line>()
    var busy by mutableStateOf(false); private set
    /** The question waiting for the user's yes or no. */
    var pending by mutableStateOf<Line.Question?>(null); private set
    /** What the assistant asked to show, done when the user leaves its screen. */
    var toShow by mutableStateOf<Pair<LocalDate, String>?>(null)
    /** Bumped by every write, so that the views underneath read again. */
    var written by mutableIntStateOf(0); private set

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val messages = ArrayList<JsonObject>()
    private var tools = AssistantTools(StoreBook(app.calendars), this)
    private var job: Job? = null
    private var answer: CompletableDeferred<Boolean>? = null
    private var yesToTheRest = false
    private val api = ClaudeApi(::post)

    fun send(text: String) {
        val said = text.trim()
        if (said.isEmpty() || busy) return
        lines += Line.Asked(said)
        val key = app.assistant.key
        if (key.isBlank()) { lines += Line.Problem(app.getString(R.string.assistant_no_key)); return }
        busy = true; yesToTheRest = false
        val settings = app.prefs.settings.value
        val prompt = AssistantSpec.context(LocalDateTime.now(), ZoneId.systemDefault(), settings.weekStartsMonday) + "\n" + said
        job = scope.launch {
            val out = try {
                withContext(Dispatchers.IO) { api.ask(key, app.assistant.model, messages, prompt, { name, args -> tools.call(name, args) }) }
            } catch (e: kotlinx.coroutines.CancellationException) { null }
            busy = false; refusePending()
            when (out?.kind) {
                null, "stopped" -> { out?.text?.takeIf { it.isNotEmpty() }?.let { lines += Line.Answer(it) }; lines += Line.Problem(app.getString(R.string.assistant_stopped)) }
                "" -> lines += Line.Answer(out.text.ifEmpty { "—" })
                "no-key" -> lines += Line.Problem(app.getString(R.string.assistant_no_key))
                "refusal" -> lines += Line.Problem(app.getString(R.string.assistant_refusal))
                "login" -> lines += Line.Problem(app.getString(R.string.assistant_login))
                "network" -> lines += Line.Problem(app.getString(R.string.assistant_network, out.detail))
                else -> lines += Line.Problem(app.getString(R.string.assistant_unavailable, out.detail))
            }
        }
    }

    fun stop() { job?.cancel(); refusePending() }

    fun newConversation() {
        stop(); busy = false
        lines.clear(); messages.clear()
        tools = AssistantTools(StoreBook(app.calendars), this)
    }

    /** The user's answer to [pending]; [rest]: yes to everything else this instruction changes. */
    fun answer(yes: Boolean, rest: Boolean = false) {
        if (rest) yesToTheRest = true
        pending?.yes = yes; pending = null
        answer?.complete(yes); answer = null
    }

    private fun refusePending() { if (pending != null) answer(false) }

    private fun post(headers: Map<String, String>, body: String): HttpReply {
        val c = URL(AssistantSpec.API_URL).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15_000; c.readTimeout = 600_000
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = c.responseCode
            val text = (if (status >= 400) c.errorStream else c.inputStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            return HttpReply(status, text)
        } finally { c.disconnect() }
    }

    // ---- what the tools ask of the screen

    override val hiddenCalendars: Set<Long> get() = app.prefs.settings.value.hiddenCalendars
    override val defaultCalendar: Long get() = app.prefs.settings.value.defaultCalendar
    override val defaultReminder: Int get() = app.prefs.settings.value.defaultReminderMinutes

    override fun whenText(start: LocalDateTime, end: LocalDateTime, allDay: Boolean): String {
        val day = DateTimeFormatter.ofPattern("EEE d MMM yyyy"); val hour = DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(app)) "HH:mm" else "h:mm a")
        return when {
            allDay && end.toLocalDate() == start.toLocalDate() -> start.format(day).lowercase() + " · " + app.getString(R.string.all_day)
            allDay -> start.format(day).lowercase() + " – " + end.format(day).lowercase()
            end.toLocalDate() == start.toLocalDate() -> start.format(day).lowercase() + " · " + start.format(hour) + " – " + end.format(hour)
            else -> start.format(day).lowercase() + " " + start.format(hour) + " – " + end.format(day).lowercase() + " " + end.format(hour)
        }
    }

    override fun reminderText(minutes: Int?): String = when (minutes) {
        null -> app.getString(R.string.reminder_none); 0 -> app.getString(R.string.reminder_at_time)
        in 1..59 -> app.resources.getQuantityString(R.plurals.reminder_minutes, minutes, minutes)
        in 60..1439 -> app.resources.getQuantityString(R.plurals.reminder_hours, minutes / 60, minutes / 60)
        else -> app.resources.getQuantityString(R.plurals.reminder_days, minutes / 1440, minutes / 1440)
    }

    override fun repeatText(rule: String): String = when (rule) {
        "" -> app.getString(R.string.repeat_none)
        "FREQ=DAILY" -> app.getString(R.string.repeat_daily); "FREQ=WEEKLY" -> app.getString(R.string.repeat_weekly)
        "FREQ=MONTHLY" -> app.getString(R.string.repeat_monthly); "FREQ=YEARLY" -> app.getString(R.string.repeat_yearly)
        else -> rule
    }

    override suspend fun confirm(p: Proposal): Boolean = withContext(Dispatchers.Main) {
        val q = Line.Question(p)
        lines += q
        if (yesToTheRest) { q.yes = true; return@withContext true }
        val d = CompletableDeferred<Boolean>()
        answer = d; pending = q
        try { d.await() } finally { if (pending === q) { pending = null; if (q.yes == null) q.yes = false } }
    }

    override fun did(d: Done) { scope.launch { lines += Line.Written(d); written++ } }
    override fun show(date: LocalDate, view: String) { scope.launch { toShow = date to view } }
}

/**
 * Dictation of an instruction: a few seconds of voice, kept in memory, written down on the phone
 * by whisper.cpp (the module the other Reader's apps share, and their models when one of them has
 * already fetched one). The sound goes nowhere and is forgotten once written.
 */
class Dictation(private val app: App) {
    var recording by mutableStateOf(false); private set
    var elapsedMs by mutableLongStateOf(0L); private set
    /** "" | "model" | "write". */
    var phase by mutableStateOf(""); private set
    var percent by mutableIntStateOf(0); private set
    /** Said once under the field: nothing heard, or what went wrong. */
    var message by mutableStateOf("")
    /** The language the last dictation was heard in. */
    var language by mutableStateOf(""); private set
    /** A dictation is waiting for a model nobody has: the screen asks before fetching it. */
    var needsModel by mutableStateOf(false); private set

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var recorder: AudioRecord? = null
    private var reader: Thread? = null
    private val on = AtomicBoolean(false)
    private var rate = 16_000
    private val chunks = ArrayList<ShortArray>()
    private var waiting: FloatArray? = null
    private var deliver: (String) -> Unit = {}

    val model: Model get() = if (!Models.isDownloaded(app, Models.NORMAL) && Models.isDownloaded(app, Models.HIGH)) Models.HIGH else Models.NORMAL

    @SuppressLint("MissingPermission")
    fun start() {
        if (recording || phase.isNotEmpty()) return
        message = ""; needsModel = false; waiting = null
        // 16 kHz is what whisper reads; a phone that refuses it records at 48 kHz, resampled later.
        val made = listOf(16_000, 48_000).firstNotNullOfOrNull { r ->
            val min = AudioRecord.getMinBufferSize(r, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) return@firstNotNullOfOrNull null
            val rec = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, r, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, r)) }.getOrNull()
            if (rec?.state == AudioRecord.STATE_INITIALIZED) rec to r else { rec?.release(); null }
        }
        if (made == null) { message = app.getString(R.string.assistant_no_mic); return }
        val rec = made.first; rate = made.second
        synchronized(chunks) { chunks.clear() }
        recorder = rec; on.set(true); recording = true; elapsedMs = 0L
        val began = SystemClock.elapsedRealtime()
        rec.startRecording()
        reader = Thread {
            val buf = ShortArray(rate / 10)
            while (on.get()) {
                val n = rec.read(buf, 0, buf.size)
                if (n < 0) break
                if (n > 0) synchronized(chunks) { chunks += buf.copyOf(n) }
            }
        }.apply { start() }
        scope.launch {
            while (isActive && on.get()) {
                elapsedMs = SystemClock.elapsedRealtime() - began
                // an instruction is a sentence or two: a microphone left open is closed
                if (elapsedMs > MAX_MS) { stop(deliver); break }
                delay(250)
            }
        }
    }

    /** Ends the recording and writes it down; [heard] gets the words. */
    fun stop(heard: (String) -> Unit) {
        val rec = recorder ?: return
        deliver = heard
        on.set(false)
        runCatching { reader?.join(2_000) }
        runCatching { rec.stop() }; runCatching { rec.release() }
        recorder = null; reader = null; recording = false
        val all = synchronized(chunks) { val n = chunks.sumOf { it.size }; val out = FloatArray(n); var i = 0; chunks.forEach { c -> c.forEach { out[i++] = it / 32768f } }; chunks.clear(); out }
        if (all.size < rate / 2) return            // a tap by mistake
        val pcm = if (rate == 16_000) all else Resample.to(Pcm(all, rate), 16_000).samples
        if (!Models.isDownloaded(app, model)) { waiting = pcm; needsModel = true; return }
        write(pcm)
    }

    /** The user's yes to fetching the model: it is fetched, then the dictation that waited is written. */
    fun fetchModel() {
        val pcm = waiting ?: return
        needsModel = false; phase = "model"; percent = 0
        scope.launch {
            val failed = withContext(Dispatchers.IO) { runCatching { Models.download(app, Models.NORMAL, onProgress = { percent = it.coerceIn(0, 100) }) }.exceptionOrNull() }
            phase = ""
            if (failed != null || !Models.isDownloaded(app, Models.NORMAL)) { message = app.getString(R.string.assistant_dictation_failed, failed?.message ?: "?"); needsModel = true; return@launch }
            waiting = null
            write(pcm)
        }
    }

    fun forget() { waiting = null; needsModel = false }

    /** Import a local Whisper `.bin` file and resume any waiting dictation. */
    fun importWhisperModel(ctx: Context, uri: Uri): String? {
        val allowed = setOf(Models.NORMAL.file, Models.HIGH.file)
        val allSlots = listOf(Models.NORMAL.file, Models.HIGH.file, "qwen2.5-3b-instruct-q4_k_m.gguf", "gemma-3-4b-it-Q4_K_M.gguf")
        val preExisting = allSlots.filter { ModelFiles.own(ctx, it).isFile }.toSet()
        val hint = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        val slot = ModelFiles.importLocalUri(ctx, uri, hint) ?: return null
        if (slot !in allowed) {
            if (slot !in preExisting) {
                ModelFiles.own(ctx, slot).delete()
                ModelFiles.refresh()
            }
            return null
        }
        return slot
    }

    fun resumeWaitingIfModelReady() {
        val pcm = waiting ?: return
        if (!Models.isDownloaded(app, model)) return
        needsModel = false
        waiting = null
        write(pcm)
    }

    private fun write(pcm: FloatArray) {
        phase = "write"; percent = 0
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    val handle = Models.open(app, model) ?: error("no model")
                    handle.use {
                        WhisperSession(handle.path, Vad.modelPath(app)).use { session ->
                            // the language first, found by listening: left to itself whisper may answer with a translation
                            val lang = Language.detect(session, pcm)?.language
                            val segments = session.run(pcm, lang, Prompts.style(lang)) { percent = it.coerceIn(0, 99) } ?: emptyList()
                            segments.joinToString(" ") { it.text.trim() }.trim() to (lang ?: session.language().takeIf { it.isNotBlank() && it != "auto" }.orEmpty())
                        }
                    }
                }
            }
            phase = ""
            result.onSuccess { (text, lang) ->
                language = lang
                if (text.isBlank() || Regex("^[\\[(].*[\\])]$").matches(text)) message = app.getString(R.string.assistant_no_speech) else deliver(text)
            }.onFailure { message = app.getString(R.string.assistant_dictation_failed, it.message ?: it.javaClass.simpleName) }
        }
    }

    companion object { private const val MAX_MS = 120_000L }
}
