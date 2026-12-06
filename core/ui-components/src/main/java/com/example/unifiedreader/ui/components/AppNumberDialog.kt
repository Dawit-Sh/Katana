package com.example.unifiedreader.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType

/**
 * A dialog that asks for one whole number: the [title], a number field with its [unit] at the end and [hint] under it,
 * then Cancel and [confirm]. [accept] reads the typed text as the number, or null when it isn't taken; then nothing is
 * set, the dialog stays open and the hint turns to the error colour until the text changes.
 */
@Composable
fun AppNumberDialog(
    title: String,
    initial: String,
    unit: String,
    hint: String,
    confirm: String,
    accept: (String) -> Int?,
    onSet: (Int) -> Unit,
    onDismissRequest: () -> Unit,
) {
    var text by rememberSaveable(initial) { mutableStateOf(initial) }
    var refused by rememberSaveable(initial) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val submit: () -> Unit = {
        val number = accept(text)
        if (number != null) onSet(number) else refused = true
    }
    AppDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(text = title) },
        text = {
            AppTextField(
                value = text,
                onValueChange = { typed ->
                    text = typed.filter(Char::isDigit).take(NUMBER_DIGITS)
                    refused = false
                },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                singleLine = true,
                trailingIcon = { Text(text = unit) },
                supportingText = { Text(text = hint) },
                isError = refused,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        dismissButton = { AppDialogDismissButton(text = "Cancel", onClick = onDismissRequest) },
        confirmButton = { AppDialogConfirmButton(text = confirm, onClick = submit) },
    )
}

// Room for a number past any range a caller takes, so a refused one can be typed and told so.
private const val NUMBER_DIGITS = 4
