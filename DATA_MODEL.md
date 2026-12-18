# Data model (M2–M5)

Everything lives on the phone. Room database `env.db`, schema exported to `app/schemas/`.
Until M8 the database is wiped and rebuilt on any schema change (destructive migration), so Feed
history can disappear after an update. Settings are separate (SharedPreferences) and survive.

## Tables

- **raw_notifications** — one row per posted notification, *after* code redaction. `json` holds
  the captured fields (the same shape as `assets/samples.json`). Kept 7 days. Debug data: cleared
  if notification access is turned off. Samples are marked and can be cleared.
- **feed_items** — one row per thread (`threadKey`, unique): conversation, email, or batch
  (e.g. all Instagram likes). Section, title, preview, unread/total counts, latest time,
  dismissed flag, whether the original was cleared. Kept 30 days after the last message.
- **feed_messages** — history for a row (sender, text, time, isSelf). Unique on
  (row, time, sender, text hash) so re-posts don't duplicate. Deleted with the row.
- **todos** — sketch only, used from M6.

## Not in the database

- Sign-in codes: memory only, 60 seconds.
- Live notification objects (for reply/actions): memory only, lost when the app restarts.
- Settings (`env_settings`), listener health (`listener_health`), weather cache (`weather`).

## Thread keys

`pkg|c:<shortcut>` conversation, `pkg|t:<title>` conversation without a shortcut,
`pkg|e:<key>|<hash>` one email, `pkg|k:<key>` by notification key, `pkg|b:<name>` batch.
