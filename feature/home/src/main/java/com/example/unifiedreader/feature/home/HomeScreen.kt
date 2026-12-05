package com.example.unifiedreader.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Home: the app's first screen. Three layouts and six colours (the board's), the figures from Katana Desk when paired
 * (or the phone's own), the word web, and the Layout and colour sheet. [cover] draws a book's cover from the app's
 * cover cache; without it a plain stand-in shows.
 */
@Composable
fun HomeScreen(
    model: HomeUiModel,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    dark: Boolean = isSystemInDarkTheme(),
    showBottomBar: Boolean = true,
    cover: HomeCover? = null,
) {
    val palette = remember(model.colour, dark) { homePalette(model.colour, dark) }
    var period by rememberSaveable { mutableStateOf(HomePeriod.Week) }
    var webOpen by rememberSaveable { mutableStateOf(false) }
    var webBook by rememberSaveable { mutableStateOf<String?>(null) }
    var webWord by rememberSaveable { mutableStateOf<String?>(null) }
    var layoutSheet by rememberSaveable { mutableStateOf(false) }
    var bookSheet by remember { mutableStateOf<HomeBookRef?>(null) }
    // The board counts its headline numbers again when the layout, the period, light / dark or the page changes.
    val countKey = "${model.layout}/$period/$dark/$webOpen"
    val counted = remember { mutableSetOf<String>() }
    val provided = arrayOf(
        LocalHomePalette provides palette,
        LocalCountedNumbers provides counted,
    ) + (cover?.let { arrayOf(LocalHomeCover provides it) } ?: emptyArray())
    CompositionLocalProvider(*provided) {
        BackHandler(enabled = webOpen) { webOpen = false }
        Column(modifier = modifier.fillMaxSize().background(palette.bg)) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val scroll = rememberScrollState()
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (webOpen) {
                        WordWebPage(
                            books = model.wordBooks,
                            current = webBook,
                            onPick = { webBook = it },
                            onBack = { webOpen = false },
                            actions = actions,
                            initialWord = webWord,
                        )
                    } else {
                        HomeBody(
                            model = model,
                            period = period,
                            onPeriod = { period = it },
                            countKey = countKey,
                            webBook = webBook,
                            onWebBook = { webBook = it },
                            openWeb = { word ->
                                webWord = word
                                webOpen = true
                            },
                            onBook = { bookSheet = it },
                            onLayoutSheet = { layoutSheet = true },
                            actions = actions,
                        )
                    }
                }
            }
            if (showBottomBar) HomeBottomBar(actions)
        }
        if (layoutSheet) LayoutSheet(model, actions, onDismiss = { layoutSheet = false })
        bookSheet?.let { book -> BookSheet(book, actions, onDismiss = { bookSheet = null }) }
    }
}

@Composable
private fun HomeBody(
    model: HomeUiModel,
    period: HomePeriod,
    onPeriod: (HomePeriod) -> Unit,
    countKey: String,
    webBook: String?,
    onWebBook: (String) -> Unit,
    openWeb: (String?) -> Unit,
    onBook: (HomeBookRef) -> Unit,
    onLayoutSheet: () -> Unit,
    actions: HomeActions,
) {
    val d = model.dashboard
    val source = model.source
    val fromPhone = source == HomeSource.Phone || source == HomeSource.OlderDesk
    val books = d?.library?.books ?: 0L
    @Composable
    fun head(title: String, subtitle: String) = HomeHeader(title, subtitle, model.layout, model.initial, onLayoutSheet, actions::openMenu)

    if (d == null) {
        head(greeting(model.nowEpochMillis), if (source == HomeSource.Loading) "Asking Katana Desk" else "Your reading, PC and phone together")
        when (source) {
            HomeSource.Loading -> LoadingCard(unreachable = false, onRetry = actions::retry)
            HomeSource.Unreachable -> LoadingCard(unreachable = true, onRetry = actions::retry)
            HomeSource.OlderDesk -> PairHint(older = true, onPair = actions::pair)
            else -> PairCard(actions::pair)
        }
        WordWebCard(model.wordBooks, webBook, onWebBook, { openWeb(null) }, { openWeb(it.id) }, onBook, actions::openWords)
        return
    }
    val figures = d.figures(period)
    val periods = HomePeriod.entries.map { it to it.label }
    val refs = remember(d) {
        // Later lists win: the book being continued last, with its page and size.
        ((d.recentlyAdded.map { it.ref().copy(size = it.size) } + (d.upNext + d.almostDone + d.recent + d.reading).map(HomeBook::ref)) + listOfNotNull(d.continueBook?.ref()))
            .associateBy { it.bookId }
    }
    val stale = source as? HomeSource.Cached
    val onDay = actions::openJournal
    val titleOf = { id: String -> refs[id]?.title ?: d.topWeek.firstOrNull { it.bookId == id }?.title.orEmpty() }
    val wordCard: @Composable () -> Unit = {
        WordWebCard(model.wordBooks, webBook, onWebBook, { openWeb(null) }, { openWeb(it.id) }, onBook, actions::openWords)
    }
    when (model.layout) {
        HomeLayout.Overview -> {
            head(greeting(model.nowEpochMillis), if (fromPhone) "Reading on this phone" else "${formatCount(books)} books on your PC" + if (stale == null) " · in step" else "")
            stale?.let { StaleLine(it.savedAtEpochMillis, model.nowEpochMillis, it.checking, actions::retry) }
            ContinueCard(d.continueBook, big = false, model = model, onOpen = actions::openBook, onDetails = onBook, onLibrary = actions::openLibrary)
            HomeSegments(periods, period, onPeriod)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GoalTile(d.goal.todaySeconds, model.goalMinutes, countKey, { actions.setGoal(nextGoal(model.goalMinutes)) }, Modifier.weight(1f))
                StreakTile(d.streak, d.lastSevenDays(), countKey, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FigureTile("Time · ${period.words}", figures.seconds.toDouble(), "$countKey/time", figures.change ?: period.words, noteUp = true, modifier = Modifier.weight(1f)) {
                    formatSeconds(it.toLong())
                }
                FigureTile("Pages", figures.pages.toDouble(), "$countKey/pages", figures.pagesNote, noteUp = true, modifier = Modifier.weight(1f)) { formatCount(it) }
            }
            SittingsCard(model, titleOf = titleOf, onBook = { onBook(refs[it.bookId] ?: it) }, onDay = onDay)
            wordCard()
            TopBooksCard(figures.top, 3, refs, onBook, onDay, figures.topWords)
        }
        HomeLayout.Shelf -> {
            head("Your books", if (fromPhone) "${d.reading.size} on the go on this phone" else "${formatCount(books)} on your PC · ${d.reading.size} on the go")
            stale?.let { StaleLine(it.savedAtEpochMillis, model.nowEpochMillis, it.checking, actions::retry) }
            val bookDays = remember(d) { d.bookDaysFigures() }
            ContinueCard(
                d.continueBook,
                big = true,
                model = model,
                onOpen = actions::openBook,
                onDetails = onBook,
                onLibrary = actions::openLibrary,
                below = bookDays?.let { figures -> @Composable { BookDaysStrip(d.bookDays, figures, d.today, onDay) } },
            )
            OnTheGoCard(d.reading, onBook, actions::openLibrary)
            GoalRingCard(d.goal.todaySeconds, model.goalMinutes, figures, period, d.streak) { actions.setGoal(nextGoal(model.goalMinutes)) }
            AlmostCard(d.almostDone, onBook, actions::openBook)
            wordCard()
            if (d.recentlyAdded.isNotEmpty()) {
                RecentlyAddedCard(d.recentlyAdded, d.libraryPath, 3, onBook, actions::openLibrary)
            } else {
                RecentCard(d.recent, 3, onBook, actions::openLibrary)
            }
        }
        HomeLayout.Stats -> {
            head("Your reading", "${period.words.replaceFirstChar(Char::uppercase)} · " + if (fromPhone) "on this phone" else "PC and phone together")
            stale?.let { StaleLine(it.savedAtEpochMillis, model.nowEpochMillis, it.checking, actions::retry) }
            HomeSegments(periods, period, onPeriod)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberTile("Time read", figures.seconds.toDouble(), "", "$countKey/time", figures.change ?: period.words, Modifier.weight(1f)) { formatSeconds(it.toLong()) }
                NumberTile("Pages", figures.pages.toDouble(), "", "$countKey/pages", figures.pagesNote, Modifier.weight(1f)) { formatCount(it) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberTile("Streak", d.streak.days.toDouble(), "d", "$countKey/streak", if (d.streak.best > 0) "best ${d.streak.best}" else "read today to start one", Modifier.weight(1f)) { formatCount(it) }
                NumberTile("Finished", figures.finished.toDouble(), "", "$countKey/finished", figures.finishedWords, Modifier.weight(1f)) { formatCount(it) }
            }
            DotsCard(d.dotChart(period), period, onDay, showUnit = false)
            val heat = remember(d) { d.heatGrid(PHONE_HEAT_DAYS) }
            if (heat != null) HeatCard(heat, d.today) else WhenCard(d.whenYouRead(), onDay)
            TopBooksCard(figures.top, 5, refs, onBook, onDay, figures.topWords)
            TimelineCard(d.timelineDays(PHONE_TIMELINE_DAYS), d.today, onDay)
            wordCard()
            PieCard(d.library, countKey, actions::openLibrary, paired = !fromPhone, libraryPath = d.libraryPath)
        }
    }
    if (fromPhone) PairHint(older = source == HomeSource.OlderDesk, onPair = actions::pair)
}

/** The board's phone tab bar: Home, Library, Lists, Words, Settings. */
@Composable
private fun HomeBottomBar(actions: HomeActions) {
    val p = LocalHomePalette.current
    Column(modifier = Modifier.fillMaxWidth().background(p.panel2)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
        Row(modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceAround) {
            listOf(
                Triple("dash", "Home", {}),
                Triple("local", "Library", actions::openLibrary),
                Triple("lists", "Lists", actions::openLists),
                Triple("words", "Words", actions::openWords),
                Triple("set", "Settings", actions::openSettings),
            ).forEach { (icon, label, go) ->
                val here = label == "Home"
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !here, role = Role.Tab, onClickLabel = "Open $label", onClick = go)
                        .semantics { selected = here }
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HomeIcon(icon, if (here) p.ink else p.mute, Modifier.size(20.dp))
                    Text(label, style = sansStyle(10.5.sp, color = if (here) p.ink else p.mute), modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LayoutSheet(model: HomeUiModel, actions: HomeActions, onDismiss: () -> Unit) {
    val p = LocalHomePalette.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = p.panel,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 12.dp).size(38.dp, 4.dp).clip(RoundedCornerShape(4.dp)).background(p.line)) },
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 26.dp)) {
            Text("Layout and colour", style = sansStyle(18.sp, FontWeight.ExtraBold))
            Text("Kept on this phone; Katana Desk keeps its own.", style = sansStyle(13.sp, color = p.mute))
            HomeLayout.entries.forEach { layout ->
                val on = layout == model.layout
                Row(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, p.line, RoundedCornerShape(14.dp))
                        .clickable(role = Role.RadioButton) {
                            actions.setLayout(layout)
                            onDismiss()
                        }
                        .semantics { selected = on }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(modifier = Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(p.panel2), contentAlignment = Alignment.Center) {
                        HomeIcon(layoutIcon(layout), p.ink, Modifier.size(20.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(layout.title, style = sansStyle(14.sp, FontWeight.Bold))
                        Text(layout.description, style = sansStyle(12.sp, color = p.mute))
                    }
                    Text(if (on) "✓" else "", style = sansStyle(15.sp, FontWeight.Bold), modifier = Modifier.width(20.dp))
                }
            }
            Text("Colour", style = sansStyle(15.sp, FontWeight.Bold), modifier = Modifier.padding(top = 14.dp))
            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                HomeColour.entries.forEach { colour ->
                    val on = colour == model.colour
                    val swatch = homePalette(colour, p.dark).goal
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .then(if (on) Modifier.border(1.5.dp, p.ink, RoundedCornerShape(10.dp)) else Modifier)
                            .clickable(role = Role.RadioButton, onClickLabel = "${colour.title} colour") { actions.setColour(colour) }
                            .semantics { selected = on }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(Brush.linearGradient(listOf(swatch[0], swatch[1]))))
                        Text(colour.title, style = sansStyle(10.5.sp, color = if (on) p.ink else p.mute), modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookSheet(book: HomeBookRef, actions: HomeActions, onDismiss: () -> Unit) {
    val p = LocalHomePalette.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = p.panel,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 12.dp).size(38.dp, 4.dp).clip(RoundedCornerShape(4.dp)).background(p.line)) },
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 26.dp).semantics { contentDescription = book.title }) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                HomeCoverBox(book, Modifier.width(86.dp))
                Column(modifier = Modifier.weight(1f)) {
                    val facts = listOf(book.format.uppercase(), book.size).filter(String::isNotBlank).joinToString(" · ")
                    if (facts.isNotEmpty()) HomeLabel(facts)
                    Text(book.title, style = sansStyle(19.sp, FontWeight.ExtraBold).copy(lineHeight = 21.sp), maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 4.dp))
                    if (book.author.isNotBlank()) Text(book.author, style = sansStyle(12.5.sp, color = p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    HomeProgress(book.fraction, Modifier.padding(top = 10.dp, bottom = 6.dp))
                    Text(
                        if (book.fraction > 0) "${percentOf(book.fraction)}% · ${placeLine(book.fraction, book.page, book.pages)}" else "not started",
                        style = sansStyle(12.sp, color = p.mute),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 14.dp)) {
                HomePillButton(if (book.fraction > 0) "Continue" else "Start reading", onClick = {
                    onDismiss()
                    actions.openBook(book)
                })
                if (actions.canDownload(book)) HomeGhostButton("Download", { actions.downloadBook(book) })
                HomeGhostButton("Show in library", {
                    onDismiss()
                    actions.showInLibrary(book)
                })
            }
        }
    }
}

/** The board's phone frames: "When you read" over the last seven days, the timeline over the last three. */
private const val PHONE_HEAT_DAYS = 7
private const val PHONE_TIMELINE_DAYS = 3
