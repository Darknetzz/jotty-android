package com.jotty.android.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jotty.android.R
import com.jotty.android.data.preferences.SettingsRepository
import com.jotty.android.ui.common.mainScreenTabContentPadding
import com.jotty.android.ui.theme.DEFAULT_CUSTOM_ACCENT_HEX
import com.jotty.android.ui.theme.THEME_COLOR_SERVER
import com.jotty.android.util.AppLocale
import kotlinx.coroutines.launch

@Composable
fun AppearanceSettingsScreen(settingsRepository: SettingsRepository) {
    val scope = rememberCoroutineScope()
    val themeMode by settingsRepository.themeMode.collectAsStateWithLifecycle(initialValue = null)
    val themeColor by settingsRepository.themeColor.collectAsStateWithLifecycle(initialValue = "default")
    val themeCustomAccentHex by settingsRepository.themeCustomAccentHex.collectAsStateWithLifecycle(
        initialValue = DEFAULT_CUSTOM_ACCENT_HEX,
    )
    val themeCustomTintedBackgrounds by settingsRepository.themeCustomTintedBackgrounds.collectAsStateWithLifecycle(
        initialValue = false,
    )
    val readerTextScale by settingsRepository.readerTextScale.collectAsStateWithLifecycle(initialValue = 1.0f)
    val contentPaddingMode by settingsRepository.contentPaddingMode.collectAsStateWithLifecycle(initialValue = "comfortable")
    val reducedMotionMode by settingsRepository.reducedMotionMode.collectAsStateWithLifecycle(initialValue = null)
    val showNoteListDates by settingsRepository.showNoteListDates.collectAsStateWithLifecycle(initialValue = true)
    val showNoteListCategories by settingsRepository.showNoteListCategories.collectAsStateWithLifecycle(initialValue = true)
    val listDateFormat by settingsRepository.listDateFormat.collectAsStateWithLifecycle(initialValue = "date")
    val bottomNavLabels by settingsRepository.bottomNavLabels.collectAsStateWithLifecycle(initialValue = "show")
    val markdownEditorMonospace by settingsRepository.markdownEditorMonospace.collectAsStateWithLifecycle(initialValue = false)
    val contentVerticalDp = if (contentPaddingMode == "compact") 8 else 16
    val noteListMetadataMode =
        when {
            showNoteListDates && showNoteListCategories -> "both"
            showNoteListDates -> "dates"
            showNoteListCategories -> "categories"
            else -> "none"
        }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .mainScreenTabContentPadding(topComfortDp = contentVerticalDp)
                .verticalScroll(rememberScrollState()),
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            AppLanguageListItem()
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.theme_mode_label)) },
                supportingContent = {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            null to R.string.theme_system,
                            "light" to R.string.theme_light,
                            "dark" to R.string.theme_dark,
                        ).forEach { (value, labelRes) ->
                            val isSelected =
                                when (value) {
                                    null -> themeMode.isNullOrBlank()
                                    else -> themeMode == value
                                }
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    scope.launch {
                                        settingsRepository.setThemeMode(value)
                                    }
                                },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.theme_color_label)) },
                supportingContent = {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        buildList {
                            add("default" to R.string.theme_color_default)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                add("dynamic" to R.string.theme_dynamic)
                            }
                            add("amoled" to R.string.theme_amoled)
                            add("sepia" to R.string.theme_sepia)
                            add("midnight" to R.string.theme_midnight)
                            add("rose" to R.string.theme_rose)
                            add("ocean" to R.string.theme_ocean)
                            add("forest" to R.string.theme_forest)
                            add("lavender" to R.string.theme_lavender)
                            add("sunset" to R.string.theme_sunset)
                            add("graphite" to R.string.theme_graphite)
                            add("custom" to R.string.theme_custom)
                            add(THEME_COLOR_SERVER to R.string.theme_server)
                        }.forEach { (value, labelRes) ->
                            FilterChip(
                                selected = themeColor == value,
                                onClick = {
                                    scope.launch {
                                        settingsRepository.setThemeColor(value)
                                    }
                                },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                        if (themeColor == THEME_COLOR_SERVER) {
                            Text(
                                stringResource(R.string.theme_server_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (themeColor == "custom") {
                            CustomThemeColorSection(
                                accentHex = themeCustomAccentHex,
                                tintedBackgrounds = themeCustomTintedBackgrounds,
                                onAccentHexChange = { hex ->
                                    scope.launch { settingsRepository.setThemeCustomAccentHex(hex) }
                                },
                                onTintedBackgroundsChange = { tinted ->
                                    scope.launch { settingsRepository.setThemeCustomTintedBackgrounds(tinted) }
                                },
                            )
                        }
                    }
                },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.note_list_metadata)) },
                supportingContent = {
                    Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(
                            stringResource(R.string.note_list_metadata_description),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                "both" to R.string.note_list_metadata_both,
                                "dates" to R.string.note_list_metadata_dates,
                                "categories" to R.string.note_list_metadata_categories,
                                "none" to R.string.note_list_metadata_none,
                            ).forEach { (value, labelRes) ->
                                FilterChip(
                                    selected = noteListMetadataMode == value,
                                    onClick = {
                                        scope.launch {
                                            when (value) {
                                                "both" -> {
                                                    settingsRepository.setShowNoteListDates(true)
                                                    settingsRepository.setShowNoteListCategories(true)
                                                }
                                                "dates" -> {
                                                    settingsRepository.setShowNoteListDates(true)
                                                    settingsRepository.setShowNoteListCategories(false)
                                                }
                                                "categories" -> {
                                                    settingsRepository.setShowNoteListDates(false)
                                                    settingsRepository.setShowNoteListCategories(true)
                                                }
                                                else -> {
                                                    settingsRepository.setShowNoteListDates(false)
                                                    settingsRepository.setShowNoteListCategories(false)
                                                }
                                            }
                                        }
                                    },
                                    label = { Text(stringResource(labelRes)) },
                                )
                            }
                        }
                    }
                },
            )
            if (showNoteListDates) {
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text(stringResource(R.string.list_date_format)) },
                    supportingContent = {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                "date" to R.string.list_date_format_date,
                                "relative" to R.string.list_date_format_relative,
                            ).forEach { (value, labelRes) ->
                                FilterChip(
                                    selected = listDateFormat == value,
                                    onClick = {
                                        scope.launch {
                                            settingsRepository.setListDateFormat(value)
                                        }
                                    },
                                    label = { Text(stringResource(labelRes)) },
                                )
                            }
                        }
                    },
                )
            }
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.bottom_nav_labels)) },
                supportingContent = {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "show" to R.string.bottom_nav_labels_show,
                            "icons_only" to R.string.bottom_nav_labels_icons_only,
                        ).forEach { (value, labelRes) ->
                            FilterChip(
                                selected = bottomNavLabels == value,
                                onClick = {
                                    scope.launch {
                                        settingsRepository.setBottomNavLabels(value)
                                    }
                                },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.markdown_editor_monospace)) },
                supportingContent = {
                    Text(
                        stringResource(R.string.markdown_editor_monospace_description),
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                trailingContent = {
                    Switch(
                        checked = markdownEditorMonospace,
                        onCheckedChange = {
                            scope.launch {
                                settingsRepository.setMarkdownEditorMonospace(it)
                            }
                        },
                    )
                },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.content_padding)) },
                supportingContent = {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "comfortable" to R.string.content_padding_comfortable,
                            "compact" to R.string.content_padding_compact,
                        ).forEach { (value, labelRes) ->
                            FilterChip(
                                selected = contentPaddingMode == value,
                                onClick = {
                                    scope.launch {
                                        settingsRepository.setContentPaddingMode(value)
                                    }
                                },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.reader_text_size)) },
                supportingContent = {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            0.75f to R.string.text_size_xsmall,
                            0.85f to R.string.text_size_small,
                            1.0f to R.string.text_size_medium,
                            1.15f to R.string.text_size_large,
                            1.3f to R.string.text_size_xlarge,
                        ).forEach { (value, labelRes) ->
                            FilterChip(
                                selected = readerTextScale == value,
                                onClick = {
                                    scope.launch {
                                        settingsRepository.setReaderTextScale(value)
                                    }
                                },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.motion_effects_label)) },
                supportingContent = {
                    Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(
                            stringResource(R.string.motion_effects_description),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                null to R.string.motion_effects_off,
                                "off" to R.string.motion_effects_on,
                                "system" to R.string.motion_effects_system,
                            ).forEach { (storedValue, labelRes) ->
                                val isSelected =
                                    when (storedValue) {
                                        null ->
                                            reducedMotionMode.isNullOrBlank() || reducedMotionMode == "on"
                                        "off" -> reducedMotionMode == "off"
                                        "system" -> reducedMotionMode == "system"
                                        else -> false
                                    }
                                FilterChip(
                                    selected = isSelected,
                                    onClick = {
                                        scope.launch {
                                            settingsRepository.setReducedMotionMode(storedValue)
                                        }
                                    },
                                    label = { Text(stringResource(labelRes)) },
                                )
                            }
                        }
                    }
                },
            )
        }
        Spacer(modifier = Modifier.height(32.dp))
    }
}

/** Language chips: follow the system, or one of [AppLocale.SUPPORTED]. */
@Composable
private fun AppLanguageListItem() {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val current = remember { AppLocale.current(context) }
    ListItem(
        headlineContent = { Text(stringResource(R.string.app_language)) },
        supportingContent = {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                (listOf<String?>(null) + AppLocale.SUPPORTED).forEach { tag ->
                    FilterChip(
                        selected = current == tag,
                        onClick = { if (tag != current) activity?.let { AppLocale.set(it, tag) } },
                        label = {
                            Text(
                                stringResource(
                                    when (tag) {
                                        null -> R.string.app_language_system
                                        "nb" -> R.string.app_language_name_nb
                                        else -> R.string.app_language_name_en
                                    },
                                ),
                            )
                        },
                    )
                }
            }
        },
    )
}
