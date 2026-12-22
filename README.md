# Phone Environment

A personal Android Home app (launcher) for a Galaxy S24, One UI 7+ / Android 15+.
Kotlin, Jetpack Compose, Material 3. Everything stays on the phone.

Package: `dev.landen.env` (stable) and `dev.landen.env.dev` (dev build, installs next to it).

## How builds work

No Android Studio needed. Every push to `main` makes GitHub Actions:

1. run the unit tests,
2. build two APKs: `phone-env-N.apk` (stable) and `phone-env-dev-N.apk` (dev),
3. publish them as release `v0.1.N` on this repo's Releases page.

The app checks those releases for updates (quietly every few hours, or from the settings sheet)
and hands the new APK to Android's installer. You confirm the install.
The update check is a plain GET to GitHub; nothing from the phone is sent.
It only works while this repo is **public**.

### Signing key (needed for updates to install over each other)

Android only installs an update over an app signed with the same key. The workflow reads the key
from four repo secrets (Settings → Secrets and variables → Actions):

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | the keystore file, base64 on one line |
| `SIGNING_STORE_PASSWORD` | keystore password |
| `SIGNING_KEY_ALIAS` | key alias |
| `SIGNING_KEY_PASSWORD` | key password (same as store password for PKCS12) |

Without them, CI signs with a throwaway debug key: the APK installs fine, but each new build
needs an uninstall first. Never commit the keystore (`*.jks` is gitignored). If the key is ever
lost, make a new one and uninstall/reinstall once.

To make your own key on Fedora (needs Java: `sudo dnf install java-21-openjdk-headless`):

```
keytool -genkeypair -keystore release.jks -storetype PKCS12 -alias env -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Phone Environment"
base64 -w0 release.jks   # paste the output as SIGNING_KEYSTORE_BASE64
```

## Install on the phone

1. Open this repo's **Releases** page on the phone and download `phone-env-N.apk`
   (or `phone-env-dev-N.apk` for the dev build).
2. Open it. If asked, allow your browser to "Install unknown apps", then install.
3. Press Home. Pick **Phone Env** and tap **Always**. Or: Settings → Apps → Choose default apps → Home app.
4. For in-app updates, the first update asks you to allow "Install unknown apps" for Phone Env once.

The dev build (orange icon, "Env Dev") shows up in your normal app list, so you can open it
without making it your Home.

## Escape hatch (practice once before you need it)

If Home is broken or crashing:

1. Settings → Apps → Choose default apps → Home app → **One UI Home**.
   (Settings is reachable from the gear in the pull-down shade.)
   Phone Env also has a button for this: tap the gear at the top right of Home → **Switch Home app**.
2. Uninstall from Settings → Apps → Phone Env (or Env Dev).
3. Over adb from Fedora (`sudo dnf install android-tools`, then turn on Wireless debugging and `adb pair` / `adb connect`):
   - `adb uninstall dev.landen.env.dev` (or `dev.landen.env`)
   - Check Samsung's Home component: `adb shell cmd package resolve-activity -c android.intent.category.HOME -a android.intent.action.MAIN`
   - Switch back: `adb shell cmd package set-home-activity com.sec.android.app.launcher/.activities.LauncherActivity`
4. Last resort: Safe Mode (hold Power → long-press "Power off" → Safe mode) disables third-party apps.

**Never disable or uninstall One UI Home.** It also runs the Recents screen.

## What's in it so far

- **M0:** project setup, `.dev` debug build, CI builds + GitHub releases, in-app updater, no backups
  (`allowBackup=false` + `dataExtractionRules`), escape hatch.
- **M1:** skeleton Home. Clock and date, pinned apps with real icons, search bar.
  Swipe up for Search, swipe down for the Feed, swipe right for To-do (placeholder until M6).
  Back on Home does nothing; Home button always returns to Home. Apps open through Android's normal
  launcher API, so app blockers like Lock Party still apply. Home never touches a database on startup.
- **M2:** notification capture. A `NotificationListenerService` copies each notification into plain
  data, redacts sign-in codes first (4–8 digits near words like "code"/"verification" become
  `[code]`), then saves it in Room on the phone. Denylisted apps (banks, authenticators, password
  managers, wallets) are dropped before anything is saved. Raw log and sample injector under
  Settings → Developer. Notification text never goes to logcat.
- **M3:** the Feed. Per-app handlers (Messages, GroupMe, Snapchat, Instagram, Outlook, Gmail, Canvas,
  plus a fallback), one row per conversation, sections People / School / Clubs & work / Updates /
  Noise (Noise collapsed). Unread counts don't double-count re-posted messages. Long-press a row to
  move it to another section (remembered) or make the app quiet. Swipe to dismiss; Dismissed list
  can restore. Hide previews toggle. Codes show as their own card for 60 seconds (copy clears the
  clipboard after 60 s); the digits are never saved.
- **M4:** acting from the Feed. Quick reply (through the app's own reply action), the app's own
  buttons (Mark as read, etc.), Open. Replies are handed to the app; the row says so, it doesn't
  pretend to know it was delivered. "Take over the shade" is off by default, per app, and never
  touches calls, alarms, emergency alerts, codes, system/Samsung apps or Lock Party. It turns
  itself off if the app crashes or loses notification access.
- **M5:** Home cards. Now card from your calendars (current/next event, nearest deadline, all-day
  events), weather from Open-Meteo (rough location rounded to ~1 km, or a city you type), music
  strip with play/pause/next/previous. Setup checklist (default Home, notification access, battery,
  calendar, weather) and Home banners when something needs fixing.
- **M6:** To-do. Suggestions from messages and emails, worked out on the phone (no cloud): a task
  word plus a date ("HW3 due Friday 11:59pm", "bring laptops Thursday"). Suggestions wait for ✓ Keep
  or ✕ Drop; only Canvas items with a due date are added straight away. Dropping a kind of
  suggestion a few times stops it. Quick add parses dates ("call mom friday 5pm"). Long-press a
  Feed row → Add to To-do. To-do card on Home. Quiet apps, Lock Party and safe mode never make
  suggestions.
- **M7:** Modes. Starter modes Free, Class, Build, Work, Wind-down (names, colors and rules are
  yours to change). A mode turns on from time and days, a calendar event, a Wi-Fi network, a place
  or a Bluetooth device; the highest priority match wins, Free is the fallback. Each mode has its
  own pinned apps (or your main ones), hidden apps, Home card order, and Feed sections (the rest go
  to "Held for later"). Tap the mode name under the clock to pick one by hand; that lasts until the
  matching rules change. Modes are only checked while Phone Env is open (on Home and once a
  minute), so they use no battery in your pocket.
- **M8:** daily-driver hardening. Real database migrations (updating keeps your Feed, to-dos and
  modes; tested against Room's generated schema). If the database can't open, it's reset and Home
  says so; if storage is full, the Feed and To-do pause and Home keeps working. Safe mode turns on
  after 3 crashes in 2 minutes (plain Home, no cards, Feed paused, banner to turn it back off).
  Problem log in Developer (error types only, never notification text). Back up and restore
  modes and typed to-dos to a file you pick. Settings gear on Home.
- **M9:** extras and a design pass. Every screen redone phone-first (Material 3, the current mode's
  color, bigger touch targets, haptics). Picking a mode recolors Home right away and shows what
  changed. Each mode has a Look (wallpaper, tinted, color gradient or your own photo, plus shade).
  Feedback panel: swipe left on Home, talk or type, notes are saved on the phone with the time,
  version, mode and screen; copy, share, or open a prefilled GitHub issue (you press Submit).
  Optional extras in Setup, all off by default: a Feed handle you pull down over any app, your
  personal Gmail inbox in the Feed (read-only), Shizuku extras (gray screen and quiet status bar
  per mode, faster animations), and Private Space apps in search. Backups now include feedback.
- **Learning:** hold any Feed card to teach it: "Don't show ones like this" (skips the Feed, the
  phone's own notification is left alone), "Always quiet" (Noise) or "Always important" (People).
  Pick which ones: this kind (a few keywords from the card, names and numbers stripped, tap a word
  to leave it out), this sender, or the whole app. It reads the rule back in plain words before
  saving, shows Undo for a few seconds, and fixes the cards already in the Feed. Settings → What
  I've learned lists every rule with how often it caught something; change or forget any of them.
  Calls, alarms, sign-in codes and Lock Party are never affected. Rules go in backups (version 3).
  Class mode now lets every Feed section through (it changes Home only).
- **M10–M14:** Home is one map of rooms floating as bubbles. Drag any direction (diagonals too)
  and you glide to the room you were heading for; pinch to see every room, hold one and drag it to
  move it (Home stays in the middle). Optional Calendar, Notes, Music and Weather rooms (Settings →
  Rooms). A mode's Look can be an Album that moves through its photos. Calendar ideas read texts,
  GroupMe, Outlook, Slack and Gmail on the phone and ask in Review; repeating plans become a weekly
  series for the school term. The on-phone model (Gemma 3 1B, imported in Setup → AI model, checked
  against Google's published SHA-256) only fills gaps the rules leave. Google Tasks sync and auto-add
  are optional. The AI check workflow runs the samples through a real LiteRT-LM model in CI.
- **Build 4x (feedback round 2):** an optional Apps room (Settings → Rooms) with your apps in a
  grid and Android widgets you can place, move and resize (Edit, then drag; the corner resizes).
  Ads and promotions stay out of the Feed and never become to-dos or calendar ideas (Feed settings
  can fold them into Noise instead). Tap a Review card to read the whole message. Feedback notes that
  are already in a GitHub issue step out of the list, so the next issue has only new ones. Backups
  are version 5 (older ones still restore).
- **Voice launch:** twist your wrist twice with the screen on (or double-press the side key once
  it's pointed at "Voice launch"), say an app's name, and it opens. It only opens when it's sure;
  otherwise it says "Didn't catch that" and listens again (3 tries). Works over the lock screen:
  it listens right away and the app opens after you unlock. Apps only.
- **Shake commands:** chop the phone twice (like Motorola's flashlight) and say what you need. "Add
  milk to my list" goes straight to To-do with Undo; "call mom" and "text Sam I'm on my way" show who
  and what and wait for your tap. Rules read the plain ways of saying it; the on-phone model, when
  it's imported, reads the loose ones ("we're out of milk").

## Where things are

- **Settings:** the gear at the top right of Home. Also: long-press empty space on Home, or type
  "settings" in search.
- **Developer** (samples, raw log, problem log, failure tests): Settings → Developer.
- **Modes:** tap the mode name under the clock → Edit modes, or Settings → Modes.
- **To-do:** drag right on Home, or type "todo buy milk" in search to add one.
- **Feedback:** drag left on Home, type "feedback" in search, or Settings → Send feedback.
- **Rooms:** pinch anywhere to see them all; hold a bubble to move it. Settings → Rooms to add or remove.
- **Apps room:** turn it on in Settings → Rooms, then tap the pencil to add apps and widgets.
- **Optional extras:** Settings → Setup → Optional extras.

## Setup on the phone (M2+)

Gear on Home → **Setup checklist**. It shows a ✓ for each:

1. **Default Home app.** Without it, swiping up from the bottom in an app goes to One UI Home.
2. **Notification access.** If the switch is greyed out ("Restricted setting"): App info → ⋮ →
   **Allow restricted settings**, then try again. Sideloaded apps need this once.
3. **Battery.** Allow the exemption, then Settings → Battery → Background usage limits →
   **Never sleeping apps** → add Phone Env.
4. **Calendar** (optional, for the Now card).
5. **Weather location** (optional): rough location, or type a city in Home cards settings.

Mode rules ask for what they need when you save them: precise location for Wi-Fi and place
rules (Android only shows Wi-Fi names to apps with it), Nearby devices for Bluetooth rules,
calendar for calendar keyword rules. Home shows a banner if one is missing.

### Optional extras (M9)

- **Feed handle:** allow "Display over other apps", then turn it on. Long-press the handle to hide
  it for an hour. It never shows on the lock screen.
- **Personal Gmail:** needs your own free Google Cloud project with the Gmail API, an OAuth consent
  screen left in Testing (add yourself as a test user) and an Android OAuth client with the package
  name and SHA-1 that Setup shows (copy buttons). The dev build needs its own client. Then tap
  Connect. Only your address is saved; mail is read when the Feed opens and kept in memory.
- **Shizuku extras:** install Shizuku, start it, allow Phone Env, tap Grant. After that Shizuku
  isn't needed. Everything the app changes is put back when the mode ends, in safe mode, or from
  "Put every setting back".
- **Private Space:** apps show in search marked Private and still need your lock.

### Voice launch

Setup → **Voice launch**. Allow the microphone, then:

- **Two wrist twists:** on by default. Twist out and back twice, quickly, then hold still for a moment
  (since build 55 a third swing, same-way flicks, fidgeting, walking and bumps don't count). The gyroscope is only read while the screen is on. "How hard
  to twist" picks Firm, Normal or Light. Twists work over other apps and on the lock screen; not
  during calls. A quiet "Voice launch" notification keeps it running (Android pauses motion readings
  for apps in the background otherwise). Long-press it → turn off to hide it; twists keep working.
- **Side key:** Settings → Advanced features → Side button → Double press → Open app → **Voice
  launch** (not Phone Env, which opens Home).
- Two apps with the same name (Google's and Samsung's Calendar): say "Google Calendar" or "Samsung
  Calendar". A few nicknames work too ("insta", "texts", "yt music", "canvas").
- Apps open the normal way, so Lock Party still sees and blocks them.

### Shake commands

Setup → **Shake commands**. Allow the microphone and contacts; calls and texts are optional (without
them, the Phone or Messages app opens with it filled in).

- **Double chop:** two quick chops with the screen on, on by default. "How hard to chop" picks Firm,
  Normal or Light. It shares the twist's background service. A chop swings the phone, a twist turns
  it around its long axis, and each one ignores the other's motion.
- **To-dos:** "add … to my to-do list", "remind me to … tomorrow at 5", "pick up milk". Added to the
  To-do list (and the Phone Env list in Google Tasks when that's connected), with Undo for 6 seconds.
- **Calls:** "call mom", "give Sam a call", "call mom on her cell". Two Sams: you pick.
- **Texts:** "text Sam I'm late", "tell Sam I'll pick him up at 6", "ask Sam if he wants lunch". Just
  "text Sam" asks what it should say. You can edit it before you tap Send.
- **Loose wording** goes to the on-phone model (Setup → AI model). It only sorts what you said: a name
  or words you didn't say are thrown out, and it can't call or text by itself.
- Unclear: "Didn't catch that", and it listens again (3 tries). On the lock screen it listens right
  away, but names and actions wait for your unlock.

## Lock Party

Lock Party's notifications are shown as-is and never cleared. Open from the Feed goes through the
app's own intent or the normal launcher, which Lock Party sees like any other launch. For apps you
want fully walled off, mark them **quiet** (long-press a row, or Feed settings): no preview, no
reply box, no buttons. The quiet list starts empty (your call).

## Layout

```
app/src/main/java/dev/landen/env/
  core/       AppContainer (manual DI), theme, problem log, safe mode
  home/       Home, Search, app list (LauncherApps), icons, pins (DataStore)
  notifications/  listener, extractor, Feed repository, actions; model/ (pure logic), handlers/
  data/       Room database (raw log, Feed rows, messages, to-dos, modes), DbHolder (recovery)
  feed/       Feed screen + view model, Dismissed list
  cards/      Now card, calendar, weather, music, background workers
  debug/      Raw log, sample injector (samples in assets/samples.json)
  todo/       To-do: date parser, suggestion detector, repository, screen
  modes/      Mode engine (pure), sensors, controller, mode screens
  backup/     Backup file format and screen
  update/     GitHub release checker + installer
  settings/   Settings sheet, setup checklist, Feed / card / developer settings
```

Full plan: see the build plan doc (M0–M9).
