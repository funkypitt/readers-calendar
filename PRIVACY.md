# Privacy policy — Reader's Calendar

*Last updated: 9 December 2026*

Reader's Calendar (`com.freedomfighter.readerscalendar`) is published by Pierre Gallaz. It shows, as plain text, the calendars your phone already holds, and lets you add, edit, move and delete events in them. It is free, has no ads, no account and no tracking.

## Data the app collects

None. The app does not collect, store or transmit any personal data to its publisher, and it contains no analytics, advertising or crash-reporting library. One optional feature, the assistant, sends data to a third party when you use it: see below.

## Network use

None, unless you use the assistant. Your events live in the phone's calendar store and are synchronised by the accounts you configured on the phone (Google, Infomaniak, DAVx5, Nextcloud…), with their own privacy terms; the app only reads from and writes to that store.

## The assistant (optional)

The assistant carries out an instruction you type or dictate ("dentist Thursday at 2 pm", "what do I have next week?"). It is off by default: it does nothing until you turn it on in the settings, enter your own Anthropic API key there and send an instruction. Then, and only then:

- the text of your instruction, and the events the assistant reads to answer it (titles, dates, places, notes, calendar names), are sent to Anthropic's API (api.anthropic.com) under your own key and Anthropic's terms. Nothing goes to the app's publisher;
- an instruction you dictate is written down on the phone itself (Whisper); the sound is never sent anywhere and is not kept. The first dictation asks before downloading the speech model (about 190 MB, from huggingface.co), once;
- every change or deletion the assistant proposes is shown to you and written only if you say yes.

## Data kept on the phone

The app's own storage holds only your settings (the view it opens on, the calendars you hid, the text size, the colours) and, if you use the assistant, your API key and the speech model. The key is left out of Android's backups. Everything else, every event, stays in the phone's calendar store, where the app read it. Android's own backup may copy the settings to the Google account configured on the phone; that is controlled by the phone's backup settings, not by the app.

## Permissions

The app asks only for what its job needs: reading and writing the calendar, to show and edit your events; exact alarms, so that the home-screen widget redraws when an event starts or ends (a quiet alarm that never wakes the phone); the network and the microphone for the assistant alone — the microphone is asked for the first time you dictate, never before. It can open a phone number in the dialer, an address in a map and a link in the browser when you tap one in an event, and does nothing with them on its own.

## Children

The app is not directed at children and collects no data from anyone.

## Contact

Pierre Gallaz — pierregallaz@gmail.com

Source code: https://github.com/funkypitt/readers-calendar
