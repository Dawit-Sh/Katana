package com.example.unifiedreader.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------- the dandelion, in the board's own units ----------

/** One saved word placed around its book: where its seed sits, its stem, and where its label goes. */
internal data class WordSeed(
    val word: HomeWord,
    val x: Float,
    val y: Float,
    val angle: Float,
    val stemFrom: Offset,
    val stemVia: Offset,
    /** -1 the label ends at its point, 0 it is centred on it, 1 it starts there (the board's text-anchor). */
    val anchor: Int,
    val labelX: Float,
    val labelY: Float,
    val showLabel: Boolean,
)

/** One book of the web: its cover in the middle, its words around it in reading order, clockwise from the top. */
internal data class Dandelion(
    val book: HomeWordBook,
    val cx: Float,
    val cy: Float,
    val coverWidth: Float,
    val scale: Float,
    val label: Boolean,
    val seeds: List<WordSeed>,
) {
    val coverHeight: Float get() = coverWidth * COVER_RATIO
}

/** The board's `dandelion()`: the same angles, stems, pappus and label places. */
internal fun dandelion(book: HomeWordBook, cx: Float, cy: Float, coverWidth: Float, radius: Float, f: Float, label: Boolean, labelEvery: Int = 1): Dandelion {
    val n = book.words.size
    val ch = coverWidth * COVER_RATIO
    val seeds = book.words.mapIndexed { i, word ->
        val a = (-PI / 2 + (i + 0.5) / n * 2 * PI).toFloat()
        val r = radius * if (n > 6 && i % 2 == 1) 0.8f else 1f
        val x = cx + r * cos(a)
        val y = cy + r * sin(a)
        val c = cos(a)
        val s = sin(a)
        val t = min((coverWidth / 2 + 5) / max(0.001f, abs(c)), (ch / 2 + 5) / max(0.001f, abs(s)))
        val anchor = when {
            c > 0.25f -> 1
            c < -0.25f -> -1
            else -> 0
        }
        WordSeed(
            word = word,
            x = x,
            y = y,
            angle = a,
            stemFrom = Offset(cx + t * c, cy + t * s),
            stemVia = Offset(cx + r * 0.55f * cos(a + 0.16f), cy + r * 0.55f * sin(a + 0.16f)),
            anchor = anchor,
            labelX = x + anchor * 9 * f,
            labelY = y + if (anchor == 0) (if (s > 0) 18 else -11) * f else 4 * f,
            showLabel = i % labelEvery.coerceAtLeast(1) == 0,
        )
    }
    return Dandelion(book, cx, cy, coverWidth, f, label, seeds)
}

/** Where a camera puts the board's units on the canvas: fitted (the SVG's "meet"), then moved and zoomed. */
internal data class WebCamera(val fit: Float, val ox: Float, val oy: Float, val tx: Float = 0f, val ty: Float = 0f, val zoom: Float = 1f) {
    fun toPx(x: Float, y: Float) = Offset(ox + fit * (tx + zoom * x), oy + fit * (ty + zoom * y))
    fun toUnits(p: Offset) = Offset(((p.x - ox) / fit - tx) / zoom, ((p.y - oy) / fit - ty) / zoom)
    val k: Float get() = fit * zoom

    companion object {
        fun fitted(widthPx: Float, heightPx: Float, w: Float, h: Float): WebCamera {
            val fit = min(widthPx / w, heightPx / h)
            return WebCamera(fit, (widthPx - w * fit) / 2, (heightPx - h * fit) / 2)
        }
    }
}

private val SeedIn = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

/** Draws the web: stems, pappus, seeds and labels; the covers are laid over it as the app's own covers. */
private fun DrawScope.drawWeb(webs: List<Dandelion>, cam: WebCamera, selected: String?, grow: Float, p: HomePalette, measurer: TextMeasurer, style: TextStyle) {
    val k = cam.k
    webs.forEach { web ->
        web.seeds.forEach { seed ->
            val e = grow
            fun at(x: Float, y: Float) = cam.toPx(web.cx + (x - web.cx) * e, web.cy + (y - web.cy) * e)
            val from = at(seed.stemFrom.x, seed.stemFrom.y)
            val via = at(seed.stemVia.x, seed.stemVia.y)
            val to = at(seed.x, seed.y)
            val stem = Path().apply {
                moveTo(from.x, from.y)
                quadraticTo(via.x, via.y, to.x, to.y)
            }
            drawPath(stem, p.mute.copy(alpha = 0.38f * e), style = Stroke(1.2f * k))
            val f = web.scale
            listOf(-0.55f, 0f, 0.55f).forEach { d ->
                val tip = Offset(to.x + 6 * f * k * cos(seed.angle + d), to.y + 6 * f * k * sin(seed.angle + d))
                drawLine(p.mute.copy(alpha = 0.55f * e), to, tip, strokeWidth = 1f * k, cap = StrokeCap.Round)
            }
            val colour = when (seed.word.state) {
                HomeWordState.New -> p.wordNew
                HomeWordState.Learning -> p.wordLearning
                HomeWordState.Learned -> p.wordLearned
            }
            val picked = selected == seed.word.id
            drawCircle(colour.copy(alpha = e), radius = 4.2f * f * k, center = to)
            if (picked) drawCircle(p.ink, radius = 4.2f * f * k, center = to, style = Stroke(2.5f * k))
            if (seed.showLabel || picked) {
                val text = measurer.measure(
                    seed.word.word,
                    style.copy(fontSize = (12f * f * k).toSp(), fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium, color = p.ink),
                )
                val lab = at(seed.labelX, seed.labelY)
                val left = when (seed.anchor) {
                    1 -> lab.x
                    -1 -> lab.x - text.size.width
                    else -> lab.x - text.size.width / 2f
                }
                drawText(text, topLeft = Offset(left, lab.y - text.firstBaseline), alpha = e)
            }
        }
        if (web.label) {
            val text = measurer.measure(
                web.book.title,
                style.copy(fontSize = (12f * web.scale * k).toSp(), fontWeight = FontWeight.SemiBold, color = p.mute),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = (web.coverWidth * 5 * k).roundToInt().coerceAtLeast(1)),
            )
            val at = cam.toPx(web.cx, web.cy + web.coverHeight / 2 + 16 * web.scale)
            drawText(text, topLeft = Offset(at.x - text.size.width / 2f, at.y - text.firstBaseline))
        }
    }
}

/** What a tap at [tap] hits: a word (its id) or a book's cover (its id prefixed "book:"), or nothing. */
private fun hitWeb(webs: List<Dandelion>, cam: WebCamera, tap: Offset): String? {
    val u = cam.toUnits(tap)
    webs.forEach { web ->
        web.seeds.forEach { seed -> if (hypot(u.x - seed.x, u.y - seed.y) <= 12 * web.scale) return seed.word.id }
        if (abs(u.x - web.cx) <= web.coverWidth / 2 && abs(u.y - web.cy) <= web.coverHeight / 2) return "book:${web.book.bookId}"
    }
    return null
}

/** The covers in the middle of each dandelion, placed over the canvas with the camera. */
@Composable
private fun WebCovers(webs: List<Dandelion>, cam: WebCamera) {
    val density = LocalDensity.current
    webs.forEach { web ->
        val topLeft = cam.toPx(web.cx - web.coverWidth / 2, web.cy - web.coverHeight / 2)
        val width = with(density) { (web.coverWidth * cam.k).toDp() }
        val corner = with(density) { (max(3f, web.coverWidth / 12) * cam.k).toDp() }
        HomeCoverBox(
            HomeBookRef(web.book.bookId, web.book.title, fraction = web.book.fraction),
            Modifier.offset { IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()) }.width(width),
            corner = corner,
        )
    }
}

@Composable
internal fun WordLegend(modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        LegendItem(p.wordNew, "New", square = false)
        LegendItem(p.wordLearning, "Learning", square = false)
        LegendItem(p.wordLearned, "Learned", square = false)
    }
}

// ---------- the card ----------

/** The chips under the card's title: two books, the one shown always among them, and "+N more" for the page. */
internal fun cardChips(books: List<HomeWordBook>, current: String?): List<HomeWordBook> {
    val two = books.take(2)
    val shown = books.firstOrNull { it.bookId == current } ?: return two
    return if (shown in two) two else listOfNotNull(two.firstOrNull(), shown)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WordWebCard(books: List<HomeWordBook>, current: String?, onPick: (String) -> Unit, onExpand: () -> Unit, onWord: (HomeWord) -> Unit, onBook: (HomeBookRef) -> Unit, onWords: () -> Unit) {
    val p = LocalHomePalette.current
    val book = books.firstOrNull { it.bookId == current } ?: books.firstOrNull()
    HomeCard {
        if (book == null) {
            HomeCardHead("Word web", "No saved words yet") { GoButton("Open My words", onWords) }
            Text(
                "Look a word up while you read and add it to My words: it grows here, around the book you met it in.",
                style = sansStyle(13.sp, color = p.mute),
            )
            return@HomeCard
        }
        HomeCardHead("Word web", "${book.words.size} ${if (book.words.size == 1) "word" else "words"} from ${book.title}") {
            GoButton("Expand the word web", onExpand, icon = "expand")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
            cardChips(books, book.bookId).forEach { b ->
                HomeChip(b.title, selected = b.bookId == book.bookId, onClick = { onPick(b.bookId) }, count = b.words.size)
            }
            if (books.size > 2) HomeChip("+${books.size - 2} more", selected = false, onClick = onExpand)
        }
        val web = remember(book) { dandelion(book, CARD_W / 2, CARD_H / 2, 34f, 88f, 0.95f, label = false, labelEvery = ceil(book.words.size / CARD_LABELS.toFloat()).toInt()) }
        val measurer = rememberTextMeasurer()
        val style = sansStyle(12.sp)
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().aspectRatio(CARD_W / CARD_H)) {
            val density = LocalDensity.current
            val cam = with(density) { WebCamera.fitted(maxWidth.toPx(), maxHeight.toPx(), CARD_W, CARD_H) }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = "Word web for ${book.title}: ${book.words.joinToString { it.word }}" }
                    .pointerInput(web, cam) {
                        detectTapGestures { tap ->
                            when (val hit = hitWeb(listOf(web), cam, tap)) {
                                null -> Unit
                                else -> if (hit.startsWith("book:")) onBook(HomeBookRef(book.bookId, book.title, fraction = book.fraction)) else book.words.firstOrNull { it.id == hit }?.let(onWord)
                            }
                        }
                    },
            ) { drawWeb(listOf(web), cam, null, 1f, p, measurer, style) }
            WebCovers(listOf(web), cam)
        }
        WordLegend()
    }
}

// ---------- the page ----------

enum class WordWebMode { Book, All }

/** The word web's own page: This book | All, every book as a chip, drag and zoom, a tap on a word for its card. */
@Composable
internal fun WordWebPage(
    books: List<HomeWordBook>,
    current: String?,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
    actions: HomeActions,
    initialWord: String? = null,
) {
    val p = LocalHomePalette.current
    var mode by rememberSaveable { mutableStateOf(WordWebMode.Book) }
    var selected by rememberSaveable { mutableStateOf(initialWord) }
    val book = books.firstOrNull { it.bookId == current } ?: books.firstOrNull()
    var tx by remember { mutableFloatStateOf(0f) }
    var ty by remember { mutableFloatStateOf(0f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    val grow = remember { Animatable(0f) }
    LaunchedEffect(mode, book?.bookId) {
        tx = 0f
        ty = 0f
        zoom = 1f
        grow.snapTo(0f)
        grow.animateTo(1f, tween(GROW_MILLIS, easing = SeedIn))
    }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.clip(CircleShape).clickable(onClickLabel = "Back to Home", onClick = onBack).padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeIcon("back", p.ink, Modifier.size(15.dp))
                Text(" Home", style = sansStyle(14.sp, FontWeight.SemiBold))
            }
            Box(Modifier.weight(1f))
            HomeSegments(listOf(WordWebMode.Book to "This book", WordWebMode.All to "All"), mode, { mode = it; selected = null }, Modifier.width(170.dp))
        }
        Text("Word web", style = sansStyle(24.sp, FontWeight.ExtraBold).copy(letterSpacing = (-0.5).sp))
        if (book == null) {
            EmptyCard("Word web", "No saved words yet", "Look a word up while you read and add it to My words: it grows here, around the book you met it in.", "My words", actions::openWords)
            return@Column
        }
        val chips = rememberLazyListState()
        LazyRow(state = chips, horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(0.dp), modifier = Modifier.fillMaxWidth().wheelScrollsSideways(chips)) {
            items(books, key = HomeWordBook::bookId) { b ->
                HomeChip(b.title, selected = b.bookId == book.bookId, onClick = { onPick(b.bookId); selected = null }, count = b.words.size)
            }
        }
        val webs = remember(mode, books, book) {
            if (mode == WordWebMode.Book) {
                listOf(dandelion(book, PAGE_W / 2, PAGE_H / 2, 52f, min(PAGE_W, PAGE_H) * 0.33f, 1.05f, label = false))
            } else {
                books.mapIndexed { i, b ->
                    val (x, y) = allPlace(i)
                    dandelion(b, PAGE_W * x, PAGE_H * y, 30f, 58f, 0.78f, label = true, labelEvery = ceil(b.words.size / ALL_LABELS.toFloat()).toInt())
                }
            }
        }
        val measurer = rememberTextMeasurer()
        val style = sansStyle(12.sp)
        val shape = RoundedCornerShape(16.dp)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(430.dp)
                .clip(shape)
                .background(Brush.radialGradient(listOf(p.panel2, p.panel)))
                .border(1.dp, p.line, shape),
        ) {
            val density = LocalDensity.current
            val base = with(density) { WebCamera.fitted(maxWidth.toPx(), maxHeight.toPx(), PAGE_W, PAGE_H) }
            val cam = base.copy(tx = tx, ty = ty, zoom = zoom)
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = "Word web: drag to move, pinch or use + and − to zoom, tap a word" }
                    .pointerInput(base) {
                        detectTransformGestures { centroid, pan, gesture, _ ->
                            val now = zoom
                            val next = (now * gesture).coerceIn(MIN_ZOOM, MAX_ZOOM)
                            val c = Offset((centroid.x - base.ox) / base.fit, (centroid.y - base.oy) / base.fit)
                            tx = c.x - (c.x - tx) * next / now + pan.x / base.fit
                            ty = c.y - (c.y - ty) * next / now + pan.y / base.fit
                            zoom = next
                        }
                    }
                    .pointerInput(webs, base) {
                        detectTapGestures { tap ->
                            val hit = hitWeb(webs, base.copy(tx = tx, ty = ty, zoom = zoom), tap) ?: return@detectTapGestures
                            if (hit.startsWith("book:")) {
                                val id = hit.removePrefix("book:")
                                if (mode == WordWebMode.All) {
                                    onPick(id)
                                    mode = WordWebMode.Book
                                    selected = null
                                } else {
                                    books.firstOrNull { it.bookId == id }?.let { actions.openBook(HomeBookRef(it.bookId, it.title, fraction = it.fraction)) }
                                }
                            } else {
                                selected = hit
                                books.firstOrNull { b -> b.words.any { it.id == hit } }?.let { if (it.bookId != book.bookId) onPick(it.bookId) }
                            }
                        }
                    },
            ) { drawWeb(webs, cam, selected, grow.value, p, measurer, style) }
            WebCovers(webs, cam)
            Column(modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("+" to 1.25f, "−" to 0.8f).forEach { (label, by) ->
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.panel)
                            .border(1.dp, p.line, RoundedCornerShape(10.dp))
                            .clickable(onClickLabel = if (by > 1f) "Zoom in" else "Zoom out") {
                                scope.launch {
                                    val next = (zoom * by).coerceIn(MIN_ZOOM, MAX_ZOOM)
                                    tx = PAGE_W / 2 - (PAGE_W / 2 - tx) * next / zoom
                                    ty = PAGE_H / 2 - (PAGE_H / 2 - ty) * next / zoom
                                    zoom = next
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) { Text(label, style = monoStyle(16.sp, FontWeight.SemiBold)) }
                }
            }
        }
        WordLegend()
        val word = books.asSequence().flatMap { it.words }.firstOrNull { it.id == selected }
        if (word != null) {
            WordPanel(word, books.firstOrNull { b -> b.words.any { it.id == word.id } } ?: book, actions, onAllWords = { selected = null })
        } else {
            BookPanel(book, onWord = { selected = it.id }, onOpen = { actions.openBook(HomeBookRef(book.bookId, book.title, fraction = book.fraction)) })
        }
    }
}

/** The board's places for All books on a phone; past five books the rows carry on down (drag to reach them). */
private fun allPlace(i: Int): Pair<Float, Float> = when (i) {
    0 -> 0.5f to 0.24f
    1 -> 0.26f to 0.55f
    2 -> 0.74f to 0.55f
    3 -> 0.28f to 0.86f
    4 -> 0.72f to 0.86f
    else -> (if (i % 2 == 1) 0.28f else 0.72f) to (0.86f + 0.31f * ((i - 3) / 2))
}

@Composable
private fun WordPanel(word: HomeWord, book: HomeWordBook, actions: HomeActions, onAllWords: () -> Unit) {
    val p = LocalHomePalette.current
    HomeCard {
        HomeLabel("Word · ${book.title}")
        Text(word.word, style = sansStyle(30.sp, FontWeight.ExtraBold).copy(letterSpacing = (-0.6).sp, lineHeight = 32.sp), modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
        Text(
            word.meaning ?: "No meaning kept yet. Look it up in My words and its meaning shows here.",
            style = sansStyle(15.sp, color = if (word.meaning == null) p.mute else p.ink).copy(lineHeight = 21.sp),
        )
        Text(
            "Found in ${book.title}" + (word.chapter?.takeIf(String::isNotBlank)?.let { ", $it" } ?: ""),
            style = sansStyle(13.sp, color = p.mute),
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
            LegendItem(
                when (word.state) {
                    HomeWordState.New -> p.wordNew
                    HomeWordState.Learning -> p.wordLearning
                    HomeWordState.Learned -> p.wordLearned
                },
                word.state.label,
                square = false,
            )
            Box(Modifier.weight(1f))
            HomeChip("I know it", selected = false, onClick = { actions.reviewWord(word, known = true) })
            HomeChip("Again", selected = false, onClick = { actions.reviewWord(word, known = false) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
            HomePillButton("Open in the book", onClick = { actions.openWordInBook(word) })
            HomeGhostButton("All words", onAllWords)
        }
    }
}

@Composable
private fun BookPanel(book: HomeWordBook, onWord: (HomeWord) -> Unit, onOpen: () -> Unit) {
    val p = LocalHomePalette.current
    HomeCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HomeCoverBox(HomeBookRef(book.bookId, book.title, fraction = book.fraction), Modifier.width(54.dp).clickable(onClickLabel = "Open ${book.title}", onClick = onOpen), corner = 6.dp)
            Column(modifier = Modifier.weight(1f)) {
                HomeLabel("In the middle")
                Text(book.title, style = sansStyle(16.sp, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (book.fraction > 0) "${percentOf(book.fraction)}% read" else "not started", style = sansStyle(12.5.sp, color = p.mute))
            }
        }
        Box(Modifier.fillMaxWidth().padding(top = 12.dp).height(1.dp).background(p.line))
        Row(modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
            HomeWordState.entries.forEach { state ->
                SmallStat(formatCount(book.words.count { it.state == state }.toLong()), state.label, Modifier.weight(1f))
            }
        }
        HomeLabel("In reading order", modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
        book.words.forEach { word ->
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onWord(word) }.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                LegendDot(
                    when (word.state) {
                        HomeWordState.New -> p.wordNew
                        HomeWordState.Learning -> p.wordLearning
                        HomeWordState.Learned -> p.wordLearned
                    },
                    size = 9.dp,
                )
                Text(word.word, style = sansStyle(13.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                word.chapter?.takeIf(String::isNotBlank)?.let { Text(it, style = monoStyle(11.sp, color = p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.8f, fill = false)) }
            }
        }
    }
}

private const val COVER_RATIO = 1.5f
private const val CARD_W = 330f
private const val CARD_H = 250f
private const val PAGE_W = 330f
private const val PAGE_H = 430f
private const val CARD_LABELS = 16
private const val ALL_LABELS = 8
private const val MIN_ZOOM = 0.5f
private const val MAX_ZOOM = 3f
private const val GROW_MILLIS = 600
