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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The phone's first-run choices (firstrun.js POPTS): where his books are. */
enum class FirstRunPick(val title: String, val text: String, val icon: String) {
    Desk("Katana Desk on my PC", "Read your PC's library here, streamed or downloaded.", "pc"),
    Grimmory("A Grimmory server", "Your own book server, at home or online.", "server"),
    Files("Books on this device", "Files in a folder on this device.", "local"),
}

/** What is set up so far, as the app knows it: each step shows its own. */
data class FirstRunStatus(
    /** The linked Katana Desk's name; null while none is linked. */
    val deskName: String? = null,
    val deskBooks: Int = 0,
    val grimmoryConnected: Boolean = false,
    val grimmoryBooks: Int = 0,
    val folderPicked: Boolean = false,
    val phoneBooks: Int = 0,
)

/** The first run's taps that do something outside it: each opens the app's own way of doing it. */
interface FirstRunActions {
    /** The pairing sheet: it finds the PC on this Wi-Fi and takes the code. */
    fun linkDesk()

    /** Grimmory's sign-in page. */
    fun connectGrimmory()

    /** The system folder picker. */
    fun chooseFolder()

    /** Start reading (or Not now): the first run is done. */
    fun finish()
}

/** The short guides behind each "How?" (firstrun.js TUT). */
enum class FirstRunGuide(val title: String, val need: Pair<String, String>?, val steps: List<Pair<String, String>>) {
    Grimmory(
        "Connecting a Grimmory server",
        "Do I need it?" to "Only if you already run Grimmory, a book server on your own computer or online. Katana works fine without it.",
        listOf(
            "Open Grimmory in your browser" to "On the computer or server where it runs.",
            "Copy the address from the browser's address bar" to "It looks like http://192.168.1.20:6060 at home, or your own web address.",
            "Paste it here and sign in" to "Use the same username and password you use for Grimmory.",
        ),
    ),
    Code(
        "Where's the code?",
        null,
        listOf(
            "On the PC, open Katana Desk" to "In the sidebar, under Devices: Link a device. (The first-run setup on the PC shows it too.)",
            "Type the 6 digits here" to "A code is good for 5 minutes and links one device.",
        ),
    ),
    NotFound(
        "Not finding your PC?",
        null,
        listOf(
            "Check this device is on the same Wi-Fi as the PC" to "Mobile data or a guest network can't see the PC.",
            "Check Katana Desk is open on the PC" to "Or running in the tray. Settings\u00A0›\u00A0Sync\u00A0on\u00A0this\u00A0Wi-Fi must be on.",
            "Away from home?" to "Then both need Tailscale. Tap “Away from home?” on this step.",
        ),
    ),
    Tailscale(
        "Reading away from home",
        "Do I need Tailscale?" to "Only to reach your PC from outside your home Wi-Fi: at work, travelling, on mobile data. At home you don't.",
        listOf(
            "Install Tailscale on your PC and on this device" to "From tailscale.com or your app store. It's free for personal use.",
            "Sign in with the same account on both" to "Google, Microsoft or Apple sign-in all work. Leave it switched on.",
            "That's it" to "Katana finds the Tailscale address by itself and uses it whenever this device isn't on your home Wi-Fi.",
        ),
    ),
}

/**
 * The first time Katana opens on a phone (the board's first-run, phone side): "Where are your books?" with the three
 * choices, then only the steps for what he picked, each with a "How?" that opens a short guide, then "You're set".
 * Each step's button opens the app's own pairing sheet, sign-in page or folder picker; [status] shows what is done.
 */
@Composable
fun KatanaFirstRun(
    status: FirstRunStatus,
    actions: FirstRunActions,
    modifier: Modifier = Modifier,
    dark: Boolean = isSystemInDarkTheme(),
    colour: HomeColour = HomeColour.Lime,
) {
    val palette = remember(colour, dark) { homePalette(colour, dark) }
    var picksSaved by rememberSaveable { mutableStateOf(listOf(FirstRunPick.Desk.name)) }
    val picks = picksSaved.mapNotNull { name -> FirstRunPick.entries.firstOrNull { it.name == name } }.toSet()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var guide by rememberSaveable { mutableStateOf<FirstRunGuide?>(null) }
    val steps: List<FirstRunPick?> = listOf<FirstRunPick?>(null) + FirstRunPick.entries.filter { it in picks } + listOf<FirstRunPick?>(null)
    val at = step.coerceIn(0, steps.lastIndex)
    BackHandler(enabled = at > 0) { step = at - 1 }
    CompositionLocalProvider(LocalHomePalette provides palette) {
        val p = palette
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(p.bg)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when {
                    at == 0 -> {
                        FirstRunTitle("Welcome to Katana", "Where are your books? Pick all that fit.")
                        FirstRunPick.entries.forEach { pick ->
                            FirstRunOption(pick, pick in picks) {
                                picksSaved = if (pick in picks) picksSaved - pick.name else picksSaved + pick.name
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                "Not now",
                                style = sansStyle(13.sp, FontWeight.SemiBold, p.mute),
                                modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = actions::finish).padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                    at == steps.lastIndex -> {
                        FirstRunTitle("You're set", "Change any of it later in Settings.")
                        FirstRunPick.entries.filter { it in picks }.forEach { pick ->
                            val (title, line, done) = when (pick) {
                                FirstRunPick.Desk -> Triple(
                                    "Katana Desk",
                                    status.deskName?.let { name -> "$name linked" + (status.deskBooks.takeIf { it > 0 }?.let { " · ${thousands(it)} books" } ?: "") }
                                        ?: "Not linked yet: Settings › Katana Desk",
                                    status.deskName != null,
                                )
                                FirstRunPick.Grimmory -> Triple(
                                    "Grimmory",
                                    if (status.grimmoryConnected) "Connected" + (status.grimmoryBooks.takeIf { it > 0 }?.let { " · ${thousands(it)} books" } ?: "") else "Not connected yet",
                                    status.grimmoryConnected,
                                )
                                FirstRunPick.Files -> Triple(
                                    "This device",
                                    if (status.folderPicked) "${thousands(status.phoneBooks)} ${plural(status.phoneBooks, "book")} found" else "No folder yet",
                                    status.folderPicked,
                                )
                            }
                            FirstRunOk(title, line, done)
                        }
                    }
                    else -> when (steps[at]) {
                        FirstRunPick.Desk -> {
                            FirstRunTitle("Find your PC", "Same Wi-Fi as the PC, with Katana Desk open on it.")
                            if (status.deskName != null) {
                                FirstRunOk("${status.deskName} · Katana Desk", if (status.deskBooks > 0) "Linked · ${thousands(status.deskBooks)} books from your PC" else "Linked", done = true)
                            } else {
                                FirstRunOk("Not linked yet", "Katana finds your PC on this Wi-Fi, then asks for the code it shows.", done = false)
                                HomePillButton("Find my PC", actions::linkDesk, Modifier.padding(top = 4.dp))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                                FirstRunHow("Where's the code?") { guide = FirstRunGuide.Code }
                                FirstRunHow("Not finding it?") { guide = FirstRunGuide.NotFound }
                            }
                            FirstRunHow("Away from home?") { guide = FirstRunGuide.Tailscale }
                        }
                        FirstRunPick.Grimmory -> {
                            FirstRunTitle("Your Grimmory server", "The same address you open Grimmory at.")
                            if (status.grimmoryConnected) {
                                FirstRunOk("Connected", if (status.grimmoryBooks > 0) "${thousands(status.grimmoryBooks)} books" else "Its books come with the first sync", done = true)
                            } else {
                                FirstRunOk("Not connected yet", "Its address, your username and password, as you sign in to Grimmory.", done = false)
                                HomePillButton("Connect", actions::connectGrimmory, Modifier.padding(top = 4.dp))
                            }
                            FirstRunHow("How?", Modifier.padding(top = 6.dp)) { guide = FirstRunGuide.Grimmory }
                        }
                        FirstRunPick.Files -> {
                            FirstRunTitle("Books on this device", "Pick the folder that holds them.")
                            FirstRunField(if (status.folderPicked) "Folder picked" else "No folder yet", "Choose", actions::chooseFolder)
                            if (status.folderPicked) FirstRunOk("${thousands(status.phoneBooks)} ${plural(status.phoneBooks, "book")} found", "New books in that folder show up by themselves", done = true)
                        }
                        null -> Unit
                    }
                }
            }
            val next = { step = at + 1 }
            when {
                at == 0 -> FirstRunFoot(at, steps.size, "Next", picks.isNotEmpty(), onBack = {}, onNext = next)
                at == steps.lastIndex -> FirstRunFoot(at, steps.size, "Start reading", true, onBack = { step = at - 1 }, onNext = actions::finish)
                else -> {
                    val (label, enabled) = when (steps[at]) {
                        FirstRunPick.Desk -> (if (status.deskName != null) "Next" else "Skip for now") to true
                        FirstRunPick.Grimmory -> (if (status.grimmoryConnected) "Next" else "Skip for now") to true
                        else -> "Next" to status.folderPicked
                    }
                    FirstRunFoot(at, steps.size, label, enabled, onBack = { step = at - 1 }, onNext = next)
                }
            }
        }
        guide?.let { g -> FirstRunGuideSheet(g) { guide = null } }
    }
}

@Composable
private fun FirstRunTitle(title: String, sub: String) {
    val p = LocalHomePalette.current
    Text(title, style = sansStyle(26.sp, FontWeight.ExtraBold), modifier = Modifier.padding(top = 10.dp))
    Text(sub, style = sansStyle(14.sp, color = p.mute), modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
}

/** A choice on the first page (.fropt): its icon, what it is, a check when picked. */
@Composable
private fun FirstRunOption(pick: FirstRunPick, on: Boolean, onClick: () -> Unit) {
    val p = LocalHomePalette.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.panel)
            .border(if (on) 2.dp else 1.dp, if (on) p.ink else p.line, shape)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .semantics { selected = on }
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(p.panel2), contentAlignment = Alignment.Center) {
            HomeIcon(pick.icon, p.ink, Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(pick.title, style = sansStyle(15.sp, FontWeight.Bold))
            Text(pick.text, style = sansStyle(12.5.sp, color = p.mute), modifier = Modifier.padding(top = 2.dp))
        }
        Box(
            Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).then(if (on) Modifier.background(p.ink) else Modifier.border(1.5.dp, p.line, RoundedCornerShape(6.dp))),
            contentAlignment = Alignment.Center,
        ) {
            if (on) Text("✓", style = sansStyle(13.sp, FontWeight.Bold, p.bg))
        }
    }
}

/** A status line (.frok): a green tick when done, an empty ring while it waits. */
@Composable
private fun FirstRunOk(title: String, line: String, done: Boolean) {
    val p = LocalHomePalette.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(shape).background(p.panel).border(1.dp, p.line, shape).padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(22.dp).clip(CircleShape).then(if (done) Modifier.background(DoneGreen) else Modifier.border(2.dp, p.line, CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Text("✓", style = sansStyle(13.sp, FontWeight.ExtraBold, DoneInk))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = sansStyle(14.sp, FontWeight.Bold))
            Text(line, style = sansStyle(12.5.sp, color = p.mute))
        }
    }
}

/** The folder row (.frfield): what is picked, and the button that picks it. */
@Composable
private fun FirstRunField(value: String, button: String, onClick: () -> Unit) {
    val p = LocalHomePalette.current
    Text("FOLDER", style = monoStyle(11.5.sp, color = p.mute), modifier = Modifier.padding(top = 4.dp))
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier.fillMaxWidth().height(46.dp).clip(shape).background(p.panel).border(1.dp, p.line, shape).padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(value, style = sansStyle(14.sp, color = p.mute), modifier = Modifier.weight(1f))
        HomePillButton(button, onClick, small = true)
    }
}

/** A "How?" chip: opens its guide. */
@Composable
private fun FirstRunHow(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalHomePalette.current
    Text(
        text,
        style = sansStyle(13.sp, FontWeight.SemiBold),
        modifier = modifier
            .clip(CircleShape)
            .border(1.dp, p.line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    )
}

/** The foot: "2 of 4", Back, and the step's own button. */
@Composable
private fun FirstRunFoot(at: Int, count: Int, label: String, enabled: Boolean, onBack: () -> Unit, onNext: () -> Unit) {
    val p = LocalHomePalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${at + 1} of $count", style = monoStyle(12.sp, color = p.mute), modifier = Modifier.weight(1f))
        if (at > 0) HomeGhostButton("Back", onBack)
        HomePillButton(label, { if (enabled) onNext() }, Modifier.alpha(if (enabled) 1f else DISABLED_ALPHA).semantics { if (!enabled) contentDescription = "$label, pick one first" })
    }
}

/** A "How?" guide (.frtut): what it's for when that's a question, then the steps, numbered. */
@Composable
private fun FirstRunGuideSheet(guide: FirstRunGuide, onDismiss: () -> Unit) {
    val p = LocalHomePalette.current
    KatanaSheet(onDismiss = onDismiss, label = guide.title) {
        Text("HOW TO", style = monoStyle(11.sp, color = p.mute))
        // Every guide text breaks into even lines, so no word ("PC") sits alone on the last one.
        Text(guide.title, style = sansStyle(22.sp, FontWeight.ExtraBold).guideLines(), modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
        guide.need?.let { (q, a) ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(12.dp)).background(p.panel2).padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(q, style = sansStyle(13.5.sp, FontWeight.Bold).guideLines())
                Text(a, style = sansStyle(13.5.sp).guideLines())
            }
        }
        guide.steps.forEachIndexed { i, (title, line) ->
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(p.ink), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = monoStyle(12.sp, FontWeight.Bold, p.bg))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = sansStyle(14.sp, FontWeight.Bold).guideLines())
                    Text(line, style = sansStyle(12.5.sp, color = p.mute).guideLines())
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.CenterEnd) {
            HomePillButton("Got it", onDismiss)
        }
    }
}

private fun thousands(n: Int): String = "%,d".format(n)

/** Balanced line breaks for the guides' texts: lines of even length, never one word left alone on the last. */
private fun TextStyle.guideLines(): TextStyle = copy(lineBreak = LineBreak.Heading)

private val DoneGreen = Color(0xFF3FC27A)
private val DoneInk = Color(0xFF08140C)
private const val DISABLED_ALPHA = 0.35f
