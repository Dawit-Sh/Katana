package com.example.unifiedreader.feature.annotations

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.unifiedreader.ui.components.AppSheetLayout

/**
 * The fonts of Katana's board sheets (Geist for the words, Geist Mono for the small capital labels). The app gives
 * them where it can; without them the sheets keep the theme's own font.
 */
@Immutable
data class NoteSheetFonts(val sans: FontFamily, val mono: FontFamily)

val LocalNoteSheetFonts = staticCompositionLocalOf<NoteSheetFonts?> { null }

/**
 * A note with no passage, in the board's sheet look (as Notes' Edit the card): the title, the book and chapter, his
 * kinds as chips (an idea first), his note, tags, then Save and Cancel. Save keeps it at the reader's place; an empty
 * note isn't kept (Save waits for words). Cancel slides the sheet away and keeps nothing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteHereSheet(editor: HighlightEditor, here: NoteHere, modifier: Modifier = Modifier) {
    val kinds = LocalNoteKinds.current
    val key = here.place.locatorJson
    var text by rememberSaveable(key) { mutableStateOf("") }
    var kind by rememberSaveable(key) { mutableStateOf(NoteKinds.known(NoteKinds.IDEA, kinds)) }
    var tags by rememberSaveable(key) { mutableStateOf("") }
    // The board's neutrals, dark or light as the app is; the reader's theme has no Katana palette of its own.
    val look = NoteSheetLook(
        colors = noteSheetColors(dark = MaterialTheme.colorScheme.background.luminance() < HALF),
        fonts = LocalNoteSheetFonts.current,
        themeFont = MaterialTheme.typography.bodyLarge.fontFamily,
    )
    val c = look.colors
    AppSheetLayout(onDismissRequest = editor::cancelNote, skipPartiallyExpanded = true, containerColor = c.panel) { hide ->
        // With the keyboard up the sheet is shorter than its fields: it scrolls, and keeps Save and Cancel in sight.
        val scroll = rememberScrollState()
        val keyboardUp = WindowInsets.isImeVisible
        LaunchedEffect(keyboardUp) {
            if (keyboardUp) snapshotFlow { scroll.maxValue }.collect { bottom -> scroll.scrollTo(bottom) }
        }
        Column(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(start = SheetSide, end = SheetSide, bottom = SheetFoot),
        ) {
            Text(HighlightCopy.NoteHereTitle, style = look.sans(TitleSize, FontWeight.ExtraBold, c.ink))
            // The book and the chapter the board's short way ("ch. VIII"), as Notes' Edit the card writes them.
            val where = listOfNotNull(
                here.book.title.takeIf(String::isNotBlank),
                shortChapter(here.place.chapterTitle),
            ).joinToString(" · ")
            if (where.isNotEmpty()) {
                Text(where, style = look.sans(SubtitleSize, color = c.mute), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            NoteSheetLabel(HighlightCopy.Kind, look)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(ChipGap),
                verticalArrangement = Arrangement.spacedBy(ChipGap),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = HighlightCopy.Kind },
            ) {
                kinds.forEach { k -> NoteSheetKindChip(k, selected = k.id == kind, look = look, onClick = { kind = k.id }) }
            }
            NoteSheetLabel(HighlightCopy.YourNote, look)
            NoteSheetField(text, { text = it }, HighlightCopy.NoteHerePlaceholder, singleLine = false, look = look)
            NoteSheetLabel(HighlightCopy.Tags, look)
            NoteSheetField(tags, { tags = it }, HighlightCopy.TagsPlaceholder, singleLine = true, look = look)
            Row(modifier = Modifier.padding(top = ButtonsTop), horizontalArrangement = Arrangement.spacedBy(ButtonGap)) {
                NoteSheetPill(HighlightCopy.Save, enabled = text.isNotBlank(), look = look) {
                    editor.saveNoteHere(text, kind, parseTags(tags))
                }
                NoteSheetGhost(HighlightCopy.Cancel, look = look, onClick = hide)
            }
        }
    }
}

/** The board's neutrals (Katana's panel, field, line, ink and muted ink), the same under every colour. */
private class NoteSheetColors(val bg: Color, val panel: Color, val panel2: Color, val line: Color, val ink: Color, val mute: Color)

private fun noteSheetColors(dark: Boolean) = NoteSheetColors(
    bg = Color(if (dark) 0xFF0C0C0E else 0xFFEFEEEB),
    panel = Color(if (dark) 0xFF151517 else 0xFFFFFFFF),
    panel2 = Color(if (dark) 0xFF1D1D20 else 0xFFF5F4F1),
    line = Color(if (dark) 0xFF26262A else 0xFFE3E1DC),
    ink = Color(if (dark) 0xFFF3F1ED else 0xFF111113),
    mute = Color(if (dark) 0xFF8D8A85 else 0xFF6F6C67),
)

private class NoteSheetLook(val colors: NoteSheetColors, private val fonts: NoteSheetFonts?, private val themeFont: FontFamily?) {
    fun sans(size: TextUnit, weight: FontWeight = FontWeight.Normal, color: Color = colors.ink): TextStyle = TextStyle(
        fontFamily = fonts?.sans ?: themeFont,
        fontSize = size,
        lineHeight = size * LINE,
        fontWeight = weight,
        color = color,
        letterSpacing = 0.sp,
        lineBreak = LineBreak.Heading,
    )

    /** The small capital label (KIND, TAGS): Geist Mono when the app gives it, else the theme's font a little wider. */
    fun label(): TextStyle = TextStyle(
        fontFamily = fonts?.mono ?: themeFont,
        fontSize = LabelSize,
        lineHeight = LabelSize * LINE,
        fontWeight = FontWeight.Medium,
        color = colors.mute,
        letterSpacing = if (fonts != null) LabelSpacing else LabelSpacingThemeFont,
    )
}

@Composable
private fun NoteSheetLabel(text: String, look: NoteSheetLook) {
    Text(
        text.uppercase(),
        style = look.label(),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = LabelTop, bottom = LabelBottom),
    )
}

/** A kind (the board's .kchip): its colour dot and name, filled with ink when it's the one picked. */
@Composable
private fun NoteSheetKindChip(kind: NoteKind, selected: Boolean, look: NoteSheetLook, onClick: () -> Unit) {
    val c = look.colors
    Row(
        modifier = Modifier
            .height(ChipHeight)
            .clip(CircleShape)
            .then(if (selected) Modifier.background(c.ink) else Modifier.border(Hairline, c.line, CircleShape))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = ChipSide),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ChipInnerGap),
    ) {
        Box(Modifier.size(ChipDot).clip(CircleShape).background(kindColor(kind.color)))
        Text(kind.name, style = look.sans(ChipText, color = if (selected) c.bg else c.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A field on the sheet: the board's soft box with its hint inside until he types. */
@Composable
private fun NoteSheetField(value: String, onValue: (String) -> Unit, placeholder: String, singleLine: Boolean, look: NoteSheetLook) {
    val c = look.colors
    val shape = RoundedCornerShape(FieldCorner)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (singleLine) FieldHeight else NoteFieldHeight)
            .clip(shape)
            .background(c.panel2)
            .border(Hairline, c.line, shape)
            .padding(horizontal = FieldSide, vertical = FieldTop),
    ) {
        if (value.isEmpty()) Text(placeholder, style = look.sans(FieldText, color = c.mute))
        BasicTextField(
            value = value,
            onValueChange = onValue,
            singleLine = singleLine,
            textStyle = look.sans(FieldText).copy(lineBreak = LineBreak.Paragraph),
            cursorBrush = SolidColor(c.ink),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
        )
    }
}

/** Save: the board's ink pill; dimmed, and not a button yet, while the note is empty. */
@Composable
private fun NoteSheetPill(text: String, enabled: Boolean, look: NoteSheetLook, onClick: () -> Unit) {
    val c = look.colors
    Box(
        modifier = Modifier
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(CircleShape)
            .background(c.ink)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = PillSide, vertical = PillTop),
    ) {
        Text(text, style = look.sans(ButtonText, FontWeight.SemiBold, c.bg), maxLines = 1)
    }
}

/** Cancel: the board's outlined pill. */
@Composable
private fun NoteSheetGhost(text: String, look: NoteSheetLook, onClick: () -> Unit) {
    val c = look.colors
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .border(GhostLine, c.line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = GhostSide, vertical = GhostTop),
    ) {
        Text(text, style = look.sans(ButtonText, FontWeight.SemiBold, c.ink), maxLines = 1)
    }
}

private const val HALF = 0.5f
private const val LINE = 1.3f
// Dimmed but still readable: its words keep about 4.5:1 on the pill, light and dark.
private const val DISABLED_ALPHA = 0.62f
private val SheetSide = 16.dp
private val SheetFoot = 26.dp
private val TitleSize = 18.sp
private val SubtitleSize = 13.sp
private val LabelSize = 11.sp
private val LabelSpacing = 0.4.sp
private val LabelSpacingThemeFont = 0.8.sp
private val LabelTop = 14.dp
private val LabelBottom = 6.dp
private val ChipGap = 6.dp
private val ChipHeight = 28.dp
private val ChipSide = 11.dp
private val ChipInnerGap = 7.dp
private val ChipDot = 8.dp
private val ChipText = 12.5.sp
private val Hairline = 1.dp
private val FieldCorner = 12.dp
private val FieldHeight = 42.dp
private val NoteFieldHeight = 92.dp
private val FieldSide = 12.dp
private val FieldTop = 11.dp
private val FieldText = 14.sp
private val ButtonsTop = 16.dp
private val ButtonGap = 8.dp
private val PillSide = 15.dp
private val PillTop = 8.dp
private val GhostLine = 1.5.dp
private val GhostSide = 14.dp
// The pill's 8 dp: Save and Cancel stand at one height and baseline.
private val GhostTop = 8.dp
private val ButtonText = 13.5.sp
