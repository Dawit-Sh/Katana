package com.example.unifiedreader.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.toColorInt
import com.example.unifiedreader.feature.annotations.NoteKind

/** The board's phone tab bar (round 3): Home, Library, Notes, Words, Journal. Lists sit inside Library, Settings in the avatar sheet. */
enum class KatanaTab(val label: String, internal val icon: String) {
    Home("Home", "dash"),
    Library("Library", "local"),
    Notes("Notes", "note"),
    Words("Words", "words"),
    Journal("Journal", "journal"),
}

@Composable
fun KatanaBottomBar(current: KatanaTab, onTab: (KatanaTab) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    Column(modifier = modifier.fillMaxWidth().background(p.panel2)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
        Row(modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceAround) {
            KatanaTab.entries.forEach { tab ->
                val here = tab == current
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !here, role = Role.Tab, onClickLabel = "Open ${tab.label}") { onTab(tab) }
                        .semantics { selected = here }
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HomeIcon(tab.icon, if (here) p.ink else p.mute, Modifier.size(20.dp))
                    Text(tab.label, style = sansStyle(10.5.sp, color = if (here) p.ink else p.mute), modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
    }
}

/** [KatanaBottomBar] under a screen of the app's own (Library, Words), in Home's [colour] and light or [dark]. */
@Composable
fun KatanaTabBar(current: KatanaTab, colour: HomeColour, dark: Boolean, onTab: (KatanaTab) -> Unit, modifier: Modifier = Modifier) {
    val palette = remember(colour, dark) { homePalette(colour, dark) }
    CompositionLocalProvider(LocalHomePalette provides palette) { KatanaBottomBar(current, onTab, modifier) }
}

/** The phone pages' head: a big title, a line under it, buttons on the right. */
@Composable
internal fun PhoneHead(title: String, subtitle: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    val p = LocalHomePalette.current
    Row(modifier = modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = sansStyle(25.sp, FontWeight.ExtraBold).copy(letterSpacing = (-0.5).sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = sansStyle(12.5.sp, color = p.mute), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

/** The board's round 34-point header button (.pbtn). */
@Composable
internal fun PhoneIconButton(icon: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(p.panel)
            .border(1.dp, p.line, CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        HomeIcon(icon, p.ink, Modifier.size(17.dp))
    }
}

/** The avatar: his initial on the board's orange-to-pink round; opens "Your devices". */
@Composable
internal fun AvatarButton(initial: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFFFF9A3C), Color(0xFFFF7AB8))))
            .clickable(onClickLabel = "Devices and settings", role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Devices and settings" },
        contentAlignment = Alignment.Center,
    ) {
        Text(initial.ifBlank { "A" }.take(1).uppercase(), style = sansStyle(14.sp, FontWeight.Bold, Color(0xFF111111)))
    }
}

/** The board's phone sheet (.psheet): the panel colour, 24 corners at the top, the grab line. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KatanaSheet(onDismiss: () -> Unit, label: String, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalHomePalette.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = p.panel,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 12.dp).size(38.dp, 4.dp).clip(RoundedCornerShape(4.dp)).background(p.line)) },
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 26.dp).semantics { contentDescription = label }, content = content)
    }
}

/** A sheet's row (.lopt / .pdev): an icon box, a bold line and a small one, something on the right. */
@Composable
internal fun SheetRow(icon: String?, title: String, text: String, onClick: (() -> Unit)?, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    val p = LocalHomePalette.current
    Row(
        modifier = modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, p.line, RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            Box(modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(p.panel2), contentAlignment = Alignment.Center) {
                HomeIcon(icon, p.ink, Modifier.size(16.dp))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = sansStyle(15.sp, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (text.isNotEmpty()) Text(text, style = sansStyle(12.5.sp, color = p.mute))
        }
        trailing()
    }
}

/** The board's search box with its ✕ that clears it. */
@Composable
internal fun SearchField(value: String, onValue: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val p = LocalHomePalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(p.panel)
            .border(1.dp, p.line, RoundedCornerShape(12.dp))
            .padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HomeIcon("search", p.mute, Modifier.size(15.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, style = sansStyle(14.sp, color = p.mute), maxLines = 1)
            BasicTextField(
                value = value,
                onValueChange = onValue,
                singleLine = true,
                textStyle = sansStyle(14.sp),
                cursorBrush = SolidColor(p.ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        if (value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .clickable(onClickLabel = "Clear the search", role = Role.Button) { onValue("") }
                    .semantics { contentDescription = "Clear the search" },
                contentAlignment = Alignment.Center,
            ) {
                Text("✕", style = sansStyle(12.sp, color = p.mute))
            }
        }
    }
}

/** A kind's colour as a Compose colour ("#ff8a6b"). */
internal fun kindColor(kind: NoteKind): Color =
    runCatching { Color(kind.color.toColorInt()) }.getOrDefault(Color(0xFFB79CFF))

/** The board's kind chip (.kchip): its colour dot, name and count; filled when picked. */
@Composable
internal fun KindChip(text: String, color: Color?, count: Int?, selected: Boolean, onClick: () -> Unit, dashed: Boolean = false, icon: String? = null) {
    val p = LocalHomePalette.current
    Row(
        modifier = Modifier
            .height(if (dashed) 26.dp else 28.dp)
            .clip(CircleShape)
            .then(
                when {
                    selected -> Modifier.background(p.ink)
                    else -> Modifier.border(1.dp, p.line, CircleShape)
                },
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (icon != null) HomeIcon(icon, p.mute, Modifier.size(13.dp))
        if (color != null) Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text, style = sansStyle(12.5.sp, color = if (selected) p.bg else p.mute), maxLines = 1)
        if (count != null) Text("$count", style = monoStyle(11.sp, FontWeight.SemiBold, (if (selected) p.bg else p.mute).copy(alpha = 0.75f)), maxLines = 1)
    }
}

/** A row that scrolls sideways (the board's .hrow), reaching the screen's edges. */
@Composable
internal fun SidewaysRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val scroll = rememberScrollState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 0.dp)
            .wheelScrollsSideways(scroll)
            .horizontalScroll(scroll)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The small square kind mark and name (.nk). */
@Composable
internal fun KindMark(kind: NoteKind, suffix: String = "") {
    val p = LocalHomePalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(kindColor(kind)))
        Text((kind.name + suffix).uppercase(), style = monoStyle(11.sp, FontWeight.SemiBold, p.ink).copy(letterSpacing = 0.44.sp), maxLines = 1)
    }
}

/** The export sheet's list (.xlist): a bold line and what it saves. */
@Composable
internal fun ExportRow(title: String, text: String, onClick: () -> Unit) {
    val p = LocalHomePalette.current
    Column(
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, p.line, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClickLabel = title, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
    ) {
        Text(title, style = sansStyle(14.sp, FontWeight.SemiBold))
        Text(text, style = sansStyle(12.sp, color = p.mute))
    }
}

/** A gap of [width] in a row. */
@Composable
internal fun RowScope.Gap(width: Int) = Box(Modifier.width(width.dp))
