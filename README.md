<p align="center">
  <img src="docs/images/katana-icon.png" alt="Katana icon: an ink katana on black" width="128">
</p>

<h1 align="center">Katana 刀</h1>

<p align="center">A simple Android reader for your own book server.</p>

I made Katana because I wanted a nice way to read the books on my
[Grimmory](https://github.com/grimmory-tools/grimmory) server, on my old Fire tablet that I use for reading only,
and on my phone. It's a fork of [yabai](https://github.com/bostannnn/yabai) with some things that I added because I
was missing them. This is basically my reading app that just suits my needs and has the tools I want to have
whenever I'm reading digitally.

## Download

Get it from **[dawitsh.dev/Katana](https://dawitsh.dev/Katana/)**, which picks the right version for your device,
or from the [latest release](https://github.com/Dawit-Sh/Katana/releases/latest). It needs Android 9 or newer.
Once it's installed, Katana updates itself from Settings › About, and an update keeps your books and highlights.

## What it does

- Reads your books from Grimmory, and also Kavita and Stump, or from files on your device.
- EPUB, PDF, comics (CBZ, CBR, CB7 and CBT), MOBI, AZW3, FB2 and DjVu. Katana looks at what a comic file really is, not only at its name, so a comic with the wrong extension (some Kavita and Grimmory downloads) still opens.
- Highlights and notes in four styles, synced both ways with Grimmory, so they show up in its web reader and in
  KOReader too.
- Your reading place syncs with the server, and books download for offline reading, picking up where they stopped
  if the Wi-Fi drops.
- Bookmarks in every format, with a name and a note, synced with Grimmory too.
- Save words and go over them as flashcards, or see them as a graph that links words with the same meaning
  across your books. Search inside a book, and share a highlight as a quote card, on a colour, the book's cover or a photo of your own.
- A **Home** page with today's goal, your streak, how your reading time went and how many pages you read, and a pie of your library by kind of book (Fiction, Non-fiction, Comics, Unsorted) or by the space each format takes.
- **Notes**, for the thoughts that go with a highlight: each has a kind (Idea, Inspiration, Interpretation, Question, Fact or Highlight) and #tags, and you can see them by book, as all cards or by kind. Three come back each day for **Review**. See [Notes, Review and the Journal](#notes-review-and-the-journal).
- A **Journal** of your reading days, with stats, a table of your books and an export.
- A light or dark theme from the sun / moon button, and a first-run setup with a How? guide at each step.
- Works with [Katana Desk](https://github.com/Dawit-Sh/katana-desk) on your computer: every book on your PC shows up on the phone and reads straight from it, and your place, notes, words and reading time go both ways. See [Your PC's library on the phone](#your-pcs-library-on-the-phone).
- Export your highlights and notes as Markdown, and back everything up to a file.
- Works away from home too, over Tailscale.
- Runs on old Amazon Fire tablets and on new phones alike.

## Your PC's library on the phone

With [Katana Desk](https://github.com/Dawit-Sh/katana-desk) 0.5.0 or newer on your computer, Katana uses the PC as a
library server:

- **Every book on the PC, on the phone.** The Katana Desk library shows all of them, with their covers, folders and
  search. Open one and it reads straight from the PC: EPUB, PDF and comics are streamed, so nothing has to be copied
  first. **Download for offline** keeps a book on the phone for when the PC is off or you're away.
- **Your place follows you.** Turn a page on the phone and the PC has it, and the other way round.
- **Notes, My words and reading time sync both ways**, and Home and the Journal can show the PC's figures too.

<p align="center">
  <img src="docs/images/phone-library.jpg" alt="The Katana Desk library on the phone: the PC's books with their covers and reading progress" width="230">
</p>

**Setting it up at home:**

1. On the PC, open Katana Desk and press **Link a device** in the sidebar. It shows a six-digit code for five minutes.
2. On the phone, open Katana's Settings › Sources › Katana Desk. On the same Wi-Fi it finds the PC by itself: type the
   code. (The first-run setup offers Katana Desk too.)
3. The first time, Windows asks whether Katana Desk may use the network. **Private networks** is enough.

**Away from home** (at work, travelling, on mobile data): install [Tailscale](https://tailscale.com) (free for personal
use) on the PC and on the phone, and sign in to both with the same account. Katana finds the PC's Tailscale address by
itself and switches to it whenever the phone isn't on your home Wi-Fi. To reach your books with the Desk window closed,
turn on **Keep running in the tray** in Katana Desk's Settings › Sync on this Wi-Fi.

A Katana Desk older than 0.5.0 still syncs your place, notes, words and reading time; the library and Home need 0.5.0.
What the two apps say to each other is in [docs/sync.md](docs/sync.md).

## Notes, Review and the Journal

<p align="center">
  <img src="docs/images/phone-home.jpg" alt="Home on the phone: today's ring, the streak, a sparkline of reading time and the pages read" width="230">
  <img src="docs/images/phone-notes.jpg" alt="Notes by book: cards under each book's chapters, with their kind and tags" width="230">
  <img src="docs/images/phone-journal.jpg" alt="The Journal: a calendar of reading days and the page for one day" width="230">
</p>

The bottom bar has five places: **Home**, **Library**, **Notes**, **Words** and **Journal**. Your picture at the top opens the devices sheet and Settings.

- **Home** shows four cards: Today (a ring against your goal), Streak, Time (a small graph of the last days) and Pages. Tap Today to change your daily goal: 10 minutes to 2 hours, or any number of minutes from 5 to 600 in Custom (also in Settings › Reading and the Journal).
- **Notes:** write a note under a highlight, or at a place in the book with no passage at all. Pick its kind and add #tags. Search finds notes by their words and tags. Views are *By book* (under each chapter, in reading order), *All cards* and *By kind*. You can change the kinds.
- **Peek** shows a note's passage in its place in the book. It never shows what is ahead of your reading place: that text stays hidden until you get there.
- **Review** brings back up to three notes a day. **Keep** shows the note again in a month. **Let it go** takes it out of Review (the note stays).
- **Export:** Markdown for one book, for one kind or for everything, and every card as a CSV.
- **Journal:** *Days* is a calendar, and a tap on a day shows its timeline, the books, the notes you kept and the words you looked up. *Stats* covers a week, a month or a year. *Books* is a table you can sort. *Export* writes a Markdown file per day and a CSV of your sittings. The Journal shows your own notes and words, never text from a book.

### With Katana Desk

Notes go both ways with [Katana Desk](https://github.com/Dawit-Sh/katana-desk), matched by their own id, so a note is never made twice. Your phone can also read the Desk's Home figures, its Journal, and a spoiler-safe peek, so both apps show the same numbers.

### Comics and other files

CB7 and CBT comics open on the phone, as well as CBZ and CBR. They are unpacked with libarchive, the same library that reads RAR 5 comics.

## What it isn't

Katana isn't trying to be a reader with every feature piled in. It does what I need, and I'll keep fixing what
breaks. If you like it but want something it doesn't do, fork it and make it yours, with whatever AI agent you like
to work with. That's pretty much how Katana started.

## Build it yourself

You need JDK 21 and the Android SDK (Android Studio brings both). Run `./gradlew :app:assembleRelease`
(`gradlew.bat` on Windows) and the APKs land in `app/build/outputs/katana-apks/`.

## License

Built on [yabai](https://github.com/bostannnn/yabai) by bostannnn. Katana is free software under the
[GNU GPL v3](LICENSE). Fonts, icons and libraries are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
