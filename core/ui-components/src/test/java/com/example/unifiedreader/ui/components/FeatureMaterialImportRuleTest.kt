package com.example.unifiedreader.ui.components

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Feature and app code builds screens from the `core:ui-components` kit, not from raw
 * Material components. This keeps every screen on one set of shapes, colors, and
 * paddings. Material primitives that the kit does not cover (`Scaffold`,
 * `ModalNavigationDrawer`, navigation rail) stay allowed: they are structural and carry no
 * styling of their own.
 */
class FeatureMaterialImportRuleTest {

    private val forbiddenMaterialSymbols = setOf(
        "Card", "ElevatedCard", "OutlinedCard", "Surface",
        "AlertDialog", "BasicAlertDialog", "ModalBottomSheet",
        "TopAppBar", "CenterAlignedTopAppBar", "MediumTopAppBar", "LargeTopAppBar",
        "FilterChip", "AssistChip", "InputChip", "SuggestionChip", "ElevatedFilterChip",
        "ElevatedAssistChip", "ElevatedSuggestionChip",
        "Button", "OutlinedButton", "TextButton", "FilledTonalButton", "ElevatedButton",
        "IconButton", "FilledIconButton", "FilledTonalIconButton", "OutlinedIconButton",
        "HorizontalDivider", "VerticalDivider",
        "DropdownMenu", "DropdownMenuItem",
        "SingleChoiceSegmentedButtonRow", "MultiChoiceSegmentedButtonRow", "SegmentedButton",
        "LinearProgressIndicator", "CircularProgressIndicator",
        "OutlinedTextField", "TextField", "ListItem",
        "FloatingActionButton", "ExtendedFloatingActionButton", "SmallFloatingActionButton",
        "LargeFloatingActionButton",
        "Checkbox", "TriStateCheckbox", "Switch", "Slider", "RangeSlider", "RadioButton",
        "Snackbar", "SnackbarHost", "NavigationDrawerItem", "NavigationDrawerItemDefaults",
        "SegmentedButtonDefaults", "SliderDefaults", "CheckboxDefaults", "SwitchDefaults",
        "ButtonDefaults", "IconButtonDefaults",
    )


    /**
     * Files let through for now, with what they still import: the Home, Notes and Journal screens shipped in
     * 1.4.0 with their own sheets, and move onto the kit's next. This list may only shrink.
     */
    private val allowedForNow: Map<String, Set<String>> = mapOf(
        "feature/home/src/main/java/com/example/unifiedreader/feature/home/HomeScreen.kt" to
            setOf("androidx.compose.material3.ModalBottomSheet"),
        "feature/home/src/main/java/com/example/unifiedreader/feature/home/KatanaParts.kt" to
            setOf("androidx.compose.material3.ModalBottomSheet"),
    )

    private val forbiddenImports: Set<String> =
        forbiddenMaterialSymbols.map { "androidx.compose.material3.$it" }.toSet() +
            setOf("androidx.compose.ui.window.Dialog", "androidx.compose.material3.*")

    /**
     * Stock shapes and marks the kit replaced (pill controls, segments without a checkmark), and
     * button colours written in place of `AppButtonDefaults` (also caught when fully qualified).
     */
    private val forbiddenReferences = listOf(
        "ButtonDefaults", "IconButtonDefaults",
        "FilterChipDefaults.shape", "SegmentedButtonDefaults.Icon", "SegmentedButtonDefaults.ActiveIcon",
    ).associateWith { reference -> Regex("""\b${Regex.escape(reference)}\b""") }

    @Test
    fun `feature and app main sources use the component kit instead of raw Material components`() {
        val root = repositoryRoot()
        val sourceRoots = listOf(root.resolve("app/src/main")) +
            (root.resolve("feature").listFiles { file -> file.isDirectory }?.map { it.resolve("src/main") }
                ?: emptyList())
        val violations = sourceRoots
            .filter { it.isDirectory }
            .flatMap { sourceRoot -> sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" } }
            .flatMap { file ->
                val path = file.relativeTo(root).invariantSeparatorsPath
                (forbiddenImportsIn(file) + forbiddenReferencesIn(file))
                    .filterNot { it in allowedForNow[path].orEmpty() }
                    .map { "$path: $it" }
            }
            .sorted()

        assertTrue(
            "Use core:ui-components (AppPanel, AppDialog, AppButton, AppIcons, ...) instead of these:\n" +
                violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    private fun forbiddenImportsIn(file: File): List<String> =
        file.useLines { lines ->
            lines.map { it.trim() }
                .filter { it.startsWith("import ") }
                .map { it.removePrefix("import ").substringBefore(" as ").trim() }
                .filter { it in forbiddenImports || it.startsWith("androidx.compose.material.icons.") }
                .toList()
        }

    private fun forbiddenReferencesIn(file: File): List<String> =
        file.useLines { lines ->
            lines.flatMap { line ->
                forbiddenReferences.filterValues { it.containsMatchIn(line) }.keys
            }.toList()
        }

    private fun repositoryRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null && !dir.resolve("settings.gradle.kts").isFile) dir = dir.parentFile
        return requireNotNull(dir) { "settings.gradle.kts not found above ${System.getProperty("user.dir")}" }
    }
}
