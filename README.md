![Reader's Calendar](docs/banner.png)

# Reader's Calendar

Shows the calendars the phone already syncs (Google, Infomaniak, DAVx5, Nextcloud…) as plain
text: agenda, month, week, workdays, day. No colour codes — an event's calendar is named in
words. No account, and no network use outside the optional assistant. In the family of
[Reader's Launcher](https://github.com/funkypitt/readers-launcher).

## Key points

* New event, one tap from everywhere: the "+ new event" row under every view, a tap on an empty
  slot in a grid, a long press on a day in the month or the agenda. Title first, then day and times.
* Week, workdays and day are time grids with events as solid blocks; swipe sideways for the
  next one, tap a day header for that day. Long press an event and drag it to move it.
* The ⋯ menu is the same everywhere: new event, the views, the calendars, the settings. The app
  opens on the week; settings › "opens on" changes that.
* An event page is live text: a phone number opens the dialer (never dials by itself), an
  address the map, a link the browser. Repetition and reminders are set in the edit form.
* Data stays in the phone's calendar store; your accounts do the syncing. The network is used by
  the assistant alone.
* Assistant (off by default; turned on in the settings, then in the ⋯ menu): type or dictate what to do — "dentist Thursday at 2 pm", "what do I have
  next week?", "move the dentist to Friday" — and Claude does it on your calendars. Every change or
  deletion is shown first and waits for your yes. It needs your own Anthropic API key (settings);
  what you ask and the events read to answer it go to Anthropic. Dictation is written down on the
  phone by Whisper (the `speech/` submodule shared with the other Reader's apps: clone with
  `--recursive`); the sound goes nowhere.
* It answers the system's calendar links, so it can be the default calendar app, including
  for the launcher's agenda tile. Two home-screen widgets: next event, today and tomorrow.
* It opens calendar files (.ics) from the files, a mail or a link: the event shows as a page, one
  tap adds it to the calendar you choose; a file of several events lists them.
* White on black or black on white, serif / sans / mono, three text sizes. Six languages.
* A repeating event asks what a change is for — only this event, this and the following ones, or
  the whole series — when it is edited, dragged or deleted. Its rule (days of the week, an end) is
  kept as the calendar holds it.

More detail: [docs/NOTES.md](docs/NOTES.md).

## Install


[<img src="docs/badge_obtainium.png" alt="Get it on Obtainium" height="48">](https://gallaz.ch/eink/#readers-calendar)

- **F-Droid** (recommended, updates arrive by themselves): add the repository from [gallaz.ch/eink](https://gallaz.ch/eink/#fdroid), or the address `https://funkypitt.github.io/fdroid-repo/repo` in F-Droid.
- **Obtainium**: tap the badge on the phone, or add `https://github.com/funkypitt/readers-calendar` in Obtainium.
- **APK**: attached to the [latest release](../../releases/latest). No automatic updates.

All three deliver the same file, with the same signature.

## Build

```
./gradlew assembleDebug
```

Kotlin, Jetpack Compose (foundation only), CalendarContract. No other dependency. MIT.

## Crédits / Credits

© 2026 Pierre Gallaz. Développé avec [Claude Code](https://claude.com/claude-code) (Anthropic).
Licence MIT, voir `LICENSE`.

© 2026 Pierre Gallaz. Developed with [Claude Code](https://claude.com/claude-code) (Anthropic).
MIT licence, see `LICENSE`.

## Captures d'écran

<img src="docs/screenshot-1.png" width="30%"> <img src="docs/screenshot-2.png" width="30%">
