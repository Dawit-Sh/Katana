package com.example.unifiedreader.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.displayName
import com.example.unifiedreader.feature.navigation.navigationIcon
import com.example.unifiedreader.ui.components.AppButton
import com.example.unifiedreader.ui.components.AppDivider
import com.example.unifiedreader.ui.components.AppDividerDefaults
import com.example.unifiedreader.ui.components.AppIconButton
import com.example.unifiedreader.ui.components.AppIcons
import com.example.unifiedreader.ui.components.AppPanel
import com.example.unifiedreader.ui.components.AppProgressBar
import com.example.unifiedreader.ui.components.AppScreenBack
import com.example.unifiedreader.ui.components.AppScreenBackHandler
import com.example.unifiedreader.ui.components.AppScreenHost
import com.example.unifiedreader.ui.components.AppScreenTitle
import com.example.unifiedreader.ui.components.AppScreenTransition
import com.example.unifiedreader.ui.components.AppTextButton
import com.example.unifiedreader.ui.components.AppTonalButton
import com.example.unifiedreader.ui.components.AppWindowWidth
import com.example.unifiedreader.ui.components.currentAppWindowWidth

/** The first launch (Not now under the choices) or "Add a server" (a back arrow instead). */
enum class SourceStartMode {
    FirstLaunch,
    AddSource,
}

/**
 * "Where are your books?": the servers not connected yet and the files on this device. Picking a
 * server opens its connect page in place, which signs in and then shows the first sync, with the
 * library a tap away. [initialServer] opens straight on that server's page (Connect Kavita from an
 * empty library), and Back from there closes the flow.
 */
@Composable
fun SourceStartFlow(
    mode: SourceStartMode,
    servers: List<SourceSettingsEntry>,
    onImportFile: () -> Unit,
    onServerConnected: (SourceType) -> Unit,
    onOpenLibrary: (SourceType) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    initialServer: SourceType? = null,
    // Books on this device found where they are: a folder picked once, or the whole phone.
    onAddFolder: (() -> Unit)? = null,
    onFindOnPhone: (() -> Unit)? = null,
    // Katana Desk on a PC on this Wi-Fi: the pairing sheet, where only its code is typed.
    onKatanaDesk: (() -> Unit)? = null,
) {
    var page by rememberSaveable { mutableStateOf(initialServer) }
    // A server's page opened from the choices goes back to them; one opened directly closes the flow.
    val pageBack = page?.takeIf { initialServer == null }?.let { AppScreenBack<SourceType?>(target = null) { page = null } }
    // On the choices themselves Back closes the flow, as its close button does, instead of leaving the app.
    AppScreenBackHandler(enabled = pageBack == null) { onClose() }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        AppScreenHost(
            screen = page,
            back = pageBack,
            transitionFor = { _, to -> if (to != null) AppScreenTransition.Forward else AppScreenTransition.Backward },
            modifier = Modifier.fillMaxSize(),
        ) { shown ->
            val entry = shown?.let { server -> servers.firstOrNull { it.sourceType == server } }
            if (entry == null) {
                SourceStartChoices(
                    mode = mode,
                    servers = servers.filterNot { it.connection.hasStoredSession },
                    onServerSelected = { server -> page = server },
                    onImportFile = onImportFile,
                    onClose = onClose,
                    onAddFolder = onAddFolder,
                    onFindOnPhone = onFindOnPhone,
                    onKatanaDesk = onKatanaDesk,
                )
            } else {
                SourceConnectPage(
                    entry = entry,
                    canConnectAnother = servers.any { !it.connection.hasStoredSession && it.sourceType != entry.sourceType },
                    onServerConnected = onServerConnected,
                    onOpenLibrary = { onOpenLibrary(entry.sourceType) },
                    onConnectAnother = { page = null },
                    onBack = if (initialServer == null) ({ page = null }) else onClose,
                )
            }
        }
    }
}

/** The line between two choices, starting where their text starts. */
@Composable
private fun StartChoiceDivider() {
    AppDivider(
        modifier = Modifier.padding(start = 76.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = AppDividerDefaults.alpha),
    )
}

/** Books on this device: a folder picked once, the whole phone, or files one by one. */
@Composable
private fun DeviceStartChoices(
    onImportFile: () -> Unit,
    onAddFolder: (() -> Unit)?,
    onFindOnPhone: (() -> Unit)?,
) {
    if (onAddFolder != null) {
        SourceStartChoice(
            icon = SourceType.LOCAL.navigationIcon(),
            title = "A folder on this device",
            supporting = "Pick a folder once: its books show here, and new ones as you add them",
            onClick = onAddFolder,
        )
        StartChoiceDivider()
    }
    if (onFindOnPhone != null) {
        SourceStartChoice(
            icon = SourceType.LOCAL.navigationIcon(),
            title = "Find books on this device",
            supporting = "Katana looks through this device for books (needs All files access)",
            onClick = onFindOnPhone,
        )
        StartChoiceDivider()
    }
    SourceStartChoice(
        icon = SourceType.LOCAL.navigationIcon(),
        title = "Files on this device",
        supporting = "Import EPUB, PDF, DjVu, CBZ, CBR, CB7, CBT, MOBI, AZW, AZW3 or FB2 files",
        onClick = onImportFile,
    )
}

@Composable
private fun SourceStartChoices(
    mode: SourceStartMode,
    servers: List<SourceSettingsEntry>,
    onServerSelected: (SourceType) -> Unit,
    onImportFile: () -> Unit,
    onClose: () -> Unit,
    onAddFolder: (() -> Unit)? = null,
    onFindOnPhone: (() -> Unit)? = null,
    onKatanaDesk: (() -> Unit)? = null,
) {
    SourceStartPage(onBack = onClose.takeIf { mode == SourceStartMode.AddSource }) {
        val scheme = MaterialTheme.colorScheme
        ThemeCovers(
            card = scheme.surfaceContainerHighest,
            accent = scheme.primary,
            third = scheme.tertiary,
            frame = scheme.onTertiary.copy(alpha = 0.6f),
            coverSize = DpSize(56.dp, 84.dp),
            gap = 12.dp,
            modifier = Modifier.padding(start = 4.dp, bottom = 30.dp),
        )
        AppScreenTitle(text = "Where are your books?")
        SourceStartLead(
            text = "Katana reads EPUB, PDF, DjVu, comics (CBZ, CBR, CB7, CBT), MOBI, AZW, AZW3 and FB2 " +
                "from your own server, your PC or this device.",
        )
        Spacer(modifier = Modifier.height(30.dp))
        AppPanel(modifier = Modifier.fillMaxWidth()) {
            servers.forEachIndexed { index, entry ->
                if (index > 0) StartChoiceDivider()
                SourceStartChoice(
                    icon = entry.sourceType.navigationIcon(),
                    title = entry.sourceType.displayName(),
                    supporting = entry.sourceType.startChoiceLine(),
                    onClick = { onServerSelected(entry.sourceType) },
                )
            }
            if (onKatanaDesk != null && servers.isNotEmpty()) StartChoiceDivider()
            if (onKatanaDesk != null) SourceStartChoice(AppIcons.Computer, "Katana Desk", KATANA_DESK_START_LINE, onKatanaDesk)
            if (servers.isNotEmpty() || onKatanaDesk != null) StartChoiceDivider()
            DeviceStartChoices(onImportFile = onImportFile, onAddFolder = onAddFolder, onFindOnPhone = onFindOnPhone)
        }
        if (mode == SourceStartMode.FirstLaunch) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AppTextButton(onClick = onClose) {
                    Text(text = "Not now", fontWeight = FontWeight.SemiBold)
                }
                Text(
                    text = "You can connect more servers later in Settings.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun SourceStartChoice(
    icon: ImageVector,
    title: String,
    supporting: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 76.dp)
            .padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = AppIcons.NavigateNext,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * A server's connect page. Before signing in: the form. Once signed in from here, it starts the
 * first sync and shows it filling, with Open library ready at once, since books appear as they
 * arrive.
 */
@Composable
private fun SourceConnectPage(
    entry: SourceSettingsEntry,
    canConnectAnother: Boolean,
    onServerConnected: (SourceType) -> Unit,
    onOpenLibrary: () -> Unit,
    onConnectAnother: () -> Unit,
    onBack: () -> Unit,
) {
    val connection = entry.connection
    val name = entry.sourceType.displayName()
    var signingIn by rememberSaveable(entry.sourceType) { mutableStateOf(false) }
    LaunchedEffect(signingIn, connection.hasStoredSession, connection.isConnecting) {
        if (signingIn && connection.hasStoredSession && !connection.isConnecting) {
            signingIn = false
            onServerConnected(entry.sourceType)
            entry.actions.onSync()
        }
    }
    val wifiSearch = rememberWifiServerSearch(entry)
    SourceStartPage(onBack = onBack) {
        if (!connection.hasStoredSession) {
            AppScreenTitle(text = "Connect $name")
            SourceStartLead(text = "Use the address you open $name at in a browser, and your $name account.")
            WifiServerSearchLine(search = wifiSearch, serverName = name)
            Spacer(modifier = Modifier.height(24.dp))
            AppPanel(modifier = Modifier.fillMaxWidth()) {
                ServerConnectionForm(
                    state = connection.toFormState(),
                    onDisplayNameChanged = entry.actions.onDisplayNameChanged,
                    onBaseUrlChanged = entry.actions.onBaseUrlChanged,
                    onBackupBaseUrlChanged = entry.actions.onBackupBaseUrlChanged,
                    onUsernameChanged = entry.actions.onUsernameChanged,
                    onPasswordChanged = entry.actions.onPasswordChanged,
                    onConnect = {
                        signingIn = true
                        entry.actions.onConnect()
                    },
                    showDisplayName = false,
                    fullWidthConnect = true,
                )
            }
            Text(
                text = "The backup address is tried when the first one doesn't answer, such as a VPN address for when you are away from home.",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 14.dp),
            )
            return@SourceStartPage
        }
        AppScreenTitle(text = name)
        Spacer(modifier = Modifier.height(12.dp))
        ServerStatus(entry = entry)
        Spacer(modifier = Modifier.height(28.dp))
        AppPanel(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                val sync = firstSyncState(connection, entry.lastSyncedAtEpochMillis, startingSync = signingIn)
                Text(text = sync.title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp), fontWeight = FontWeight.SemiBold)
                if (sync.running) {
                    AppProgressBar(
                        fraction = connection.syncProgressFraction,
                        modifier = Modifier
                            .padding(top = 14.dp)
                            .fillMaxWidth(),
                    )
                }
                sync.detail?.let { detail ->
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = if (sync.failed || sync.warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Text(
                    text = if (sync.running) {
                        "Your books appear when it's done, and you can leave this page meanwhile. $name opens first when you start the app."
                    } else {
                        "$name opens first when you start the app."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
                if (sync.failed || sync.notStarted) {
                    AppTonalButton(onClick = entry.actions.onSync, modifier = Modifier.padding(top = 12.dp)) {
                        Text(text = if (sync.failed) "Try again" else "Sync now", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppButton(onClick = onOpenLibrary, modifier = Modifier.weight(1f).height(46.dp)) {
                Text(text = "Open library", fontWeight = FontWeight.SemiBold)
            }
            if (canConnectAnother) {
                AppTonalButton(onClick = onConnectAnother, modifier = Modifier.height(46.dp)) {
                    Text(text = "Connect another", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** A page of the flow: a centred column (the full width on phones) under an optional back arrow. */
@Composable
private fun SourceStartPage(
    onBack: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val compact = currentAppWindowWidth() == AppWindowWidth.Compact
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = if (compact) 16.dp else 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.CenterStart) {
            if (onBack != null) {
                AppIconButton(onClick = onBack) {
                    Icon(imageVector = AppIcons.ArrowBack, contentDescription = "Back")
                }
            }
        }
        Column(
            modifier = Modifier
                .widthIn(max = SourceStartColumnMaxWidth)
                .fillMaxWidth()
                .padding(top = if (compact) 16.dp else 56.dp, bottom = 32.dp),
            content = content,
        )
    }
}

@Composable
private fun SourceStartLead(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 23.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 10.dp),
    )
}

private fun SourceType.startChoiceLine(): String = when (this) {
    SourceType.KAVITA -> "Manga, comics and books from a Kavita server"
    SourceType.STUMP -> "Comics, manga and books from a Stump server"
    SourceType.GRIMMORY -> "Books from a Grimmory server"
    SourceType.LOCAL -> "Import EPUB, PDF, DjVu, CBZ, CBR, CB7, CBT, MOBI, AZW, AZW3 or FB2 files"
    SourceType.KATANA_DESK -> "Every book on your PC's Katana Desk, at home or away"
}

private const val KATANA_DESK_START_LINE = "Your PC on this Wi-Fi: type the code it shows, and the book you read there comes here"

private val SourceStartColumnMaxWidth = 560.dp
