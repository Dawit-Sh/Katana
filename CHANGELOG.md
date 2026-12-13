# Changelog

What changed in each version of Katana, newest first. The same notes come with each
[release](https://github.com/Dawit-Sh/Katana/releases), where the APKs are.

## 1.4.1 (2026-12-13)

- **Home picks the right book again.** On a phone without Katana Desk, Home's Continue shows the book you're actually reading, at the place Library shows, even if you last opened it for a moment without turning a page. A book that's no longer on the phone isn't offered any more, and if one can't be found, Katana says it isn't in the library anymore instead of waiting for a sync that never comes.
- Home, Notes, Journal, My words and the Katana Desk sync are now compiled ahead of time like the rest of the app, which helps older tablets most in the first day after an update.

## 1.4.0 (2026-12-12)

Your whole Katana Desk library on your phone, read straight from your PC, plus Home, Notes and a new Journal.

- **Your PC's library, on the phone.** Link Katana with [Katana Desk](https://dawitsh.dev/Katana/desk/) 0.5.0 and every book on your computer shows up as its own library on the phone, with covers, folders and search. Open one and it reads straight from the PC: EPUB, PDF and comics, with no waiting for a download first. Download for offline keeps a copy for when you're away. A book that's already on the phone opens as that copy, so its place and notes stay in one book.
- **At home and away.** Katana reaches your PC over your home Wi-Fi, and over [Tailscale](https://tailscale.com) (free for personal use) when you're out, switching between the two by itself.
- **Your place, notes and words go both ways.** Read a chapter on the PC and pick up on the phone where you stopped, and the other way round. Notes, My words and reading time sync too.
- **Home**, a new start page: today's goal, your streak, your reading time and pages, and what you're reading now. With Katana Desk it shows your PC's figures as well.
- **Notes and Review.** A note can have a kind (Idea, Inspiration, Interpretation, Question, Fact or Highlight) and #tags. See them by book, as cards or by kind, Peek at a passage in its place in the book (never past where you are), and export them as Markdown or CSV. Review brings back up to three a day.
- **A new Journal**: a calendar of your reading days with a page for each, stats for a week, a month or a year, a table of your books, and an export.
- **More comics.** CB7 and CBT open now, and so do CBRs made with RAR 5. A comic with the wrong extension still opens.
- **Clearer messages.** A book whose download never finished says so, and when Katana Desk can't send a book, you see why.
- **Faster with big libraries.** Searching a library of 25,000 books answers as you type, and scrolling keeps up.
- **Fixed:** Katana 1.3 could remove My words on Katana Desk that were saved in a book you didn't have on the phone. 1.4.0 leaves them alone, and Katana Desk 0.5.0 now protects your words from older phones too. Update both apps: with Katana 1.3 and a Katana Desk older than 0.5.0, your words aren't safe until you update one of them.
- Everything you have comes across: books, reading places, highlights, bookmarks, My words and reading time. A highlight with a note becomes an Idea note. Link a different PC and the notes and words you made in the first PC's library stay with that PC, so they never land on the wrong book. A Katana Desk you already linked stays linked, and an older Katana Desk keeps syncing your place, notes, words and reading time; the library and Home need 0.5.0.

All of this is the work of [lykaiosx](https://github.com/lykaiosx). Thank you!

## 1.3.2 (2026-11-27)

Words stay on the page: chapter openers set in spaced capitals fit on the Fire, long links, words and wide tables wrap instead of running off the side, and the status bar no longer stays on top of the page's bottom line.

## 1.3.1 (2026-11-24)

- Katana Desk in the first start ("Where are your books?").
- The books you're reading move both ways between Katana and Katana Desk, and My words and reading time sync both ways.
- Share card effects: None, Blur, Dither, Halftone, Grain, Mono, Duotone or Pixel.

## 1.3.0 (2026-11-24)

- Pair with Katana Desk by its 6-digit code alone, from Settings › Sources › Katana Desk: it finds your PC on the Wi-Fi by itself.
- The book you're reading on the PC comes to this device, and its place, status, highlights and bookmarks keep in step both ways.
- A slim bar shows a sync happening, and reading time here counts on the desk.

## 1.2.6 (2026-11-23)

Turning pages with the volume keys saves your place, and the quote card's Book cover background works offline.

## 1.2.5 (2026-11-23)

Quote cards on the book's cover or your own photo.

## 1.2.4 (2026-11-22)

- My words has a Graph view: each book with its words, and words that mean the same joined across books.
- Connecting to Grimmory finds it on your Wi-Fi for you.
- Pairing a different Katana Desk keeps your highlights and bookmarks, and a round of small fixes.

## 1.2.3 (2026-11-21)

Grimmory syncs in the background, whichever library you're looking at, and catches up as soon as it's back in reach.

## 1.2.2 (2026-11-21)

Reading statuses on every book (Unread, Reading, Re-reading, Read, Partially read, Paused, Won't read, Abandoned), kept for books on the device and synced with Grimmory and Katana Desk.

## 1.2.1 (2026-11-21)

Three fixes to syncing with Katana Desk: opening a book no longer moves your place, a book's page says it syncs, and the pairing code is a plain number box.

## 1.2.0 (2026-11-21)

- Books you keep on this device sync with the same books in Katana Desk on your PC, no server needed.
- A new side menu: today's reading, the book you're reading, a 16-week map of your reading days against a daily goal, and a word of the day.

## 1.1.7 (2026-11-20)

Stopping a book search stops it cleanly, and small layout clean-ups.

## 1.1.6 (2026-11-20)

Folder names read right on older Android.

## 1.1.5 (2026-11-20)

Book folders: see and change the folders Katana finds your books in.

## 1.1.4 (2026-11-20)

Add a folder of books, or let Katana find the books on your device, with no double books. Faster update downloads.

## 1.1.3 (2026-11-20)

Closing a PDF no longer counts as reading it again, so "Stay or go back" asks when it should.

## 1.1.2 (2026-11-20)

Sync that recovers by itself on patchy Wi-Fi, and an open book gets its marks when the connection returns.

## 1.1.1 (2026-11-20)

The library shows the page the reader showed you.

## 1.1.0 (2026-11-20)

Highlights and search in PDFs and DjVu, a built-in English dictionary, My words, marks in every reader, undo, an instant page turn, and sync for PDF and comic bookmarks too.

## 1.0.8 (2026-11-19)

Your reading place no longer jumps back after a library sync, times follow your phone's clock, and old marks get their right chapter names back.

## 1.0.7 (2026-11-19)

Bookmark an EPUB page with one tap on its top-right corner.

## 1.0.6 (2026-11-19)

Bookmarks that sync with Grimmory, in every format, pull down to sync, "Back to page N" after a jump, hyphenation, and volume keys in every reader.

## 1.0.5 (2026-11-19)

Turn pages or scroll, in every format, and a library that's easy to browse on a phone.

## 1.0.4 (2026-11-19)

Smooth page changes, and Back that goes back to your library.

## 1.0.3 (2026-11-19)

Highlights from another device show up straight away, and the search result is easy to read.

## 1.0.2 (2026-11-19)

Steadier on patchy Wi-Fi: downloads pick up where they stopped and wait for the server instead of failing.

## 1.0.1 (2026-11-19)

Highlights and notes sync with Grimmory both ways, KOReader's included.

## 1.0.0 (2026-11-19)

The first Katana you can just download and install.
