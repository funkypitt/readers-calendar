package com.freedomfighter.readerscalendar.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.freedomfighter.readerscalendar.App
import com.freedomfighter.readerscalendar.Line
import com.freedomfighter.readerscalendar.MainActivity
import com.freedomfighter.readerscalendar.R
import com.freedomfighter.readerscalendar.data.Field
import com.freedomfighter.readerscalendar.data.Proposal
import com.freedomfighter.readerscalendar.data.Scope
import java.time.YearMonth

/**
 * The assistant: an instruction typed or dictated — "dentist Thursday at 2 pm", "what do I have
 * next week?", "move the dentist to Friday" — carried out on the calendars by Claude. Everything
 * it creates is listed; every change and every deletion is shown here first and waits for a yes.
 */
@Composable
fun AssistantScreen(nav: Nav, app: App) {
    val session = app.session
    val dictation = app.dictation
    val colors = LocalColors.current
    val typo = LocalTypo.current
    val activity = androidx.compose.ui.platform.LocalContext.current as? MainActivity
    val context = androidx.compose.ui.platform.LocalContext.current
    val uiScope = rememberCoroutineScope()
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        dictation.message = context.getString(R.string.importing_local_model)
        uiScope.launch {
            val slot = withContext(Dispatchers.IO) { dictation.importWhisperModel(context, uri) }
            if (slot != null) {
                dictation.message = context.getString(R.string.local_model_imported, slot)
                dictation.resumeWaitingIfModelReady()
            } else {
                dictation.message = context.getString(R.string.local_model_unrecognised)
            }
        }
    }
    var text by rememberSaveable { mutableStateOf("") }
    var askKey by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()

    fun leave() {
        if (dictation.recording) dictation.stop { }
        dictation.forget()
        nav.pop()
        // what the assistant was asked to show, now that its page is closed
        session.toShow?.let { (date, view) ->
            session.toShow = null
            val monday = app.prefs.settings.value.weekStartsMonday
            when (view) {
                "day" -> nav.push(Screen.Day(date)); "month" -> nav.push(Screen.Month(YearMonth.from(date)))
                "agenda" -> if (date == java.time.LocalDate.now()) nav.home() else nav.push(Screen.Day(date))
                else -> nav.push(Screen.Week(weekStart(date, monday)))
            }
        }
    }
    BackHandler { leave() }
    // the views underneath read again after every write; the page follows the conversation down
    LaunchedEffect(session.written) { if (session.written > 0) nav.version++ }
    LaunchedEffect(session.lines.size, session.pending, session.busy, dictation.phase, dictation.needsModel, dictation.message) { scroll.animateScrollTo(scroll.maxValue) }

    fun send() { if (text.isNotBlank() && !session.busy) { session.send(text); text = "" } }
    fun dictate() {
        if (dictation.recording) { dictation.stop { heard -> text = if (text.isBlank()) heard else text.trimEnd() + " " + heard }; return }
        val a = activity ?: return
        a.withMicrophone { granted -> if (granted) dictation.start() else dictation.message = app.getString(R.string.assistant_mic_refused) }
    }

    Page {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars).imePadding()) {
            ScreenTitle(stringResource(R.string.assistant), onBack = { leave() })
            Box(Modifier.weight(1f)) { SelectionContainer {
                Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = rowPadH, vertical = 14.dp)) {
                    Small(stringResource(R.string.assistant_intro), maxLines = 12, align = TextAlign.Start)
                    if (app.assistant.key.isBlank()) T(stringResource(R.string.assistant_enter_key), Modifier.padding(top = 14.dp).noRippleClickable { askKey = true }, size = typo.title, align = TextAlign.Start)
                    session.lines.forEach { line ->
                        when (line) {
                            is Line.Asked -> T("› " + line.text, Modifier.padding(top = 18.dp), size = typo.title, color = colors.dim, align = TextAlign.Start)
                            is Line.Answer -> T(line.text, Modifier.padding(top = 10.dp), size = typo.title, align = TextAlign.Start, lineHeightMul = 1.35f)
                            is Line.Problem -> T(line.text, Modifier.padding(top = 10.dp), size = typo.title, color = colors.dim, align = TextAlign.Start)
                            is Line.Written -> {
                                val verb = stringResource(when (line.done.verb) { "created" -> R.string.assistant_created; "changed" -> R.string.assistant_changed; else -> R.string.assistant_deleted })
                                T("✓ $verb : ${line.done.title}", Modifier.padding(top = 10.dp).noRippleClickable(enabled = line.done.verb != "deleted") { nav.push(Screen.Day(line.done.start.toLocalDate())) }, size = typo.title, align = TextAlign.Start)
                                Small(session.whenText(line.done.start, line.done.end, line.done.allDay), align = TextAlign.Start)
                            }
                            is Line.Question -> Asked(line, session.whenText(line.proposal.start, line.proposal.end, line.proposal.allDay))
                        }
                    }
                    if (session.busy && session.pending == null) Small(stringResource(R.string.assistant_thinking), Modifier.padding(top = 12.dp), align = TextAlign.Start)
                    if (session.lines.isNotEmpty() && !session.busy) Small(stringResource(R.string.assistant_new), Modifier.padding(top = 22.dp).noRippleClickable { session.newConversation() }, color = colors.fg, align = TextAlign.Start)
                }
            } }
            Rule()
            val pending = session.pending
            when {
                // the answer the assistant is waiting for takes the place of the field
                pending != null -> {
                    TextRow(stringResource(R.string.assistant_yes), inverted = true, size = typo.title) { session.answer(true) }
                    TextRow(stringResource(R.string.assistant_yes_rest), size = typo.title) { session.answer(true, rest = true) }
                    TextRow(stringResource(R.string.assistant_no), size = typo.title) { session.answer(false) }
                }
                dictation.needsModel -> {
                    Small(stringResource(R.string.assistant_model_why), Modifier.padding(horizontal = rowPadH).padding(top = 12.dp), maxLines = 6, align = TextAlign.Start)
                    if (dictation.message.isNotEmpty()) Small(dictation.message, Modifier.padding(horizontal = rowPadH).padding(top = 6.dp), maxLines = 4, color = colors.fg, align = TextAlign.Start)
                    TextRow(stringResource(R.string.assistant_model_ask, dictation.model.mb), inverted = true, size = typo.title) { dictation.message = ""; dictation.fetchModel() }
                    TextRow(stringResource(R.string.import_local_model), size = typo.title) { dictation.message = ""; pickModel.launch(arrayOf("*/*")) }
                    TextRow(stringResource(R.string.action_cancel), size = typo.title) { dictation.message = ""; dictation.forget() }
                }
                else -> {
                    val state = when {
                        dictation.recording -> stringResource(R.string.assistant_listening, "%d:%02d".format(dictation.elapsedMs / 60_000, dictation.elapsedMs / 1000 % 60))
                        dictation.phase == "model" -> stringResource(R.string.assistant_downloading, dictation.percent)
                        dictation.phase == "write" -> stringResource(R.string.assistant_writing)
                        dictation.message.isNotEmpty() -> dictation.message
                        else -> null
                    }
                    if (state != null) Small(state, Modifier.padding(horizontal = rowPadH).padding(top = 10.dp), maxLines = 4, align = TextAlign.Start)
                    // the hint is part of the field: a touch anywhere on it brings the keyboard
                    BasicTextField(
                        value = text, onValueChange = { text = it; if (dictation.message.isNotEmpty()) dictation.message = "" },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = rowPadH, vertical = 12.dp).heightIn(max = 160.dp),
                        textStyle = TextStyle(color = colors.fg, fontFamily = typo.family, fontWeight = typo.weight, fontSize = typo.title, lineHeight = typo.title * 1.3f),
                        cursorBrush = SolidColor(colors.fg),
                        decorationBox = { inner -> Box { if (text.isEmpty()) T(stringResource(R.string.assistant_hint), color = colors.dim, size = typo.title, align = TextAlign.Start); inner() } }
                    )
                    Rule()
                    Row(Modifier.fillMaxWidth()) {
                        Box(Modifier.weight(1f)) { Side(end = false) {
                            TextRow(stringResource(if (dictation.recording) R.string.assistant_stop_dictation else R.string.assistant_dictate), size = typo.title, inverted = dictation.recording,
                                onClick = if (dictation.phase.isEmpty()) ({ dictate() }) else null)
                        } }
                        Box(Modifier.weight(1f)) { Side(start = false) {
                            if (session.busy) TextRow(stringResource(R.string.assistant_stop), size = typo.title) { session.stop() }
                            else TextRow(stringResource(R.string.assistant_send), size = typo.title, inverted = text.isNotBlank()) { send() }
                        } }
                    }
                }
            }
        }
        if (askKey) TextPrompt(stringResource(R.string.assistant_key_prompt), app.assistant.key, onDone = { app.assistant.saveKey(it); askKey = false }, onCancel = { askKey = false })
    }
}

/** A change or a deletion as it is put to the user, and then what they answered. */
@Composable
private fun Asked(q: Line.Question, whenText: String) {
    val p: Proposal = q.proposal
    val typo = LocalTypo.current
    val what = stringResource(if (p.delete) R.string.delete else R.string.edit)
    val scope = when (p.scope) { Scope.THIS -> stringResource(R.string.scope_this); Scope.FOLLOWING -> stringResource(R.string.scope_following); Scope.SERIES -> stringResource(R.string.scope_series); null -> null }
    T(what + (scope?.let { " · $it" } ?: "") + " ?", Modifier.padding(top = 14.dp), size = typo.title, align = TextAlign.Start)
    T(p.title, size = typo.title, color = LocalColors.current.dim, align = TextAlign.Start)
    Small(whenText + if (p.calendar.isNotBlank()) " · " + p.calendar else "", maxLines = 3, align = TextAlign.Start)
    p.changes.forEach { c ->
        val label = stringResource(when (c.field) {
            Field.TITLE -> R.string.title_prompt; Field.DAY -> R.string.assistant_when; Field.CALENDAR -> R.string.calendar; Field.LOCATION -> R.string.location
            Field.DESCRIPTION -> R.string.description; Field.REMINDER -> R.string.reminder; Field.REPEAT -> R.string.repeat
        })
        Small("$label : ${c.old.ifBlank { "—" }} → ${c.new.ifBlank { "—" }}", Modifier.padding(top = 4.dp), maxLines = 8, color = LocalColors.current.fg, align = TextAlign.Start)
    }
    q.yes?.let { Small(stringResource(if (it) R.string.assistant_confirmed else R.string.assistant_refused), Modifier.padding(top = 4.dp), align = TextAlign.Start) }
}
