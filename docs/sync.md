# Syncing with Katana Desk

Katana (this app) and [Katana Desk](https://github.com/Dawit-Sh/katana-desk) share your books' places, notes, Journal and
Home figures over your home Wi-Fi or Tailscale. This page says what moves and how, in plain words. The Desk repo's
`docs/features.md` has its side.

## Linking

Open your picture at the top (or Settings) and choose Link a device, then follow the steps. The Desk gives a code, and the
phone keeps the token it gets back. Every call after that carries the token.

## What the phone can ask for

The Desk lists what it can do in its `hello` answer (`features`). The phone uses a route only when it's listed.

| Route | What it gives |
| --- | --- |
| `GET /katana-sync/v1/library` | the Desk's books, in pages, then only what changed |
| `GET /katana-sync/v1/changes` | reading places that moved (long poll) |
| `GET /katana-sync/v1/dashboard` | the Home figures: goal, streak, week, the pie, what you kept, devices |
| `GET /katana-sync/v1/notes?since=` | every note (or those changed since), and the ids of removed ones |
| `PUT /katana-sync/v1/notes/{uuid}` | change a note's kind, tags, note text or Review state |
| `GET /katana-sync/v1/notes/{uuid}/peek` | the passage in its place, hidden when it is at or past your place |
| `GET /katana-sync/v1/journal?days=&period=` | the Journal's days and books |

Times in these routes are in milliseconds.

## Notes

- A note has its own id (`uuid`), a kind, tags and a Review state (`reviewAt`, `reviewOut`).
- The phone and the Desk match notes by `uuid`. Sending the same `uuid` twice gives back the same note.
- A note with no passage has empty `text` and its own place. It stays between your devices and is not sent to Grimmory.
- Changing a kind, tags or the Review state doesn't count as a new edit for Grimmory. Changing the note text does.
- A kind that doesn't exist is refused (400) and nothing is saved.

## No spoilers

Peek is the only route besides notes that returns text from a book. A passage at or past your place is cut off, and a
finished book is never hidden. The Journal returns your own notes and word meanings only, and highlights as a count.

## Files

The Desk says in plain words when a file can't be read, for example a download that never finished (HTTP 422).
