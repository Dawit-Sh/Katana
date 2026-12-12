package com.example.unifiedreader.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.unifiedreader.feature.annotations.NoteKind
import com.example.unifiedreader.feature.annotations.NoteKinds
import com.example.unifiedreader.feature.annotations.NoteSheetFonts
import com.example.unifiedreader.ui.theme.LocalUnifiedReaderPresentationTokens
import com.example.unifiedreader.ui.theme.LocalUnifiedReaderSemanticColors
import com.example.unifiedreader.ui.theme.LocalUnifiedReaderThemeCharacter
import com.example.unifiedreader.ui.theme.UnifiedReaderQuietCharacter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.sqrt

/** The Journal's three tabs (the board's Days / Stats / Books). */
enum class JournalTab(val label: String) { Days("Days"), Stats("Stats"), Books("Books") }

/** The Journal exports (the board's EXPORTS.journal). */
enum class JournalExport { Days, ReadingLog, Notes, Everything }

/** Everything the Journal draws: Home's figures for Stats, the days and Books table, his cards and kinds. */
@Immutable
data class JournalUiModel(
    val home: HomeUiModel,
    val journal: DeskJournal? = null,
    val period: JournalPeriod = JournalPeriod.Week,
    val cards: List<NoteCard> = emptyList(),
    val kinds: List<NoteKind> = NoteKinds.Defaults,
    /** Asking Katana Desk for the journal right now. */
    val loading: Boolean = false,
)

/** What the Journal's taps do (its book sheet and Stats cards use Home's actions). */
interface JournalActions {
    fun period(period: JournalPeriod)

    fun export(choice: JournalExport)

    /** Notes, at a kind (the stacks in "What you kept"); null: Notes as it was. */
    fun openNotes(kind: String?)

    fun tab(tab: KatanaTab)

    object None : JournalActions {
        override fun period(period: JournalPeriod) = Unit
        override fun export(choice: JournalExport) = Unit
        override fun openNotes(kind: String?) = Unit
        override fun tab(tab: KatanaTab) = Unit
    }
}

/**
 * The Journal: Days (this week's strip and the day's page: sittings, books, what he kept in his own words, the words
 * he looked up), Stats (the period's figures and charts, what he kept by kind) and Books (the period's books). Never
 * a passage from a book: his note words and word meanings only.
 */
@Composable
fun JournalScreen(
    model: JournalUiModel,
    actions: JournalActions,
    homeActions: HomeActions,
    modifier: Modifier = Modifier,
    dark: Boolean = isSystemInDarkTheme(),
    showBottomBar: Boolean = true,
    cover: HomeCover? = null,
    // The app's older journal (every sitting, written entries, finished lists), kept one tap away under Books.
    onOlderJournal: (() -> Unit)? = null,
) {
    val palette = remember(model.home.colour, dark) { homePalette(model.home.colour, dark) }
    var tab by rememberSaveable { mutableStateOf(JournalTab.Days) }
    var day by rememberSaveable { mutableStateOf<String?>(null) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    var word by remember { mutableStateOf<JournalWord?>(null) }
    var bookSheet by remember { mutableStateOf<HomeBookRef?>(null) }
    val counted = remember { mutableSetOf<String>() }
    val provided: Array<ProvidedValue<*>> = arrayOf<ProvidedValue<*>>(LocalHomePalette provides palette, LocalCountedNumbers provides counted) +
        (cover?.let { arrayOf<ProvidedValue<*>>(LocalHomeCover provides it) } ?: emptyArray())
    CompositionLocalProvider(*provided) {
        val p = palette
        val d = model.home.dashboard
        val refs = remember(d) { d?.bookRefs().orEmpty() }
        val refOf = { id: String, title: String -> refs[id] ?: HomeBookRef(id, title) }
        val states = remember(model.home.wordBooks) { model.home.wordBooks.flatMap { it.words }.associate { it.word.lowercase(Locale.ROOT) to it.state } }
        Column(modifier = modifier.fillMaxSize().background(p.bg)) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "head") {
                    PhoneHead("Journal", "Every day you read, and what you kept") {
                        PhoneIconButton("export", "Export", { exportOpen = true })
                    }
                }
                item(key = "tabs") { HomeSegments(JournalTab.entries.map { it to it.label }, tab, { tab = it }) }
                when (tab) {
                    JournalTab.Days -> {
                        val days = model.journal?.days.orEmpty().sortedBy(JournalDay::day).takeLast(STRIP_DAYS)
                        val today = model.home.dashboard?.today?.takeIf(String::isNotBlank) ?: LocalDate.now().toString()
                        val picked = days.firstOrNull { it.day == day } ?: days.lastOrNull()
                        if (picked == null) {
                            item(key = "nodays") { if (model.loading) LoadingCard(unreachable = false, onRetry = {}) else NoJournal() }
                        } else {
                            item(key = "strip") { DayStrip(days, picked.day, today) { day = it } }
                            item(key = "day:" + picked.day) {
                                DayCard(
                                    day = picked,
                                    today = today,
                                    cards = model.cards,
                                    kinds = model.kinds,
                                    states = states,
                                    refOf = refOf,
                                    onBook = { bookSheet = it },
                                    onWord = { word = it },
                                    onCard = { actions.openNotes(null) },
                                )
                            }
                        }
                    }
                    JournalTab.Stats -> {
                        item(key = "period") { PeriodSwitch(model.period, actions::period) }
                        if (d == null) {
                            item(key = "nostats") { if (model.loading) LoadingCard(unreachable = false, onRetry = {}) else NoJournal() }
                        } else {
                            val period = model.period.home
                            val figures = d.figures(period)
                            val countKey = "journal/${model.period}/$dark"
                            val toDays = { tab = JournalTab.Days }
                            item(key = "rows") { StatRows(figures, d.streak, countKey) }
                            item(key = "dots") { DotsCard(d.dotChart(period), period, toDays, showUnit = false) }
                            item(key = "heat") {
                                val heat = remember(d) { d.heatGrid(JOURNAL_HEAT_DAYS) }
                                if (heat != null) HeatCard(heat, d.today) else WhenCard(d.whenYouRead(), toDays)
                            }
                            item(key = "top") { TopBooksCard(figures.top, JOURNAL_TOP_BOOKS, refs, { bookSheet = it }, { tab = JournalTab.Books }, figures.topWords) }
                            item(key = "timeline") { TimelineCard(d.timelineDays(JOURNAL_TIMELINE_DAYS), d.today, toDays) }
                            item(key = "kept") { KeptStatsCard(model.cards, model.kinds, model.home.wordBooks, actions::openNotes, onWord = { w -> word = w }) }
                        }
                    }
                    JournalTab.Books -> {
                        item(key = "period") { PeriodSwitch(model.period, actions::period) }
                        val rows = model.journal?.books.orEmpty().sortedByDescending(JournalBookRow::seconds)
                        item(key = "books") {
                            if (rows.isEmpty()) {
                                HomeCard {
                                    Text(if (model.loading) "Asking Katana Desk…" else "Nothing read ${model.period.home.words.removePrefix("the ")} yet.", style = sansStyle(13.sp, color = p.mute))
                                }
                            } else {
                                HomeCard(padding = 12.dp) {
                                    rows.forEachIndexed { i, row -> JournalBookLine(row, refOf(row.bookId, row.title), last = i == rows.lastIndex) { bookSheet = it } }
                                }
                            }
                        }
                        onOlderJournal?.let { open ->
                            item(key = "older") {
                                SheetRow(icon = "journal", title = "Every sitting", text = "The full log: each sitting, your written entries, finished lists", onClick = open)
                            }
                        }
                    }
                }
            }
            if (showBottomBar) KatanaBottomBar(KatanaTab.Journal, actions::tab)
        }
        if (exportOpen) JournalExportSheet(actions, onDismiss = { exportOpen = false })
        word?.let { w -> WordSheet(w, states[w.word.lowercase(Locale.ROOT)], refs[w.bookId]?.title, homeActions, onDismiss = { word = null }) }
        bookSheet?.let { book -> BookSheet(book, homeActions, onDismiss = { bookSheet = null }) }
    }
}

/** Every book Home knows, by id, with the most it knows of each (as Home's own list). */
internal fun HomeDashboard.bookRefs(): Map<String, HomeBookRef> =
    ((recentlyAdded.map { it.ref().copy(size = it.size) } + (upNext + almostDone + recent + reading).map(HomeBook::ref)) + listOfNotNull(continueBook?.ref()))
        .associateBy { it.bookId }

@Composable
private fun NoJournal() {
    val p = LocalHomePalette.current
    HomeCard {
        Text("No reading yet", style = sansStyle(16.sp, FontWeight.Bold))
        Text("Read a few pages and your days show up here: when you read, which books, what you kept.", style = sansStyle(13.sp, color = p.mute), modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun PeriodSwitch(period: JournalPeriod, onPeriod: (JournalPeriod) -> Unit) {
    HomeSegments(JournalPeriod.entries.map { it to it.label }, period, onPeriod)
}

// ---------- days ----------

/** This week's seven days (.jstrip): the weekday, the date and a dot as big as the time read. */
@Composable
private fun DayStrip(days: List<JournalDay>, picked: String, today: String, onPick: (String) -> Unit) {
    val p = LocalHomePalette.current
    val most = days.maxOfOrNull(JournalDay::seconds)?.takeIf { it > 0 } ?: 1L
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        days.forEach { d ->
            val on = d.day == picked
            val shape = RoundedCornerShape(12.dp)
            val date = parseDay(d.day)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (on) p.ink else p.panel)
                    .then(if (on) Modifier else Modifier.border(1.dp, p.line, shape))
                    .clickable(role = Role.Tab, onClickLabel = "Show ${dayLabel(d.day)}") { onPick(d.day) }
                    .semantics {
                        selected = on
                        contentDescription = "${dayLabel(d.day)} · ${if (d.seconds > 0) formatSeconds(d.seconds) else "not read"}"
                    }
                    .padding(top = 7.dp, bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                val ink = if (on) p.bg else p.ink
                Text(if (d.day == today) "Today" else dayShort(d.day), style = monoStyle(10.sp, color = ink.copy(alpha = 0.7f)), maxLines = 1)
                Text("${date?.dayOfMonth ?: ""}", style = monoStyle(14.sp, FontWeight.SemiBold, ink), maxLines = 1)
                Box(Modifier.height(18.dp), contentAlignment = Alignment.Center) { TimeDot(d.seconds, most, 16.dp, if (on) p.bg else p.highlight) }
            }
        }
    }
}

/** The board's day dot: a ring when he didn't read, else a dot from 6 up to [max] by the square root of the time. */
@Composable
private fun TimeDot(seconds: Long, most: Long, max: Dp, color: Color) {
    val p = LocalHomePalette.current
    if (seconds <= 0L) {
        Box(Modifier.size(6.dp).clip(CircleShape).border(1.5.dp, p.mute.copy(alpha = 0.6f), CircleShape))
    } else {
        val size = 6f + (max.value - 6f) * sqrt(seconds.toFloat() / most).coerceIn(0f, 1f)
        Box(Modifier.size(size.dp).clip(CircleShape).background(color))
    }
}

/** A day's page (.jent): its figures, sittings, books, what he kept and the words he looked up. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayCard(
    day: JournalDay,
    today: String,
    cards: List<NoteCard>,
    kinds: List<NoteKind>,
    states: Map<String, HomeWordState>,
    refOf: (String, String) -> HomeBookRef,
    onBook: (HomeBookRef) -> Unit,
    onWord: (JournalWord) -> Unit,
    onCard: (NoteCard) -> Unit,
) {
    val p = LocalHomePalette.current
    val (weekday, date) = journalDayLabel(day.day, today)
    val zone = ZoneId.systemDefault()
    val kept = remember(day, cards) {
        cards.filter { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate().toString() == day.day }.sortedBy(NoteCard::createdAt)
    }
    HomeCard(padding = 12.dp) {
        Row(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                HomeLabel(weekday)
                Text(date, style = sansStyle(24.sp, FontWeight.ExtraBold).copy(letterSpacing = (-0.5).sp, lineHeight = 26.sp), maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (day.sittings.isNotEmpty() || day.seconds > 0) {
            // The board's phone .jfig: three equal columns, each figure from its column's left edge.
            Row(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                DayFigure(formatSeconds(day.seconds), "read", Modifier.weight(1f))
                DayFigure("${day.sittings.size}", if (day.sittings.size == 1) "sitting" else "sittings", Modifier.weight(1f))
                DayFigure("≈ ${formatCount(day.pages)}", "pages", Modifier.weight(1f))
            }
        }
        if (day.sittings.isEmpty() && day.seconds <= 0L) {
            Text("No reading this day.", style = sansStyle(14.sp, color = p.mute), modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
        } else {
            val end = barEndMinutes(day.sittings)
            SittingsBar(day.sittings, 26.dp, endMinutes = end)
            BarAxis(end)
            HomeLabel("Books", Modifier.padding(top = 14.dp, bottom = 4.dp))
            day.books.sortedByDescending(JournalDayBook::seconds).forEach { b ->
                val ref = refOf(b.bookId, b.title)
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Open ${b.title}") { onBook(ref) }.padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HomeCoverBox(ref, Modifier.width(30.dp), corner = 4.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(b.title, style = sansStyle(14.sp, FontWeight.SemiBold).copy(lineHeight = 18.sp, lineBreak = LineBreak.Heading), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            deviceDots(b.device).forEach { c -> Box(Modifier.size(7.dp).clip(CircleShape).background(c)) }
                            Text(deviceWords(b.device), style = sansStyle(12.sp, color = p.mute), maxLines = 1)
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(formatSeconds(b.seconds), style = monoStyle(12.5.sp, color = p.mute), maxLines = 1)
                        Text("≈ ${formatCount(b.pages)} pages", style = monoStyle(12.5.sp, color = p.mute), maxLines = 1)
                    }
                }
            }
        }
        if (kept.isNotEmpty()) {
            HomeLabel("Kept · ${kept.size}", Modifier.padding(top = 14.dp, bottom = 6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { kept.forEach { card -> NoteMini(card, kinds, onCard) } }
        } else if (day.kept.isNotEmpty()) {
            HomeLabel("Kept · ${day.kept.size}", Modifier.padding(top = 14.dp, bottom = 6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                day.kept.forEach { k -> NoteMini(keptCard(k, day.books), kinds, onCard) }
            }
        }
        if (day.words.isNotEmpty()) {
            HomeLabel("Words looked up · ${day.words.size}", Modifier.padding(top = 14.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                day.words.forEach { w -> WordChip(w, stateColor(states[w.word.lowercase(Locale.ROOT)])) { onWord(w) } }
            }
        }
    }
}

private fun keptCard(k: JournalKept, books: List<JournalDayBook>): NoteCard = NoteCard(
    key = k.uuid,
    deskUuid = k.uuid,
    bookKey = k.bookId,
    bookTitle = books.firstOrNull { it.bookId == k.bookId }?.title.orEmpty(),
    deskBookId = k.bookId,
    kind = k.kind,
    note = k.text,
    chapter = k.chapter,
)

@Composable
private fun DayFigure(value: String, label: String, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    Column(modifier = modifier) {
        Text(value, style = monoStyle(16.sp, FontWeight.SemiBold), maxLines = 1)
        Text(label, style = sansStyle(12.sp, color = p.mute), maxLines = 1)
    }
}

@Composable
private fun deviceDots(device: String): List<Color> {
    val p = LocalHomePalette.current
    return when (device.lowercase(Locale.ROOT)) {
        "both" -> listOf(p.pc, p.phone)
        "pc" -> listOf(p.pc)
        else -> listOf(p.phone)
    }
}

/** A kept card on a day (.nmini): its kind, the time, his own words (never the passage), where it is. */
@Composable
private fun NoteMini(card: NoteCard, kinds: List<NoteKind>, onClick: (NoteCard) -> Unit) {
    val p = LocalHomePalette.current
    val kind = kindOf(card.kind, kinds)
    val k = kindColor(kind)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.panel2)
            .drawBehind { drawRect(k, size = size.copy(height = 3.dp.toPx())) }
            .clickable(onClickLabel = "Open Notes") { onClick(card) }
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KindMark(kind)
            Box(Modifier.weight(1f))
            if (card.createdAt > 0L) Text(clockTime(card.createdAt), style = monoStyle(11.sp, color = p.mute), maxLines = 1)
        }
        if (card.note.isNotBlank()) {
            Text(card.note, style = sansStyle(13.5.sp).copy(lineHeight = 19.5.sp))
        } else {
            Text("A passage you kept" + (card.chapter.takeIf(String::isNotBlank)?.let { " in ${chapterShort(it)}" } ?: ""), style = sansStyle(13.5.sp, color = p.mute).copy(lineHeight = 19.5.sp))
        }
        val place = listOf(card.bookTitle, card.place).filter(String::isNotBlank).joinToString(" · ")
        if (place.isNotEmpty()) Text(place, style = monoStyle(11.5.sp, color = p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun stateColor(state: HomeWordState?): Color {
    val p = LocalHomePalette.current
    return when (state) {
        HomeWordState.Learned -> p.wordLearned
        HomeWordState.Learning -> p.wordLearning
        else -> p.wordNew
    }
}

@Composable
private fun WordChip(word: JournalWord, color: Color, onClick: () -> Unit) {
    val p = LocalHomePalette.current
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .border(1.dp, p.line, CircleShape)
            .clickable(role = Role.Button, onClickLabel = "What ${word.word} means", onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(word.word, style = sansStyle(13.sp), maxLines = 1)
    }
}

/** A word he looked up: the word, its meaning, where it's from, and the way to all his words. */
@Composable
private fun WordSheet(word: JournalWord, state: HomeWordState?, bookTitle: String?, actions: HomeActions, onDismiss: () -> Unit) {
    val p = LocalHomePalette.current
    KatanaSheet(onDismiss, word.word) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(stateColor(state)))
            HomeLabel(listOfNotNull((state ?: HomeWordState.New).label, bookTitle?.takeIf(String::isNotBlank)).joinToString(" · "))
        }
        Text(word.word, style = sansStyle(26.sp, FontWeight.ExtraBold).copy(letterSpacing = (-0.5).sp), modifier = Modifier.padding(top = 4.dp))
        Text(word.meaning.ifBlank { "No meaning saved for it yet." }, style = sansStyle(15.sp, color = if (word.meaning.isBlank()) p.mute else p.ink).copy(lineHeight = 22.sp), modifier = Modifier.padding(top = 6.dp))
        Row(modifier = Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HomePillButton("All words", {
                onDismiss()
                actions.openWords()
            })
            HomeGhostButton("Close", onDismiss)
        }
    }
}

// ---------- stats ----------

/** The period's four figures as rows (.pnl): label, the change beside it, the figure counting up. */
@Composable
private fun StatRows(figures: PeriodFigures, streak: HomeStreak, countKey: String) {
    val p = LocalHomePalette.current
    HomeCard(padding = 0.dp) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
            val rows = listOf(
                StatRow("Time read", figures.seconds.toDouble(), figures.change?.substringBefore(' ') ?: "", "$countKey/time") { formatSeconds(it.toLong()) },
                StatRow("Pages", figures.pages.toDouble(), figures.pagesChange?.substringBefore(' ') ?: figures.pagesNote, "$countKey/pages") { formatCount(it) },
                StatRow("Streak", streak.days.toDouble(), if (streak.best > 0) "best ${streak.best}" else "", "$countKey/streak") { "${formatCount(it)} d" },
                StatRow("Finished", figures.finished.toDouble(), figures.finishedWords, "$countKey/finished") { formatCount(it) },
            )
            rows.forEachIndexed { i, r ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HomeLabel(r.label, Modifier.weight(1f), size = 10.5.sp)
                    if (r.note.isNotBlank()) Text(r.note, style = sansStyle(12.sp, color = if (r.note.startsWith("+")) p.up else p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                    CountUpText(r.value, r.key, monoStyle(19.sp, FontWeight.SemiBold), format = r.format)
                }
                if (i < rows.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
            }
        }
    }
}

private class StatRow(val label: String, val value: Double, val note: String, val key: String, val format: (Double) -> String)

/** What he kept (.kbox): a little stack of index cards per kind (to Notes at that kind), and his words by stage. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeptStatsCard(cards: List<NoteCard>, kinds: List<NoteKind>, wordBooks: List<HomeWordBook>, onKind: (String?) -> Unit, onWord: (JournalWord) -> Unit) {
    val p = LocalHomePalette.current
    val words = remember(wordBooks) {
        wordBooks.flatMap { b -> b.words.map { it to b } }.sortedBy { (w, _) -> w.state.ordinal }
    }
    HomeCard {
        HomeCardHead("What you kept", "${formatCount(cards.size.toLong())} ${plural(cards.size, "card")} · ${formatCount(words.size.toLong())} ${plural(words.size, "word")}") {
            GoButton("Open Notes", { onKind(null) })
        }
        val counts = kinds.map { it to cards.count { c -> c.kind == it.id } }.filter { it.second > 0 }
        if (counts.isEmpty()) {
            Text("Highlight a passage or write a note and it lands here, by kind.", style = sansStyle(13.sp, color = p.mute))
        } else {
            Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp, start = 2.dp, end = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                counts.forEach { (kind, count) ->
                    val color = kindColor(kind)
                    val words = "$count ${if (count == 1) kind.name.lowercase(Locale.ROOT) else kind.name.lowercase(Locale.ROOT) + "s"}: open them in Notes"
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClickLabel = words, role = Role.Button) { onKind(kind.id) }
                            .semantics { contentDescription = words }
                            .padding(vertical = 6.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.width(44.dp).height(62.dp)) {
                            repeat(minOf(count, STACK_CARDS)) { i ->
                                Box(
                                    Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(bottom = (i * 9).dp)
                                        .rotate(StackTilt[i % StackTilt.size])
                                        .width(44.dp)
                                        .height(30.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(color)
                                        .drawBehind { drawRect(Color.Black.copy(alpha = 0.28f), size = size.copy(height = 1.dp.toPx())) },
                                )
                            }
                        }
                        Text("$count", style = monoStyle(15.sp, FontWeight.SemiBold), maxLines = 1)
                        Text(kind.name, style = sansStyle(11.sp, color = p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (words.isNotEmpty()) {
            HomeLabel("Words, by where you are with them", Modifier.padding(top = 14.dp, bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                words.take(MAX_WORD_DOTS).forEach { (w, b) ->
                    Box(
                        Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(stateColor(w.state))
                            .clickable(onClickLabel = "${w.word} · ${w.state.label} · ${b.title}") { onWord(JournalWord(w.word, w.meaning.orEmpty(), b.bookId)) },
                    )
                }
                if (words.size > MAX_WORD_DOTS) Text("+${words.size - MAX_WORD_DOTS}", style = monoStyle(11.sp, color = p.mute))
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).drawBehind { drawRect(p.line, size = size.copy(height = 1.dp.toPx())) }.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HomeWordState.entries.forEach { s ->
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${words.count { it.first.state == s }}", style = monoStyle(15.sp, FontWeight.SemiBold), maxLines = 1)
                        Text(s.label, style = sansStyle(11.5.sp, color = p.mute), maxLines = 1)
                    }
                }
            }
        }
    }
}

// ---------- books ----------

/** A book of the period (.pjb): cover, the title on two lines, time, pages, notes and words, how far, the percent. */
@Composable
private fun JournalBookLine(row: JournalBookRow, ref: HomeBookRef, last: Boolean, onBook: (HomeBookRef) -> Unit) {
    val p = LocalHomePalette.current
    val fraction = row.fraction ?: ref.fraction
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Open ${row.title}") { onBook(ref) }
            .then(if (last) Modifier else Modifier.drawBehind { drawRect(p.line, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - 1.dp.toPx()), size = size.copy(height = 1.dp.toPx())) })
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Tight columns so the title gets the room: 10 dp after the cover, 6 dp before the percent, the percent as
        // narrow as "100%" and set against the right edge. A title that still needs two lines breaks evenly.
        HomeCoverBox(ref, Modifier.width(34.dp), corner = 4.dp)
        Box(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(row.title, style = sansStyle(14.sp, FontWeight.SemiBold).copy(lineHeight = 18.sp, lineBreak = LineBreak.Heading), maxLines = 2, overflow = TextOverflow.Ellipsis)
            val parts = listOfNotNull(
                formatSeconds(row.seconds),
                "≈ ${formatCount(row.pages)} pages",
                row.notes.takeIf { it > 0 }?.let { "$it notes" },
                row.words.takeIf { it > 0 }?.let { "$it words" },
            )
            Text(parts.joinToString(" · "), style = sansStyle(11.5.sp, color = p.mute).copy(lineBreak = LineBreak.Heading), maxLines = 2)
            HomeProgress(fraction, Modifier.padding(top = 5.dp), height = 4.dp)
        }
        Box(Modifier.width(6.dp))
        Text("${percentOf(fraction)}%", style = monoStyle(12.sp, color = p.mute), maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 30.dp))
    }
}

// ---------- export ----------

@Composable
private fun JournalExportSheet(actions: JournalActions, onDismiss: () -> Unit) {
    val p = LocalHomePalette.current
    KatanaSheet(onDismiss, "Export") {
        Text("Export the journal", style = sansStyle(18.sp, FontWeight.ExtraBold))
        Text("Saves to a folder you pick on this device.", style = sansStyle(13.sp, color = p.mute))
        Box(Modifier.height(4.dp))
        val go = { choice: JournalExport ->
            onDismiss()
            actions.export(choice)
        }
        ExportRow("Journal · Markdown", "One file for each day you read") { go(JournalExport.Days) }
        ExportRow("Reading log · CSV", "One row per sitting") { go(JournalExport.ReadingLog) }
        ExportRow("Notes · Markdown", "One file per book") { go(JournalExport.Notes) }
        ExportRow("Everything · JSON", "Sittings, books, notes, words, goals") { go(JournalExport.Everything) }
    }
}

// ---------- the older journal in Katana's look ----------

/**
 * The app's older journal (Every sitting: each sitting, written entries, finished lists) in Katana's look. Its screens
 * read MaterialTheme and the kit's tokens, so this gives both from Home's palette: the plain dark or light ground,
 * 16-point panel cards, Geist, ink for the picked segment, the colour's accent for charts and its heat for reading
 * days. Short texts break into even lines, so no word sits alone on a last line.
 */
@Composable
fun KatanaOlderJournalTheme(colour: HomeColour, dark: Boolean, content: @Composable () -> Unit) {
    val p = remember(colour, dark) { homePalette(colour, dark) }
    val base = MaterialTheme.colorScheme
    val scheme = remember(p, base) {
        base.copy(
            primary = p.accent,
            onPrimary = p.onAccent,
            primaryContainer = p.panel2,
            onPrimaryContainer = p.ink,
            inversePrimary = p.accent,
            secondary = p.mute,
            onSecondary = p.bg,
            secondaryContainer = p.panel2,
            onSecondaryContainer = p.ink,
            tertiary = p.phone,
            onTertiary = p.bg,
            tertiaryContainer = p.panel2,
            onTertiaryContainer = p.ink,
            background = p.bg,
            onBackground = p.ink,
            surface = p.panel,
            onSurface = p.ink,
            surfaceVariant = p.panel2,
            onSurfaceVariant = p.mute,
            surfaceTint = p.panel,
            inverseSurface = p.ink,
            inverseOnSurface = p.bg,
            outline = p.line,
            outlineVariant = p.line,
            surfaceBright = p.panel2,
            surfaceDim = p.bg,
            surfaceContainerLowest = p.bg,
            surfaceContainerLow = p.panel,
            surfaceContainer = p.panel,
            surfaceContainerHigh = p.panel2,
            surfaceContainerHighest = p.panel2,
        )
    }
    val type = MaterialTheme.typography
    val typography = remember(type) { katanaTypography(type) }
    val semantic = LocalUnifiedReaderSemanticColors.current
    val presentation = LocalUnifiedReaderPresentationTokens.current
    CompositionLocalProvider(
        LocalHomePalette provides p,
        LocalUnifiedReaderSemanticColors provides semantic.copy(
            appBackground = p.bg,
            surfaceBase = p.panel,
            surfaceRaised = p.panel,
            surfaceCard = p.panel2,
            surfaceOverlay = p.panel2,
            surfaceSelected = p.ink,
            onSurfaceSelected = p.bg,
            readingDay = p.heat,
        ),
        LocalUnifiedReaderPresentationTokens provides presentation.copy(cardCornerRadius = KATANA_CARD_CORNER.dp),
        LocalUnifiedReaderThemeCharacter provides UnifiedReaderQuietCharacter,
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = MaterialTheme.shapes, content = content)
    }
}

/** The theme's type scale in Geist, sizes kept; every style but the one text fields write in breaks into even lines. */
private fun katanaTypography(t: Typography): Typography {
    fun TextStyle.katana(): TextStyle = copy(fontFamily = HomeSans, lineBreak = LineBreak.Heading)
    return Typography(
        displayLarge = t.displayLarge.katana(),
        displayMedium = t.displayMedium.katana(),
        displaySmall = t.displaySmall.katana(),
        headlineLarge = t.headlineLarge.katana(),
        headlineMedium = t.headlineMedium.katana(),
        headlineSmall = t.headlineSmall.katana(),
        titleLarge = t.titleLarge.katana(),
        titleMedium = t.titleMedium.katana(),
        titleSmall = t.titleSmall.katana(),
        bodyLarge = t.bodyLarge.copy(fontFamily = HomeSans),
        bodyMedium = t.bodyMedium.katana(),
        bodySmall = t.bodySmall.katana(),
        labelLarge = t.labelLarge.katana(),
        labelMedium = t.labelMedium.katana(),
        labelSmall = t.labelSmall.katana(),
    )
}

/** Geist and Geist Mono for the readers' note sheet (feature/annotations' LocalNoteSheetFonts). */
val KatanaNoteSheetFonts: NoteSheetFonts = NoteSheetFonts(sans = HomeSans, mono = HomeMono)

private const val KATANA_CARD_CORNER = 16

private val StackTilt = listOf(-4f, 3f, -2f, 5f)
private const val STACK_CARDS = 4
private const val MAX_WORD_DOTS = 180
private const val STRIP_DAYS = 7
private const val JOURNAL_HEAT_DAYS = 7
private const val JOURNAL_TIMELINE_DAYS = 3
private const val JOURNAL_TOP_BOOKS = 5
