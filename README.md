# LoopAlarm

An Android alarm clock for heavy sleepers who stop hearing the same ringtone.

- **Pools of sounds.** An alarm can play one sound or a random pick from a pool. The pick is never the same sound twice in a row. Add a sound to a pool more than once (or raise its ×N weight) to make it come up more often. This never copies the audio file.
- **Built-in pools:** *All sounds*, and *System built-in* (the phone's own alarm and ringtone sounds).
- **Import or link.** Copy a file into the app (safest) or keep a link to it where it is (no extra space). A badge marks which is which. There's a 20 MB import limit by default, which you can turn off or skip for a single file.
- **Library tools:** search, preview with a scrub bar, file details, and a per-sound loudness setting from 0–200%. Every sound picker has a play button. Linked files that have gone missing are flagged *NOT FOUND* and can be re-linked.
- **Backup & transfer:** export *alarms only*, *sounds only* or *everything* as one .zip, and import it on another phone. Imported audio files are included; linked files travel as links, with a warning.
- **Volume lock.** The app sets the phone's alarm volume to your chosen level before and during each alarm, and puts it back if something lowered it. It can be set app-wide or per alarm.
- **Lock-screen alarm screen** with huge Snooze and Dismiss buttons and snooze-length chips. Volume keys are ignored until you tap *Unlock volume*.
- **"I'm awake"** on the alarm screen (slide to confirm, so a stray tap can't trigger it) dismisses the alarm and skips every alarm in the next few hours, with an Undo. Useful when you run dozens back to back.
- **Upcoming-alarm notifications** for the next 3 hours (adjustable), each with a wide Skip button and an Undo. Tapping one opens that alarm, and the group has a "Skip all" button.
- **Bulk creator:** "5:00 to 8:00 every 15 minutes" makes 13 independent alarms. Select several alarms to turn them on or off, delete them, or change their sound or volume together.
- **Auto-silence** after 5 minutes by default (adjustable, or never).
- **Setup check:** finds the phone settings that stop alarms from ringing and links to each fix, including brand-specific advice. It also has a 30-second test alarm.
- **Reliability:** rings after a reboot even before you unlock the phone. If the chosen sound is missing it falls back to a built-in sound, then to the phone's default tone, and it always vibrates. Missed alarms (phone off) are reported.

Android 12 or newer. Dark theme. No internet permission, no accounts, no tracking.

## Screens

<p>
<img src="docs/screenshots/01-alarms.png" width="200"> <img src="docs/screenshots/09-ring-screen.png" width="200"> <img src="docs/screenshots/04-sounds.png" width="200"> <img src="docs/screenshots/06-pool-editor.png" width="200"> <img src="docs/screenshots/13-export-dialog.png" width="200">
</p>

Rendered by `ScreenshotTest` in a simulated Android (see BUILDING.md); not photos of a real phone.

## Build

```bash
./gradlew assembleDebug        # Windows: .\gradlew.bat assembleDebug
```

Full setup for Windows, Linux and macOS, release signing, phone testing and upgrade notes are in **[BUILDING.md](BUILDING.md)**.

## Code map

`core/` pure logic (unit-tested) · `data/` the save file · `system/` Android integration (scheduling, ringing, notifications, volume) · `ui/` Compose screens. Section 10 of BUILDING.md explains the design rules.
