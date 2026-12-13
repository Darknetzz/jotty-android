package com.jotty.android.ui.common

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.jotty.android.R

/**
 * Opens the current instance's API key page (Jotty web, Settings → Profile) in the browser.
 * Null where there is no current instance to open.
 */
val LocalOpenJottyApiKeySettings = compositionLocalOf<(() -> Unit)?> { null }

/** "Open API key settings in Jotty" button; renders nothing without [LocalOpenJottyApiKeySettings]. */
@Composable
fun OpenJottyApiKeySettingsButton(
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    onOpened: () -> Unit = {},
) {
    val open = LocalOpenJottyApiKeySettings.current ?: return
    OpenJottyApiKeySettingsButton(
        onClick = {
            onOpened()
            open()
        },
        modifier = modifier,
        color = color,
    )
}

@Composable
fun OpenJottyApiKeySettingsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    TextButton(onClick = onClick, modifier = modifier) {
        Text(
            stringResource(R.string.open_jotty_api_key_settings),
            color = if (color == Color.Unspecified) LocalContentColor.current else color,
        )
    }
}
