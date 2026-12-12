package com.example.unifiedreader.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.unifiedreader.feature.annotations.NoteKind
import com.example.unifiedreader.feature.annotations.NoteKinds
import com.example.unifiedreader.feature.annotations.chapterName
import com.example.unifiedreader.feature.annotations.parseTags
import java.util.Locale
import kotlin.math.roundToInt

/** Everything the Notes screen draws. */
@Immutable
data class NotesUiModel(
    val cards: List<NoteCard> = emptyList(),
    val kinds: List<NoteKind> = NoteKinds.Defaults,
    /** His kinds come from Katana Desk (changed there) rather than this phone. */
    val kindsFromDesk: Boolean = false,
    val colour: HomeColour = HomeColour.Lime,
    val nowEpochMillis: Long = System.currentTimeMillis(),
)

/** The Notes exports (the board's EXPORTS.notes). */
enum class NotesExport { ThisBook, EveryBook, ByKind, Spreadsheet }

/** What the Notes screen's taps do. */
interface NotesActions {
    /** The passage of [card] in its page, or null when there is nothing more than the passage to show. */
    suspend fun peek(card: NoteCard): NotePeek?

    fun openInBook(card: NoteCard)

    fun saveCard(card: NoteCard, kind: String, tags: List<String>, note: String)

    fun review(card: NoteCard, keep: Boolean)

    fun export(choice: NotesExport, book: NotesBook?, cards: List<NoteCard>)

    fun saveKinds(kinds: List<NoteKind>)

    fun tab(tab: KatanaTab)

    object None : NotesActions {
        override suspend fun peek(card: NoteCard): NotePeek? = null
        override fun openInBook(card: NoteCard) = Unit
        override fun saveCard(card: NoteCard, kind: String, tags: List<String>, note: String) = Unit
        override fun review(card: NoteCard, keep: Boolean) = Unit
        override fun export(choice: NotesExport, book: NotesBook?, cards: List<NoteCard>) = Unit
        override fun saveKinds(kinds: List<NoteKind>) = Unit
        override fun tab(tab: KatanaTab) = Unit
    }
}

/** Where Notes opens: a kind (Journal's "What you kept"), a search (a tag), a book. Changing [key] applies it. */
@Immutable
data class NotesOpenAt(val key: Long, val view: NotesView? = null, val kind: String? = null, val query: String? = null, val bookKey: String? = null)

/**
 * Notes: every card he kept, from this phone and Katana Desk. Books (chapters in reading order) / All (newest first) /
 * Kinds (a box each); kind chips, book chips, search with a clear; a tap on a passage opens the peek scrolled to it;
 * Review (three a day) and Export (Markdown, CSV) in the head; a tap on a card's kind edits its kind, tags and note.
 */
@Composable
fun NotesScreen(
    model: NotesUiModel,
    actions: NotesActions,
    modifier: Modifier = Modifier,
    dark: Boolean = isSystemInDarkTheme(),
    showBottomBar: Boolean = true,
    cover: HomeCover? = null,
    openAt: NotesOpenAt? = null,
) {
    val palette = remember(model.colour, dark) { homePalette(model.colour, dark) }
    var view by rememberSaveable { mutableStateOf(NotesView.Book) }
    var kind by rememberSaveable { mutableStateOf(ALL_KINDS) }
    var bookKey by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var peekKey by rememberSaveable { mutableStateOf<String?>(null) }
    var editKey by rememberSaveable { mutableStateOf<String?>(null) }
    var reviewOpen by rememberSaveable { mutableStateOf(false) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    var kindsOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openAt?.key) {
        openAt ?: return@LaunchedEffect
        openAt.view?.let { view = it }
        openAt.kind?.let { kind = it }
        openAt.query?.let { query = it }
        openAt.bookKey?.let { bookKey = it }
    }
    val provided: Array<ProvidedValue<*>> = arrayOf<ProvidedValue<*>>(LocalHomePalette provides palette) + (cover?.let { arrayOf<ProvidedValue<*>>(LocalHomeCover provides it) } ?: emptyArray())
    CompositionLocalProvider(*provided) {
        val p = palette
        val books = remember(model.cards) { model.cards.books() }
        val current = books.firstOrNull { it.key == bookKey } ?: books.firstOrNull()
        val shown = remember(model.cards, kind, query, model.kinds) { model.cards.matching(kind, query, model.kinds) }
        val byKey = remember(model.cards) { model.cards.associateBy(NoteCard::key) }
        val clear = {
            query = ""
            kind = ALL_KINDS
        }
        val onTag: (String) -> Unit = { tag ->
            query = "#$tag"
            kind = ALL_KINDS
        }
        Column(modifier = modifier.fillMaxSize().background(p.bg)) {
            val list = rememberLazyListState()
            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "head") {
                    PhoneHead("Notes", "${formatCount(model.cards.size.toLong())} ${plural(model.cards.size, "card")} · ${books.size} ${plural(books.size, "book")}") {
                        PhoneIconButton("review", "Review", { reviewOpen = true })
                        PhoneIconButton("export", "Export", { exportOpen = true })
                    }
                }
                item(key = "search") { SearchField(query, { query = it }, "Search notes and #tags") }
                item(key = "seg") { HomeSegments(NotesView.entries.map { it to it.label }, view, { view = it }) }
                item(key = "kinds") {
                    SidewaysRow {
                        KindChip("All", null, model.cards.size, kind == ALL_KINDS, { kind = ALL_KINDS })
                        model.kinds.forEach { k ->
                            val count = model.cards.count { it.kind == k.id }
                            if (count > 0) KindChip(k.name, kindColor(k), count, kind == k.id, { kind = if (kind == k.id) ALL_KINDS else k.id })
                        }
                        KindChip("Edit kinds", null, null, false, { kindsOpen = true }, dashed = true, icon = "edit")
                    }
                }
                if (view == NotesView.Book && books.isNotEmpty()) {
                    item(key = "books") {
                        SidewaysRow {
                            books.forEach { b -> HomeChip(b.title, b.key == current?.key, { bookKey = b.key }, count = b.count) }
                        }
                    }
                }
                when {
                    model.cards.isEmpty() -> item(key = "none") { NothingYet() }
                    else -> notesBody(view, shown, current, model.kinds, query, kind, clear, onTag, { peekKey = it.key }, { editKey = it.key }, actions::openInBook)
                }
            }
            if (showBottomBar) KatanaBottomBar(KatanaTab.Notes, actions::tab)
        }
        peekKey?.let { key -> byKey[key]?.let { card -> PeekSheet(card, model.kinds, actions, onDismiss = { peekKey = null }) } }
        editKey?.let { key -> byKey[key]?.let { card -> EditCardSheet(card, model.kinds, actions, onDismiss = { editKey = null }) } }
        if (reviewOpen) ReviewSheet(model, actions, onTag, onDismiss = { reviewOpen = false })
        if (exportOpen) NotesExportSheet(current, model.cards, actions, onDismiss = { exportOpen = false })
        if (kindsOpen) KindsSheet(model, actions, onDismiss = { kindsOpen = false })
        BackHandler(enabled = query.isNotEmpty() || kind != ALL_KINDS) { clear() }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.notesBody(
    view: NotesView,
    shown: List<NoteCard>,
    book: NotesBook?,
    kinds: List<NoteKind>,
    query: String,
    kind: String,
    clear: () -> Unit,
    onTag: (String) -> Unit,
    onPeek: (NoteCard) -> Unit,
    onEdit: (NoteCard) -> Unit,
    onOpen: (NoteCard) -> Unit,
) {
    val empty = { item(key = "empty") { NothingMatches(query, kind.takeIf { it != ALL_KINDS }?.let { kindOf(it, kinds).name }, clear) } }
    when (view) {
        NotesView.All -> {
            val list = shown.sortedByDescending(NoteCard::createdAt)
            if (list.isEmpty()) empty()
            items(list, key = { "c:" + it.key }) { card -> NoteCardView(card, kinds, showBook = true, onPeek, onEdit, onOpen, onTag) }
        }
        NotesView.Kind -> {
            val groups = kinds.mapNotNull { k -> shown.filter { it.kind == k.id }.takeIf(List<NoteCard>::isNotEmpty)?.let { k to it.sortedByDescending(NoteCard::createdAt) } }
            if (groups.isEmpty()) empty()
            groups.forEach { (k, list) ->
                item(key = "k:" + k.id) { KindBoxHead(k, list.size) }
                items(list, key = { "kc:" + it.key }) { card -> NoteCardView(card, kinds, showBook = true, onPeek, onEdit, onOpen, onTag) }
            }
        }
        NotesView.Book -> {
            val list = shown.filter { it.bookKey == book?.key }
            if (list.isEmpty()) empty()
            list.chapters().forEachIndexed { i, (chapter, cards) ->
                item(key = "ch:$i:$chapter") { ChapterHead(chapter, cards.size) }
                items(cards, key = { "bc:" + it.key }) { card -> NoteCardView(card, kinds, showBook = false, onPeek, onEdit, onOpen, onTag) }
            }
        }
    }
}

// The board's .nch: the chapter, a rule across, the count at the cards' right edge. A long chapter wraps, never cut.
@Composable
private fun ChapterHead(chapter: String, count: Int) {
    val p = LocalHomePalette.current
    Layout(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        content = {
            Text(chapterHeading(chapter).uppercase(Locale.ROOT), style = monoStyle(12.sp, FontWeight.SemiBold, p.mute).copy(letterSpacing = 0.5.sp, lineBreak = PassageBreak))
            Box(Modifier.background(p.line))
            Text("$count ${plural(count, "card")}".uppercase(Locale.ROOT), style = monoStyle(12.sp, FontWeight.SemiBold, p.mute), maxLines = 1, softWrap = false)
        },
    ) { measurables, constraints ->
        val gap = HEAD_GAP.roundToPx()
        val minRule = HEAD_MIN_RULE.roundToPx()
        val countBox = measurables[2].measure(Constraints())
        val titleRoom = if (constraints.hasBoundedWidth) {
            (constraints.maxWidth - countBox.width - 2 * gap - minRule).coerceAtLeast(0)
        } else {
            Constraints.Infinity
        }
        val title = measurables[0].measure(Constraints(maxWidth = titleRoom))
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else title.width + 2 * gap + minRule + countBox.width
        val ruleWidth = (width - title.width - countBox.width - 2 * gap).coerceAtLeast(0)
        val rule = measurables[1].measure(Constraints.fixed(ruleWidth, 1.dp.roundToPx()))
        val height = maxOf(title.height, countBox.height)
        layout(width, height) {
            title.place(0, (height - title.height) / 2)
            rule.place(title.width + gap, (height - rule.height) / 2)
            countBox.place(width - countBox.width, (height - countBox.height) / 2)
        }
    }
}

@Composable
private fun KindBoxHead(kind: NoteKind, count: Int) {
    val p = LocalHomePalette.current
    Row(modifier = Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(kindColor(kind)))
        Text(kind.name, style = sansStyle(16.sp, FontWeight.Bold))
        Text("$count", style = monoStyle(12.sp, FontWeight.SemiBold, p.mute))
    }
}

@Composable
private fun NothingMatches(query: String, kind: String?, onClear: () -> Unit) {
    val p = LocalHomePalette.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val words = "Nothing matches" + (if (query.isNotBlank()) " “$query”" else "") + (kind?.let { " in $it" } ?: "") + "."
        Text(words, style = sansStyle(14.sp, color = p.mute), textAlign = TextAlign.Center)
        HomeChip("Show every card", false, onClear)
    }
}

@Composable
private fun NothingYet() {
    val p = LocalHomePalette.current
    HomeCard {
        Text("Nothing kept yet", style = sansStyle(16.sp, FontWeight.Bold))
        Text(
            "Highlight a passage or write a note in a book and it shows here, with what you kept on your PC.",
            style = sansStyle(13.sp, color = p.mute),
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** One card (.ncard): its kind on a coloured top line, the passage apart from his words, tags, place, "In the book". */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun NoteCardView(
    card: NoteCard,
    kinds: List<NoteKind>,
    showBook: Boolean,
    onPeek: (NoteCard) -> Unit,
    onEdit: (NoteCard) -> Unit,
    onOpen: (NoteCard) -> Unit,
    onTag: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalHomePalette.current
    val kind = kindOf(card.kind, kinds)
    val k = kindColor(kind)
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.panel)
            .border(1.dp, p.line, shape)
            .drawBehind { drawRect(k, size = size.copy(height = 3.dp.toPx())) }
            .combinedClickable(onClick = {}, onLongClick = { onEdit(card) }, onLongClickLabel = "Edit the card")
            .padding(start = 16.dp, end = 16.dp, top = 15.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClickLabel = "Change its kind, tags and note", role = Role.Button) { onEdit(card) }
                    .padding(vertical = 2.dp, horizontal = 2.dp),
            ) { KindMark(kind) }
            Box(Modifier.weight(1f))
            val day = cardDay(card.createdAt, weekday = !showBook)
            Text(if (showBook) "${shortTitle(card.bookTitle)} · $day" else day, style = monoStyle(11.sp, color = p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (card.text.isNotBlank()) {
            Text(
                text = marked(card.text.trim(), k),
                style = serifStyle(16.5.sp).copy(lineBreak = PassageBreak),
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(onClickLabel = "See it in the book", role = Role.Button) { onPeek(card) },
            )
        }
        if (card.note.isNotBlank()) {
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Box(Modifier.width(2.dp).fillMaxHeight().background(k))
                Text(card.note, style = sansStyle(14.sp).copy(lineHeight = 21.sp, lineBreak = PassageBreak), modifier = Modifier.padding(start = 10.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
        // Rows end at the right: when the place and "In the book" go to a row of their own, they stay at the card's edge.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            card.tags.forEach { tag ->
                Text(
                    "#$tag",
                    style = monoStyle(11.5.sp, color = p.mute),
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.panel2)
                        .clickable(onClickLabel = "Every card tagged #$tag", role = Role.Button) { onTag(tag) }
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            Box(Modifier.weight(1f))
            PlaceAndOpen(card.placeOptions, { if (card.text.isNotBlank()) onPeek(card) else onOpen(card) }, Modifier.align(Alignment.CenterVertically))
        }
    }
}

/**
 * The footer's right end: where the card is ("ch. VIII · p. 23") and "In the book". Of [places] (the fullest first) the
 * first that fits beside the button shows; one that fits nowhere is left out rather than cut.
 */
@Composable
private fun PlaceAndOpen(places: List<String>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    Layout(
        modifier = modifier,
        content = {
            InTheBook(onOpen)
            places.forEach { Text(it, style = monoStyle(11.5.sp, color = p.mute), maxLines = 1, softWrap = false) }
        },
    ) { measurables, constraints ->
        val gap = PLACE_GAP.roundToPx()
        val button = measurables[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val room = if (constraints.hasBoundedWidth) constraints.maxWidth - button.width - gap else Int.MAX_VALUE
        val label = measurables.drop(1).asSequence().map { it.measure(Constraints()) }.firstOrNull { it.width <= room }
        val width = button.width + (label?.let { it.width + gap } ?: 0)
        val height = maxOf(button.height, label?.height ?: 0)
        layout(width, height) {
            if (label != null) label.place(0, (height - label.height) / 2)
            button.place(width - button.width, (height - button.height) / 2)
        }
    }
}

@Composable
private fun InTheBook(onClick: () -> Unit) {
    val p = LocalHomePalette.current
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .border(1.dp, p.line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("In the book", style = sansStyle(12.5.sp, FontWeight.SemiBold), maxLines = 1)
        HomeIcon("go", p.ink, Modifier.size(11.dp))
    }
}

internal fun marked(text: String, color: Color): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(background = color.copy(alpha = MARK_ALPHA))) { append(text) }
}

/** "Zarathustra" for "Thus Spake Zarathustra" as the board's card heads shorten it: the last word of a long title. */
internal fun shortTitle(title: String): String =
    if (title.length <= SHORT_TITLE) title else title.split(' ').lastOrNull { it.length > 3 }?.takeIf { it.length <= SHORT_TITLE } ?: (title.take(SHORT_TITLE - 1) + "…")

internal fun plural(n: Int, word: String): String = if (n == 1) word else word + "s"

// ---------- the peek ----------

@Composable
private fun PeekSheet(card: NoteCard, kinds: List<NoteKind>, actions: NotesActions, onDismiss: () -> Unit) {
    val p = LocalHomePalette.current
    val kind = kindOf(card.kind, kinds)
    val k = kindColor(kind)
    var peek by remember(card.key) { mutableStateOf<NotePeek?>(null) }
    var asked by remember(card.key) { mutableStateOf(false) }
    LaunchedEffect(card.key) {
        peek = actions.peek(card)
        asked = true
    }
    KatanaSheet(onDismiss, "The passage in ${card.bookTitle}") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HomeCoverBox(HomeBookRef(card.itemId ?: card.deskBookId ?: card.bookKey, card.bookTitle, card.bookAuthor), Modifier.width(38.dp), corner = 4.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(card.bookTitle, style = sansStyle(17.sp, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                // The board's "ch. III · p. 23 · kept Sun 29 Nov": the page's own chapter and page when the desk sends them,
                // else the card's.
                val place = chapterPlace(
                    chapter = peek?.chapter?.takeIf { chapterName(it) != null } ?: card.chapter,
                    page = peek?.page?.takeIf(String::isNotBlank) ?: card.page,
                )
                val kept = cardDay(card.createdAt).takeIf(String::isNotBlank)?.let { "kept $it" }
                Text(listOfNotNull(place, kept).joinToString(" · "), style = monoStyle(11.5.sp, color = p.mute).copy(lineBreak = PassageBreak))
            }
        }
        Box(Modifier.height(12.dp))
        PeekPage(card, peek, asked, k)
        Box(Modifier.height(12.dp))
        Column(modifier = Modifier.fillMaxWidth().drawBehind { drawRect(k, size = size.copy(width = 3.dp.toPx())) }.padding(start = 12.dp, top = 2.dp, bottom = 2.dp)) {
            KindMark(kind, if (card.note.isNotBlank()) " · your note" else "")
            if (card.note.isNotBlank()) Text(card.note, style = sansStyle(14.5.sp).copy(lineHeight = 21.sp, lineBreak = PassageBreak), modifier = Modifier.padding(top = 5.dp))
        }
        Row(modifier = Modifier.padding(top = 14.dp)) {
            HomePillButton("Open in the book", {
                onDismiss()
                actions.openInBook(card)
            })
        }
    }
}

internal fun chapterShort(chapter: String): String = chapterPlace(chapter, null).orEmpty()

/** The page around the passage, opened scrolled to it; what is past his place stays hidden. */
@Composable
private fun PeekPage(card: NoteCard, peek: NotePeek?, asked: Boolean, k: Color) {
    val p = LocalHomePalette.current
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val line = with(density) { PEEK_LINE.toPx() }
    val pad = with(density) { PEEK_PAD.toPx() }
    // Every line of the page and where it sits, for the edge fade.
    val lines = remember(card.key, peek) { mutableStateMapOf<Int, List<PeekBand>>() }
    var paraTop by remember(card.key, peek) { mutableIntStateOf(-1) }
    var markTop by remember(card.key, peek) { mutableIntStateOf(-1) }
    // The marked line opens one line below the top edge: whole, and clear of the fade.
    LaunchedEffect(paraTop, markTop) {
        if (paraTop >= 0 && markTop >= 0) scroll.scrollTo((pad + paraTop + markTop - line).roundToInt().coerceAtLeast(0))
    }
    val para = peek?.para?.takeIf(String::isNotBlank) ?: card.text.trim()
    val start = if (peek != null && peek.para.isNotBlank()) peek.markStart else 0
    val end = if (peek != null && peek.para.isNotBlank()) peek.markEnd else para.length
    val text = buildAnnotatedString {
        append(para.substring(0, start.coerceIn(0, para.length)))
        withStyle(SpanStyle(background = k.copy(alpha = MARK_ALPHA))) { append(para.substring(start.coerceIn(0, para.length), end.coerceIn(start, para.length))) }
        append(para.substring(end.coerceIn(0, para.length)))
    }
    val serif = serifStyle(15.5.sp).copy(lineHeight = PEEK_LINE, lineBreak = PassageBreak)
    val muted = serif.copy(color = p.mute)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 300.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(p.panel2),
    ) {
        Column(
            modifier = Modifier.peekEdges(scroll, lines, line, pad).verticalScroll(scroll).padding(horizontal = 16.dp, vertical = PEEK_PAD),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            peek?.before?.takeIf(String::isNotBlank)?.let { before ->
                PeekText(before, muted, PEEK_BEFORE, lines, PeekSoft.In)
            }
            var mainLayout by remember(card.key, peek) { mutableStateOf<TextLayoutResult?>(null) }
            Text(
                text,
                style = serif,
                modifier = Modifier.onPlaced { c ->
                    paraTop = c.positionInParent().y.toInt()
                    mainLayout?.let { lines.keep(PEEK_MAIN, peekBands(c.positionInParent().y, it, PeekSoft.None)) }
                },
                onTextLayout = { layout: TextLayoutResult ->
                    mainLayout = layout
                    markTop = layout.getLineTop(layout.getLineForOffset(start.coerceIn(0, maxOf(0, para.length - 1)))).toInt()
                },
            )
            when {
                peek == null && !asked -> Text("Finding the page…", style = sansStyle(12.5.sp, color = p.mute), modifier = Modifier.peekRow(lines))
                peek?.hidden == true -> Row(modifier = Modifier.peekRow(lines), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeIcon("eye", p.mute, Modifier.size(14.dp))
                    Text("The rest stays hidden: you haven't read past here yet.", style = sansStyle(12.5.sp, FontWeight.Medium, p.mute))
                }
                peek?.after?.isNotBlank() == true -> PeekText(peek.after, muted, PEEK_AFTER, lines, PeekSoft.Out)
            }
        }
    }
}

/** A line of the peek's page (or a row that isn't text): its top and bottom in the page, and how much it shows. */
private data class PeekBand(val top: Float, val bottom: Float, val alpha: Float)

/** The board's soft paragraphs: the one before comes in from faint, line by line; the one after goes out to faint. */
private enum class PeekSoft { None, In, Out }

private fun peekBands(top: Float, layout: TextLayoutResult, soft: PeekSoft): List<PeekBand> {
    val n = layout.lineCount
    return List(n) { i ->
        val step = if (n <= 1) 1f else i / (n - 1f)
        val alpha = when (soft) {
            PeekSoft.None -> 1f
            PeekSoft.In -> SOFT_FAINT + (1f - SOFT_FAINT) * (if (n <= 1) 1f else step)
            PeekSoft.Out -> 1f - (1f - SOFT_FAINT) * step
        }
        PeekBand(top + layout.getLineTop(i), top + layout.getLineBottom(i), alpha)
    }
}

@Composable
private fun PeekText(text: String, style: TextStyle, part: Int, lines: MutableMap<Int, List<PeekBand>>, soft: PeekSoft) {
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text,
        style = style,
        modifier = Modifier.onPlaced { c -> layout?.let { lines.keep(part, peekBands(c.positionInParent().y, it, soft)) } },
        onTextLayout = { layout = it },
    )
}

/** A row under the passage (finding the page, the rest hidden): one band of its own for the edge fade. */
private fun Modifier.peekRow(lines: MutableMap<Int, List<PeekBand>>): Modifier = onPlaced { c ->
    val y = c.positionInParent().y
    lines.keep(PEEK_ROW, listOf(PeekBand(y, y + c.size.height, 1f)))
}

/** Stores a part's lines only when they moved or changed, so a placement alone doesn't redraw the page. */
private fun MutableMap<Int, List<PeekBand>>.keep(part: Int, bands: List<PeekBand>) {
    if (this[part] != bands) this[part] = bands
}

// The board's .ppin mask, line by line: where there is more to scroll, each line fades as a whole as it nears the edge,
// gone by the time the edge would cut it, so no line ever shows sliced (its tails lost) at the top or the bottom. Each
// line keeps one alpha across its height. The fade grows in over the page's own padding, so at either end of the page
// the edge stays sharp.
private fun Modifier.peekEdges(scroll: ScrollState, lines: Map<Int, List<PeekBand>>, line: Float, pad: Float): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        val h = size.height
        val atTop = (scroll.value / pad).coerceIn(0f, 1f)
        val atBottom = ((scroll.maxValue - scroll.value) / pad).coerceIn(0f, 1f)
        lines.values.forEach { part ->
            part.forEach { band ->
                val top = pad + band.top - scroll.value
                val bottom = pad + band.bottom - scroll.value
                if (bottom > 0f && top < h) {
                    val fromTop = 1f - atTop * (1f - (top / line).coerceIn(0f, 1f))
                    val fromBottom = 1f - atBottom * (1f - ((h - bottom) / line).coerceIn(0f, 1f))
                    val alpha = band.alpha * minOf(fromTop, fromBottom)
                    if (alpha < 1f) {
                        drawRect(Color.Black.copy(alpha = alpha), topLeft = Offset(0f, top), size = Size(size.width, bottom - top), blendMode = BlendMode.DstIn)
                    }
                }
            }
        }
    }

// ---------- editing a card ----------

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun EditCardSheet(card: NoteCard, kinds: List<NoteKind>, actions: NotesActions, onDismiss: () -> Unit) {
    val p = LocalHomePalette.current
    var kind by remember(card.key) { mutableStateOf(card.kind) }
    var tags by remember(card.key) { mutableStateOf(card.tags.joinToString(" ") { "#$it" }) }
    var note by remember(card.key) { mutableStateOf(card.note) }
    KatanaSheet(onDismiss, "Edit the card") {
        Text("Edit the card", style = sansStyle(18.sp, FontWeight.ExtraBold))
        Text(card.bookTitle + (card.place.takeIf(String::isNotEmpty)?.let { " · $it" } ?: ""), style = sansStyle(13.sp, color = p.mute).copy(lineBreak = PassageBreak))
        HomeLabel("Kind", Modifier.padding(top = 14.dp, bottom = 6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            kinds.forEach { k -> KindChip(k.name, kindColor(k), null, kind == k.id, { kind = k.id }) }
        }
        HomeLabel("Tags", Modifier.padding(top = 14.dp, bottom = 6.dp))
        SheetField(tags, { tags = it }, "#decisions #war", singleLine = true)
        HomeLabel(if (card.text.isBlank()) "Your note" else "Your note (optional)", Modifier.padding(top = 14.dp, bottom = 6.dp))
        SheetField(note, { note = it }, "What it makes you think", singleLine = false)
        Row(modifier = Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HomePillButton("Save", {
                actions.saveCard(card, kind, parseTags(tags), note.trim())
                onDismiss()
            })
            HomeGhostButton("Cancel", onDismiss)
        }
    }
}

@Composable
internal fun SheetField(value: String, onValue: (String) -> Unit, placeholder: String, singleLine: Boolean, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (singleLine) 42.dp else 92.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(p.panel2)
            .border(1.dp, p.line, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp),
    ) {
        if (value.isEmpty()) Text(placeholder, style = sansStyle(14.sp, color = p.mute))
        BasicTextField(
            value = value,
            onValueChange = onValue,
            singleLine = singleLine,
            textStyle = sansStyle(14.sp),
            cursorBrush = SolidColor(p.ink),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
        )
    }
}

// ---------- review ----------

@Composable
private fun ReviewSheet(model: NotesUiModel, actions: NotesActions, onTag: (String) -> Unit, onDismiss: () -> Unit) {
    val p = LocalHomePalette.current
    val picked = remember { mutableStateListOf<String>().apply { addAll(reviewPick(model.cards, model.nowEpochMillis).map(NoteCard::key)) } }
    var at by remember { mutableIntStateOf(0) }
    var kept by remember { mutableIntStateOf(0) }
    var gone by remember { mutableIntStateOf(0) }
    val byKey = model.cards.associateBy(NoteCard::key)
    KatanaSheet(onDismiss, "Review") {
        if (picked.isEmpty()) {
            HomeLabel("Review")
            Text("Nothing to review today", style = sansStyle(26.sp, FontWeight.ExtraBold).copy(lineHeight = 29.sp), modifier = Modifier.padding(vertical = 2.dp))
            Text("Cards you keep come back a month later; new ones join as you make them.", style = sansStyle(14.sp, color = p.mute))
            Row(modifier = Modifier.padding(top = 14.dp)) { HomeGhostButton("Close", onDismiss) }
            return@KatanaSheet
        }
        ReviewBar(picked.size, at)
        Box(Modifier.height(12.dp))
        if (at >= picked.size) {
            HomeLabel("Review")
            Text(if (picked.size == REVIEW_A_DAY) "That's today's three" else "That's today's cards", style = sansStyle(26.sp, FontWeight.ExtraBold).copy(lineHeight = 29.sp, letterSpacing = (-0.5).sp), modifier = Modifier.padding(vertical = 2.dp))
            Text("Kept $kept, let $gone go. Kept cards come back in a month; the others stay in Notes but leave Review.", style = sansStyle(14.sp, color = p.mute))
            Row(modifier = Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HomePillButton("Start again", {
                    val next = reviewPick(model.cards, System.currentTimeMillis()).map(NoteCard::key)
                    picked.clear()
                    picked.addAll(next)
                    at = 0
                    kept = 0
                    gone = 0
                })
                HomeGhostButton("Close", onDismiss)
            }
            return@KatanaSheet
        }
        val card = byKey[picked[at]]
        HomeLabel("Review · ${at + 1} of ${picked.size}")
        Box(Modifier.height(8.dp))
        if (card != null) NoteCardView(card, model.kinds, showBook = true, onPeek = {}, onEdit = {}, onOpen = {}, onTag = { tag -> onDismiss(); onTag(tag) })
        Row(modifier = Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HomePillButton("Keep", {
                card?.let { actions.review(it, keep = true) }
                kept++
                at++
            })
            HomeGhostButton("Let it go", {
                card?.let { actions.review(it, keep = false) }
                gone++
                at++
            })
        }
    }
}

@Composable
private fun ReviewBar(count: Int, at: Int) {
    val p = LocalHomePalette.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(count) { i -> Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(3.dp)).background(if (i <= at) p.ink else p.faint)) }
    }
}

// ---------- export ----------

@Composable
private fun NotesExportSheet(book: NotesBook?, cards: List<NoteCard>, actions: NotesActions, onDismiss: () -> Unit) {
    val p = LocalHomePalette.current
    KatanaSheet(onDismiss, "Export") {
        Text("Export your notes", style = sansStyle(18.sp, FontWeight.ExtraBold))
        Text("Saves to a folder you pick on this device.", style = sansStyle(13.sp, color = p.mute))
        Box(Modifier.height(4.dp))
        val go = { choice: NotesExport ->
            onDismiss()
            actions.export(choice, book, cards)
        }
        if (book != null) ExportRow("${book.title} · Markdown", "One file in reading order, ready for Obsidian") { go(NotesExport.ThisBook) }
        ExportRow("Every book · Markdown", "One file per book") { go(NotesExport.EveryBook) }
        ExportRow("By kind · Markdown", "Ideas, questions… one file each") { go(NotesExport.ByKind) }
        ExportRow("Spreadsheet · CSV", "One row per card") { go(NotesExport.Spreadsheet) }
    }
}

// ---------- kinds ----------

@Composable
private fun KindsSheet(model: NotesUiModel, actions: NotesActions, onDismiss: () -> Unit) {
    val p = LocalHomePalette.current
    val list = remember { mutableStateListOf<NoteKind>().apply { addAll(model.kinds) } }
    KatanaSheet(onDismiss, "Edit kinds") {
        Text("Kinds", style = sansStyle(18.sp, FontWeight.ExtraBold))
        if (model.kindsFromDesk) {
            Text(
                "Your kinds come from Katana Desk, so your PC and this device use the same ones. Add, rename or recolour them " +
                    "there: Settings › Notes. A plain highlight needs no kind.",
                style = sansStyle(13.sp, color = p.mute),
            )
            model.kinds.forEach { k ->
                SheetRow(null, k.name, "", null) { Box(Modifier.size(14.dp).clip(CircleShape).background(kindColor(k))) }
            }
            Row(modifier = Modifier.padding(top = 14.dp)) { HomeGhostButton("Close", onDismiss) }
            return@KatanaSheet
        }
        Text("Add a kind, rename one or change its colour (tap the dot). A plain highlight needs no kind.", style = sansStyle(13.sp, color = p.mute))
        list.forEachIndexed { i, k ->
            Row(
                modifier = Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, p.line, RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable(onClickLabel = "Change the colour of ${k.name}", role = Role.Button) {
                            val next = KindPalette[(KindPalette.indexOf(k.color.lowercase(Locale.ROOT)) + 1).mod(KindPalette.size)]
                            list[i] = k.copy(color = next)
                        },
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(16.dp).clip(CircleShape).background(kindColor(k))) }
                SheetField(k.name, { list[i] = k.copy(name = it) }, "Name", singleLine = true, modifier = Modifier.weight(1f))
                if (k.id != NoteKinds.PLAIN) {
                    Box(
                        modifier = Modifier.size(30.dp).clip(CircleShape).clickable(onClickLabel = "Remove ${k.name}", role = Role.Button) { list.removeAt(i) },
                        contentAlignment = Alignment.Center,
                    ) { Text("✕", style = sansStyle(13.sp, color = p.mute)) }
                }
            }
        }
        Row(modifier = Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HomeGhostButton("Add a kind", {
                val id = "k" + System.currentTimeMillis().toString(36)
                list.add(list.size - (if (list.lastOrNull()?.id == NoteKinds.PLAIN) 1 else 0), NoteKind(id, "New kind", KindPalette[list.size % KindPalette.size]))
            })
            HomePillButton("Save", {
                actions.saveKinds(list.map { it.copy(name = it.name.trim().ifBlank { "Kind" }) })
                onDismiss()
            })
        }
    }
}

private val KindPalette = listOf("#ff8a6b", "#ffd84d", "#7cc4ff", "#ff9cc8", "#8fd9a8", "#b79cff", "#59dde6", "#ffb347", "#c8f26a", "#f3f1ed")

/**
 * Balanced line breaks for passages and notes (and the heads that wrap): the lines come out even, so a paragraph never
 * ends on a lone last word. LineBreak.Paragraph's HighQuality strategy leaves the last line free; Balanced weighs it too.
 */
internal val PassageBreak = LineBreak(
    strategy = LineBreak.Strategy.Balanced,
    strictness = LineBreak.Strictness.Strict,
    wordBreak = LineBreak.WordBreak.Default,
)

private val HEAD_GAP = 10.dp
private val HEAD_MIN_RULE = 24.dp
private val PLACE_GAP = 8.dp

// The passage's line height (its text is 15.5 on 25), and the page's padding above and below it.
private val PEEK_LINE = 25.sp
private val PEEK_PAD = 14.dp

// The peek's parts, for its line map; the faintest a soft paragraph's far line gets.
private const val PEEK_BEFORE = 0
private const val PEEK_MAIN = 1
private const val PEEK_AFTER = 2
private const val PEEK_ROW = 3
private const val SOFT_FAINT = 0.35f

private const val MARK_ALPHA = 0.32f
private const val SHORT_TITLE = 16
