# Data model (M2–M8)

Everything lives on the phone. Room database `env.db`, version 6, schema exported to
`app/schemas/` during builds (CI uploads it as an artifact). From M8 on, every schema change
ships with a Migration and `MigrationTest` checks it against Room's own generated schema, so
updating keeps your data. Going back to an older build (downgrade) still wipes the database.
Settings are separate (SharedPreferences) and survive either way.

If the database can't open (corrupt file, failed migration), `DbHolder` deletes and recreates it
and Home shows a banner. If storage is full or locked, it doesn't delete anything: the Feed and
To-do pause and Home keeps working. Home never opens the database on its startup path.

## Tables

- **raw_notifications** — one row per posted notification, *after* code redaction. `json` holds
  the captured fields (the same shape as `assets/samples.json`). Kept 7 days. Debug data: cleared
  if notification access is turned off. Samples are marked and can be cleared.
- **feed_items** — one row per thread (`threadKey`, unique): conversation, email, or batch
  (e.g. all Instagram likes). Section, title, preview, unread/total counts, latest time,
  dismissed flag, whether the original was cleared. Kept 30 days after the last message.
- **feed_messages** — history for a row (sender, text, time, isSelf). Unique on
  (row, time, sender, text hash) so re-posts don't duplicate. Deleted with the row.
- **todos** (v2) — title, due time (`hasTime` false = date only, stored as 11:59 PM), the date
  words, source Feed row and app (no foreign key: the Feed cleans up after 30 days), pattern key,
  origin (manual / idea / canvas), status (active / done / dismissed), `dedupeKey` (unique). Before v6
  suggestions waited here too (status suggested); the update moved those to calendar_ideas. Done and dismissed items are
  cleaned up after 30 days.
- **todo_patterns** (v2) — keep/drop counts per "app|task word" from the old Suggested list. Nothing new is
  written; what was dropped there three times stays quiet.
- **calendar_ideas** (v4) — every suggestion from a message, to-do or plan, one row each. Title, start and end,
  place, calendar, which chat, Feed row and message (`messageAt`) it came from (never the message's words), what
  kind of message it was (`sort`: ask, group ask, deadline, invite, notice; `topic`: "practice", "send"; `place`: the
  chat, or the sender for email; all v6), and status: checking (waiting for the on-phone AI), review, added, task,
  notgoing (your No), skipped (with the reason; you can get it back for a week), already, expired. Kept 30 days.
- **modes** (v2) — name, color, priority, pinned apps (null = main pins), hidden apps, Feed
  sections shown, card order, isDefault (Free; can't be deleted).
- **mode_rules** (v2) — type (Time, Calendar, Wifi, Location, Bluetooth), on/off, days, start/end
  minute, text (event words, network names, device names, place label), calendar id, lat/lon,
  radius. Deleted with their mode.

## Not in the database

- Sign-in codes: memory only, 60 seconds.
- Live notification objects (for reply/actions): memory only, lost when the app restarts.
- Settings (`env_settings`, including learned Feed rules), learned rule hit counts (`learned_hits`),
  one-time fixes (`env_one_time`), listener health (`listener_health`), weather cache (`weather`).
- Active mode cache and manual pick (`mode_state`), so Home shows the right mode instantly.
- What Review learned (`env_tastes`): what you explained by holding a card, in your words and as the rule made of it
  (`tastes`), and how often you said yes and no to each kind of message from each chat (`tally`). No messages.
- Problem log (`problem_log`, last 40: error type and code line only), safe mode (`safe_mode`),
  database status (`db_status`), Developer test switches (`dev_flags`).
- Notes (`env_notes`): one `note_<id>` line of JSON per note (text, created, edited, pinned, deleted,
  moving). Deleted ones go after 30 days. The single page from before (`notes`) becomes the first note.
- Looks (`mode_looks`): each mode's look, Home's background (`look_0`), the other screens' shared picture
  (`look_-1`), a screen's own (`look_-10` and down), and which screens show one (`screens`). Photos are
  files in `files/looks/`.
- Immich (`immich`): the server's address, the API key (encrypted by Android's Keystore), the album, the picked
  photos' ids for Home and for the lock screen. The album's photo ids are in `files/immich-album.txt`, copies of the
  picked photos in `files/looks/immich/`. How often the lock screen changes and what's on it: `lock_screen`.
  None of it goes in a backup file.

## Backup file

Settings → Back up and restore writes a JSON file you choose with your modes, their rules,
to-dos you typed yourself, feedback notes (v2) and learned Feed rules (v3: app, sender name,
keywords; never notification text), what you explained in Review (v10), the room map, your notes and which screens show a picture (v8; photos stay on the phone). Older files still restore. Android's own backup stays off.

## Learned Feed rules

Kept in `env_settings` (`learned_rules`, one tab-separated line per rule, `v1` first) so the
listener reads them without the database. Hit counts live in `learned_hits` (count and time only).
A rule made from a status note or something running can never match a message (`v2` lines end in `notMessages`).
Order: kind of text, status notes, "while it's running", sender, whole app; newest first within each. Applied after sorting,
before saving the Feed row; never to calls, alarms, code notifications, pass-through rows or Lock Party.

## The Running row

Built from the notifications that are up right now (`LiveNotifications`), never from the database: anything ongoing,
any foreground service's notification and anything marked persistent (`Running.note`). Apps hidden from the phone's own
bar are in `env_settings` (`panel_hidden_apps`); the keys snoozed at the moment in `panel_hidden`. Snoozes last an hour
and are renewed when they run out, so without Phone Env everything comes back by itself. The backup (v8) has the apps.

"Updating messages…" and the like are status notes (`StatusNote`): one card per app in Noise, never a person.

## Thread keys

`pkg|b:status` an app's status notes.

`pkg|c:<shortcut>` conversation, `pkg|t:<title>` conversation without a shortcut,
`pkg|e:<key>|<hash>` one email, `pkg|k:<key>` by notification key, `pkg|b:<name>` batch.

## How a message becomes a suggestion

`Prefilter` (apps and chats you switched off, codes, promotions) → what it does to a card already waiting ("can't,
sorry" settles it, "actually 8" changes it) → `RuleExtractor` (one sentence at a time, with the last few messages of
the chat) → `Tastes` (your Noes and what you explained) → `Decide` (already on your calendar? clash?) → the on-phone AI,
if there is one, looks before you do → Review. Your own words never go to the AI: a 1.5B stand-in hid 5 of 9 things they
weren't about, so the rules follow them (kind, place, asked or not, days, times) and say so when they can't.

The rules were written with the made-up chats in `app/src/test/resources/review_chats.txt`, which the tests keep right.
The last 65 were scored before anything was changed for them, so that's the fair comparison (36 things worth asking about):

| | cards | worth it | junk | asked twice | missed |
|---|---|---|---|---|---|
| before (v0.1.179) | 31 | 18 | 9 | 4 | 18 |
| one Review | 24 | 21 | 3 | 0 | 15 |
