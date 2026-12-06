package com.example.unifiedreader.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.unifiedreader.journal.ReadingGoal
import com.example.unifiedreader.ui.components.AppMenu
import com.example.unifiedreader.ui.components.AppMenuChoiceItem
import com.example.unifiedreader.ui.components.AppMenuHeading
import com.example.unifiedreader.ui.components.AppNumberDialog

/**
 * What a tap on Home's goal (the TODAY card, the goal chip) opens: the same menu as the Journal's and Settings' goal,
 * the goals to pick from and Custom last, which asks for the minutes (5 to 600). [content] draws the card and gets
 * the call that opens the menu; the menu hangs from the card.
 */
@Composable
internal fun HomeGoalMenu(
    goalMinutes: Int,
    onSet: (Int) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (open: () -> Unit) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        content { choosing = true }
        AppMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
            AppMenuHeading(text = HomeGoalCopy.Heading)
            ReadingGoal.Choices.forEach { minutes ->
                AppMenuChoiceItem(
                    text = ReadingGoal.label(minutes),
                    selected = minutes == goalMinutes,
                    onClick = {
                        onSet(minutes)
                        choosing = false
                    },
                )
            }
            AppMenuChoiceItem(
                text = ReadingGoal.customChoice(goalMinutes),
                selected = ReadingGoal.isCustom(goalMinutes),
                onClick = {
                    choosing = false
                    typing = true
                },
            )
        }
        if (typing) {
            AppNumberDialog(
                title = HomeGoalCopy.CustomTitle,
                initial = goalMinutes.takeIf(ReadingGoal::isCustom)?.toString().orEmpty(),
                unit = HomeGoalCopy.Minutes,
                hint = ReadingGoal.CUSTOM_RANGE,
                confirm = HomeGoalCopy.SetGoal,
                accept = ReadingGoal::parseCustom,
                onSet = { minutes ->
                    onSet(minutes)
                    typing = false
                },
                onDismissRequest = { typing = false },
            )
        }
    }
}

/** The goal menu's words, the same as the Journal's. */
internal object HomeGoalCopy {
    const val Heading = "Daily reading goal"
    const val CustomTitle = "Your own daily goal"
    const val Minutes = "min"
    const val SetGoal = "Set"
}
