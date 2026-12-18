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
   Phone Env also has a button for this: long-press empty space on Home → **Switch Home app**.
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
  Swipe up for Search (filters as you type, Enter opens the top result, long-press to pin/unpin or
  open App info). Swipe down for the Feed placeholder, swipe right for the To-do placeholder.
  Back on Home does nothing; Home button always returns to Home. Apps open through Android's normal
  launcher API, so app blockers like Lock Party still apply.
  Home never touches a database on startup.

## Testing M1

- Set as default Home; pressing Home always returns to it.
- Every installed app is in Search; install something new and it appears without a restart.
- 2–3 letters finds the app you want.
- Cold start (adb): `adb shell am start -W -n dev.landen.env/.MainActivity` → `TotalTime` under ~500 ms.
  Test the stable build: debug Compose builds are much slower.
- Smooth scrolling and swiping.
- Samsung gesture check: with gesture navigation on, swipe-home and back work and look OK.
- Lock Party check: apps it blocks are still blocked when opened from this Home.
- Daily driver for 2+ days; jot annoyances in `NOTES.md`.

## Layout

```
app/src/main/java/dev/landen/env/
  core/       AppContainer (manual DI), theme
  home/       Home, Search, app list (LauncherApps), icons, pins (DataStore)
  feed/       Feed placeholder (M2–M3)
  todo/       To-do placeholder (M6)
  update/     GitHub release checker + installer
  settings/   Settings sheet (version, updates, escape hatch)
```

Full plan: see the build plan doc (M0–M9).
