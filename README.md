# Phone Environment

A personal Android Home app (launcher) for a Galaxy S24, One UI 7+ / Android 15+.
Kotlin, Jetpack Compose, Material 3. Everything stays on the phone.

Package: `dev.landen.env` (stable) and `dev.landen.env.dev` (dev build, installs next to it).

## How builds work

No Android Studio needed. Every push to `main` makes GitHub Actions:

1. run the unit tests,
2. build two APKs: `phone-env-N.apk` (stable) and `phone-env-dev-N.apk` (dev),
3. publish them as release `v0.1.N` on this repo's Releases page.

The app checks those releases for updates (quietly every few hours, or from Settings → About)
and hands the new APK to Android's installer. You confirm the install.
The update check is a plain GET to GitHub; nothing from the phone is sent. A release also holds a small `.dm` file: it
tells Android which parts to compile while it installs, so an update isn't slow until the phone's next night on the charger.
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
   Phone Env also has a button for this: tap the gear at the top right of Home → About → **Switch Home app**.
2. Uninstall from Settings → Apps → Phone Env (or Env Dev).
3. Over adb from Fedora (`sudo dnf install android-tools`, then turn on Wireless debugging and `adb pair` / `adb connect`):
   - `adb uninstall dev.landen.env.dev` (or `dev.landen.env`)
   - Check Samsung's Home component: `adb shell cmd package resolve-activity -c android.intent.category.HOME -a android.intent.action.MAIN`
   - Switch back: `adb shell cmd package set-home-activity com.sec.android.app.launcher/.activities.LauncherActivity`
4. Last resort: Safe Mode (hold Power → long-press "Power off" → Safe mode) disables third-party apps.

**Never disable or uninstall One UI Home.** It also runs the Recents screen.

## What it does

- **Home:** clock, pinned apps with real icons, what's next on your Google Calendar and a to-do card.
  The weather sits next to the clock and what's playing sits under the cards; tap either to open it up
  (the next hours and days, or the whole player with what's next when the music app shares it).
  Home is the middle of a map of rooms: drag any way to glide to Search, the Feed, Plans, Feedback and
  Review, plus the optional Notes, Alarms and Apps rooms. Pinch to see them all; hold one to move it.
- **Plans:** your to-dos and your calendar, with a switch between them. The calendar shows a day, a week, a month
  or a list of what's coming, from every calendar on the phone. The arrows move it (a sideways swipe goes to the
  next room, like everywhere), a tap on a day opens it and a tap on an event opens Google Calendar.
- **Notes:** what you type there, say after a shake or start with "note" in search. Pin them, search them,
  make lists you can tick, turn one into to-dos. **Keep** on a note adds or moves it to Google Keep. Google
  only gives company administrators an API for Keep, so Keep opens with the note written, and a moved note
  stays here until you say it arrived. Deleted notes wait 30 days.
- **Alarms:** a list with a switch each, + for a new one: time, days, name, sound, volume, snooze, and up to five
  challenges to do before it stops: math, shaking the phone, scanning a barcode or QR code you saved, or push-ups the
  camera counts. Any of them can be swapped for math, so a dark room or a missing permission can't trap you, and the
  emergency dialer is always one tap away. It's silent while you do a challenge; stop for a while and the sound comes back until you go on. Hold an alarm to skip its next time or to ring it now. "Wake me up at 7" after a shake
  sets one. They ring over the lock screen on the phone's own speaker, on silent too, in a process of their own
  (`:alarm`) that Home can't take down, and after a restart also before the first unlock. No app can ring while the
  phone is off, or after a force stop until it's opened again.
  ML Kit reads the codes and finds your arms on the phone, with its models in the app; pictures are never saved or sent.
- **Wallpaper:** Settings → Home → Wallpaper shows your lock screen and Home side by side. Tap one, then choose what's
  on it: the phone's own wallpaper, one photo, an album, or photos you pick from Immich. The same in every mode.
  With more than one, the next comes at random: each shows once before any comes back.
  Photos are cut to the screen around the faces in them. Google's ML Kit finds those on the phone, once per photo,
  with its model inside the app; the parts of it that report usage to Google are taken out in the manifest.
  Other screens on that page puts one behind every other screen too: Home's or another,
  with a photo of its own or plain black for any of them. Each picture is shaded as much as its light parts
  need, so text stays readable.
- **Immich:** connect an album on your own Immich server (1.135 or newer) and tap the photos that
  may show, separately for Home and for the lock screen. It reads the album when you choose it and when you
  tap **Sync now**, never by itself, and a new photo only shows once you pick it. Picked photos are copied to the phone, so they show without a connection too. The lock screen's next one
  is cut to the screen ahead of time and goes up as the screen turns off (15 minutes, an hour or a day apart, or every time); the wallpaper behind Samsung's own
  home screen is never touched. The API key only needs `album.read`, `asset.read`, `asset.view` and
  `asset.download`. It's encrypted with a key in the phone's secure hardware, left out of backups, only sent to the
  address you typed, and never over plain http outside your own network or Tailscale.
- **Apps room:** fills itself with the apps you use most (with Android's usage access) and folders for the
  rest. Move things around, make folders, add widgets.
- **Feed:** your notifications, one row per conversation, sorted into People, School, Clubs & work,
  Updates and Noise. Reply, use the app's own buttons, or open it. Hold a card to hide ones like
  it, or make them persistent, quiet or important. Ads stay out, and so does
  what shops and gas stations push unless it's about an order or a payment. Sign-in codes show for
  60 seconds and are never saved. Banks, authenticators and password managers are never read.
  With Gmail connected, unread mail from your inbox's main tab comes in the same way, one card a conversation, and
  leaves once you've read it anywhere. Gmail's own notification about the same mail shares its card.
- **Running:** things that stay up while they run (Tailscale, Maps, music) have a row at the top of the Feed
  instead of a card. Hold one to also hide it from Samsung's bar. Android doesn't let an app remove those, so
  Phone Env snoozes them an hour at a time: the app keeps running, and without Phone Env they come back.
- **Pulling the Feed down:** a small strip just under the status bar in every app. Drag it to peek,
  keep going for the whole Feed. Dragging from the very top still opens Samsung's panel.
- **To-do:** typed, spoken or picked from Review. Can sync with one Google Tasks list.
- **Modes:** Normal, Morning (6 to 10 AM: weather, the whole day on your calendar, to-dos) and Wind-down (11 PM to 6 AM). Make your own
  too. A mode turns on by time, a calendar event, Wi-Fi, a place or a Bluetooth device, and changes your
  pins, cards and Feed sections.
  It can also turn the whole phone gray (Wind-down does), which needs the laptop command below.
- **Review:** texts, GroupMe, Outlook, Slack and Gmail notifications are read on the phone, a few messages of the
  chat together. When someone needs something from you or there's a plan you might join, it's one card with three
  answers: To-do, Calendar (through the phone's own calendar sync) or No. A No quiets that kind of message from that
  chat. Hold a card to say it in your own words ("don't suggest stuff like this", "only if they ask me", "no practices
  from anyone", "nothing before 9am"); it reads back what it understood before you save, and Settings → Feed → What I've learned can
  forget it. Notifications from Android or Samsung themselves are never read for this. An optional on-phone model (Gemma 3 1B) looks at each card before you do and throws out some that
  aren't worth asking.
- **Voice:** twist your wrist twice (or double-press the side key) and say an app's name to open it.
  Chop the phone twice for commands: "add milk to my list", "set a timer for 5 minutes", "make a note:
  the gate code is 4417", "call mom", "text Sam I'm on my way". To-dos, notes and timers happen right
  away, calls and texts wait for your tap.
- **Feedback:** say or type what to change, with up to 6 pictures a note. The mic asks the recognizer
  behind Android's voice box first (usually Google's, which may send the audio to Google), then the on-phone one, and opens
  the voice box itself when neither hears you. Words it showed along the way are kept. A note goes away once the GitHub
  issue it's in is closed as done. Without a key it opens a filled-in issue page
  on GitHub, which can't take pictures from an app. With a GitHub key of yours (Settings → Accounts and AI → GitHub, only
  Contents and Issues on this repo) it makes the issue itself after asking you, and puts the pictures on a branch of
  their own, `feedback-pictures`. This repo is public, so those pictures are too.
- **Share status:** Settings → Share status shows how Phone Env is set up and doing on this phone: the build, permissions,
  connections, alarms, which parts get used, how suggestions were answered, error types. You read it, then share it with
  Claude (or copy it). Both read everything again at the tap, so it's never old. It's made of counts, switches and times,
  so no messages, names of people, chats or apps, notes, to-dos, events, places, accounts or addresses. Nothing is sent by
  itself. `StatusReportTest` puts something private in every store and checks that none of it comes out. This repo is
  public: never put a real report in it. **A new feature also adds its state there,** in the same change: whether it's on
  and working, when it last did its thing and why it didn't, in words anyone understands, with a line in `StatusReportTest`.
- **When something breaks:** three crashes in two minutes turn on safe mode (plain Home). A database
  that can't open is reset and Home says so. The problem log holds error types, never your messages.

## Settings

The gear at the top right of Home, a long press on empty space there, "settings" in search, or
**Phone Env settings** in the app list. It's an app of its own, so it shows in Recents.

| Page | What's there |
| --- | --- |
| Home | Wallpaper (Home, lock screen and the rest), modes, weather, rooms, dark, gray and animations, colors, vibration |
| Feed | The pull-down strip, what it learned, quiet and skipped apps, hiding from Samsung's panel |
| Calendar and to-dos | Which calendars show, plans from messages, which calendar gets what, Google Tasks |
| Voice | Opening apps by voice, shake commands |
| Accounts and AI | Gmail, GitHub for feedback, the on-phone AI, Private Space |
| About | Updates, backup, feedback, developer tools, switching the Home app |
| Share status | How it all is, to share with Claude |

"Finish setup" shows at the top only while something is missing: the default Home app, notification
access, battery, calendar, weather, and what the features you use need. If the notification access
switch is greyed out ("Restricted setting"): App info → ⋮ → **Allow restricted settings**, then try again.

## The laptop command (staying dark, gray screen, quiet status bar, faster animations)

Android only gives the permission for these from a computer. With USB debugging on and the phone
plugged in, run this **once**:

```
sudo dnf install android-tools
adb shell pm grant dev.landen.env android.permission.WRITE_SECURE_SETTINGS
```

It survives every update, because updates keep the same package and signing key. Uninstalling undoes
it. (The dev build is `dev.landen.env.dev`.) Settings → Home → Dark, gray and animations shows
whether it worked.

**Keep the phone dark** (on by default) turns the phone dark again whenever something turns it light:
Samsung's dark mode schedule, its Sleep mode, another app. The same page says when it last went light and
what the phone's own setting said then. If something keeps insisting on light, it gives up after three tries
until the next mode. A schedule it replaced comes back when you switch it off.

For the rest, Phone Env remembers what each setting was and puts it back when the mode ends, in safe mode, and when
you switch it off. If you uninstall while the screen is gray, Phone Env can't put it back: turn it off
in Android Settings → Accessibility → Vision enhancements → Color correction.

**Keep in the code:** the `WRITE_SECURE_SETTINGS` line in the manifest. An update without it would
lose the permission, and the command would have to be run again.

## Gmail and Google Tasks

Both need your own free Google Cloud project: the Gmail API and Google Tasks API turned on, an OAuth
consent screen left in Testing with yourself as a test user, and an Android OAuth client with the
package name and SHA-1 that Settings shows. Then tap Connect. Gmail is read-only. Tokens stay with
Google Play services. The dev build needs its own client.

## Lock Party

Lock Party's notifications are shown as-is and never cleared. Open from the Feed goes through the
app's own intent or the normal launcher, which Lock Party sees like any other launch. For apps you
want fully walled off, mark them **quiet** (Settings → Feed → Quiet and skipped apps): no preview, no
reply box, no buttons. The quiet list starts empty (your call).

## Layout

```
app/src/main/java/dev/landen/env/
  core/           AppContainer (manual DI), settings store, theme, shared UI
  home/           Home, its banners and cards, Search, app list, icons, pins
  plane/          the map of rooms: camera, layout, background
  rooms/          Plans, Notes and Apps rooms
  alarms/         the Alarms room and editor, when they ring (AlarmBook); ring/ what rings, challenge/ math, shake, scan, push-ups
  notifications/  listener, extractor, Feed repository, actions; model/ (pure logic), handlers/
  feed/           Feed screen, cards and view model, Recently dismissed
  handle/         the strip and pulling the Feed down, the quick-panel tile
  todo/, tasks/   To-do, and its Google Tasks sync
  ideas/          suggestions from messages: reading chats, what you taught it, the on-phone model, calendar writing
  review/         the Review room, its cards and the hold view
  immich/         your Immich album: address and key, sync, picks, the lock screen
  modes/, looks/  mode engine, sensors and screens; what each mode looks like
  extras/         SystemLook: gray screen, quiet status bar, animations; KeepDark: dark mode
  voice/          twist and shake detection, listening, app matching, commands, timers
  google/, gmail/ Google sign-in, the Gmail inbox
  cards/          what's next, calendar, weather, music, background workers
  backup/, update/, feedback/, share/, debug/, data/
  settings/       the Settings app and its pages
  status/         Share status: what gets counted, and the report
```
