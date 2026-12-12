# Syncing with Katana Desk

Katana (this app) and [Katana Desk](https://github.com/Dawit-Sh/katana-desk) share your PC's library, your books' places,
notes, words, reading time, Journal and Home figures over your home Wi-Fi or Tailscale. This page says what moves and how, in plain words. The Desk repo's
`docs/features.md` has its side.

## Linking

On the PC, press Link a device in Katana Desk's sidebar: it shows a six-digit code for five minutes. On the phone, open
Settings › Sources › Katana Desk (or Katana Desk in the first-run setup). On the same Wi-Fi the phone finds the PC by
itself, from its `hello` answer, and you type the code. The phone keeps the token it gets back, and every call after that
carries it. Only `hello` and `pair` answer without a token. The Desk keeps only the token's SHA-256.

## Home and away

`hello` lists the PC's addresses: `home` (on the Wi-Fi) and `tailscale` (100.64.0.0/10). The phone keeps them all and
uses whichever answers, so away from home it switches to Tailscale by itself, and back again at home. Tailscale needs to
be installed on the PC and the phone, signed in with the same account.

## What the phone can ask for

The Desk lists what it can do in its `hello` answer (`features`). The phone uses a route only when it's listed.

| Route | What it gives |
| --- | --- |
| `GET /katana-sync/v1/library?since=&after=&limit=` | the Desk's books, 2000 at most a page; with `since`, only what changed, and `gone` for books taken off |
| `GET /katana-sync/v1/books/{id}/cover?w=` | a book's cover as a JPEG up to 600 px wide, with an ETag |
| `GET /katana-sync/v1/books/{id}/pages`, `.../pages/{n}?w=` | a comic's or DjVu book's pages, as pictures |
| `GET` and `HEAD /api/v1/books/{id}/content` | the book's file, with Range, so EPUB and PDF stream |
| `GET /katana-sync/v1/changes?since=&wait=` | waits up to 30 s and answers as soon as a place moved or the library changed |
| `GET /katana-sync/v1/dashboard` | the Home figures: goal, streak, week, the pie, what you kept, devices |
| `GET /katana-sync/v1/notes?since=` | every note (or those changed since), and the ids of removed ones |
| `PUT /katana-sync/v1/notes/{uuid}` | change a note's kind, tags, note text or Review state |
| `GET /katana-sync/v1/notes/{uuid}/peek` | the passage in its place, hidden when it is at or past your place |
| `GET /katana-sync/v1/journal?days=&period=` | the Journal's days and books |

Times in these routes are in milliseconds. The routes Katana 1.3 already used (`match`, `reading`, `sync`, `words`,
`reading-sessions` and the Grimmory-shaped highlight and bookmark routes) work as before, so a 1.3 phone and a 0.4 Desk
keep syncing with the new versions.

## The library on the phone

- Books, covers and pages are asked for by their number in the Desk's library, never by a path. A book's folder is
  sent as its place under the library folder, never as a full path.
- Opening a book streams it: EPUB and PDF read the file in ranges, comics page by page. What was read stays in a cache on
  the phone, under names made from a hash, so the book opens again without the PC.
- **Download for offline** keeps the whole file on the phone, like a download from Grimmory.
- A book the Desk can't send says why, in the Desk's words (drive not connected, download never finished, locked, empty).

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
