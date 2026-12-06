package com.example.unifiedreader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.unifiedreader.feature.library.LibraryBrowseTopBarContainer
import com.example.unifiedreader.ui.components.AppBarSwitch
import com.example.unifiedreader.ui.components.AppIconButton
import com.example.unifiedreader.ui.components.AppIcons
import com.example.unifiedreader.ui.components.AppTopBarDefaults
import com.example.unifiedreader.ui.components.appSystemBars
import com.example.unifiedreader.ui.components.appBadgeDot

/**
 * The settings bar. The hub has no name in it (the rail or the drawer already says Settings); a
 * page opened over the hub shows Back and its [title]. No glass until something scrolls under it.
 */
@Composable
fun SettingsTopBar(
    title: String?,
    onDrawerClick: (() -> Unit)?,
    onBack: (() -> Unit)?,
    scrolled: Boolean = false,
) {
    ThemedTopBarContainer(surfaceVisible = scrolled) {
        // A settings page's title and back arrow change with the page, in step with its slide.
        AppBarSwitch(
            targetState = title to onBack,
            contentKey = { (shownTitle, _) -> shownTitle },
            contentAlignment = Alignment.CenterStart,
            label = "settingsTopBar",
        ) { (title, onBack) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    AppIconButton(onClick = onBack) {
                        Icon(
                            imageVector = AppIcons.ArrowBack,
                            contentDescription = "Back to settings",
                        )
                    }
                } else if (onDrawerClick != null) {
                    DrawerMenuButton(onClick = onDrawerClick)
                }
                if (title != null) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
        }
    }
}

/**
 * The journal's bar: only the menu while the drawer is the navigation (the journal's period is its
 * title, and the rail or the drawer already says Journal). No glass until something scrolls under
 * it. Importing a file is the library's.
 */
@Composable
fun JournalTopBar(
    onDrawerClick: (() -> Unit)?,
    scrolled: Boolean = false,
    // Back to the Journal tab, when this journal was opened from its "Every sitting".
    onBack: (() -> Unit)? = null,
) {
    // Every sitting: the screen's colour covers the status bar and the bar's whole band, fading out from its last
    // 8 dp, so nothing scrolling up shows above the bar or sliced in the gap beside it. Once something scrolls under
    // the bar, the fade reaches on below it, so a row passing under the bar fades out instead of being cut at its edge.
    val band = MaterialTheme.colorScheme.background
    val statusBarTop = WindowInsets.appSystemBars.getTop(LocalDensity.current).toFloat()
    val under by animateFloatAsState(if (scrolled) 1f else 0f, label = "everySittingFade")
    val backdrop = if (onBack == null) {
        Modifier
    } else {
        Modifier.drawBehind {
            val fade = AppTopBarDefaults.bottomMargin.toPx() + EVERY_SITTING_FADE.toPx() * under
            val solid = size.height - AppTopBarDefaults.bottomMargin.toPx()
            drawRect(band, topLeft = Offset(0f, -statusBarTop), size = Size(size.width, solid + statusBarTop))
            drawRect(
                Brush.verticalGradient(listOf(band, band.copy(alpha = 0f)), startY = solid, endY = solid + fade),
                topLeft = Offset(0f, solid),
                size = Size(size.width, fade),
            )
        }
    }
    ThemedTopBarContainer(modifier = backdrop, surfaceVisible = scrolled) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                AppIconButton(onClick = onBack) {
                    Icon(imageVector = AppIcons.ArrowBack, contentDescription = "Back to the journal")
                }
                // Says where he is, so the bar isn't a lone arrow over an empty band.
                Text(
                    text = "Every sitting",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (onDrawerClick != null) {
                DrawerMenuButton(onClick = onDrawerClick)
            }
        }
    }
}

@Composable
internal fun ThemedTopBarContainer(
    modifier: Modifier = Modifier,
    surfaceVisible: Boolean = true,
    containerColor: Color? = null,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    LibraryBrowseTopBarContainer(
        modifier = modifier,
        surfaceVisible = surfaceVisible,
        containerColor = containerColor,
        content = content,
    )
}

/** True while something waits in the drawer (an app update), to dot the menu button. */
val LocalDrawerButtonDot = staticCompositionLocalOf { false }

@Composable
internal fun DrawerMenuButton(onClick: () -> Unit) {
    val hasDot = LocalDrawerButtonDot.current
    AppIconButton(onClick = onClick) {
        Icon(
            imageVector = AppIcons.Menu,
            contentDescription = if (hasDot) "Open navigation drawer, update available" else "Open navigation drawer",
            modifier = Modifier.appBadgeDot(visible = hasDot, color = MaterialTheme.colorScheme.primary),
        )
    }
}

// How far below the Every sitting bar its fade reaches once something scrolls under it.
private val EVERY_SITTING_FADE = 24.dp
