package com.jotty.android.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/**
 * Runs [refresh] every time the screen becomes visible (first shown, back from another screen or
 * app, or [key] / [enabled] changed) and, with [pollIntervalMs], again at that interval for as long
 * as it stays visible. Nothing runs while the screen is in the background.
 *
 * [refresh] must be quiet: no loading state and no error message, since the user did not ask for it.
 */
@Composable
fun RefreshOnResumeEffect(
    key: Any? = Unit,
    enabled: Boolean = true,
    pollIntervalMs: Long? = null,
    refresh: suspend () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentRefresh by rememberUpdatedState(refresh)
    LaunchedEffect(lifecycleOwner, key, enabled, pollIntervalMs) {
        if (!enabled) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                currentRefresh()
                delay(pollIntervalMs ?: break)
            }
        }
    }
}
