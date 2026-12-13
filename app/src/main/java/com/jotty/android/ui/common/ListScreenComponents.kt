package com.jotty.android.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyOff
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jotty.android.R
import com.jotty.android.data.local.NetworkConnectivityMonitor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Stable
class ListScreenState(
    loading: Boolean = false,
    errorMessage: String? = null,
) {
    var loading by mutableStateOf(loading)
    var errorMessage by mutableStateOf(errorMessage)
}

@Composable
fun rememberListScreenState(
    loading: Boolean = false,
    errorMessage: String? = null,
): ListScreenState = remember { ListScreenState(loading, errorMessage) }

/** Centered loading spinner for list screens. */
@Composable
fun LoadingState(
    modifier: Modifier = Modifier,
    message: String? = null,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            if (message != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Prominent warning when the app cannot reach the server (shared connectivity monitor). */
@Composable
fun OfflineConnectivityBanner(
    isOnline: Boolean,
    onRetrySync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (isOnline) return
    // MainScreen shows ApiKeyRejectedBanner for this case; don't stack two warnings.
    val apiKeyRejected by NetworkConnectivityMonitor.isApiKeyRejected.collectAsStateWithLifecycle()
    if (apiKeyRejected) return

    Card(
        modifier = modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                Icons.Default.WifiOff,
                contentDescription = stringResource(R.string.cd_offline),
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(28.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.connectivity_not_established_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.connectivity_not_established_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            TextButton(onClick = onRetrySync) {
                Text(
                    stringResource(R.string.connectivity_retry_sync),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

/**
 * App-wide warning while the server refuses the instance's API key (HTTP 401). [savesLocally]
 * picks the text: with local storage on, edits are queued; without it they cannot be saved.
 */
@Composable
fun ApiKeyRejectedBanner(
    savesLocally: Boolean,
    onEditInstance: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                Icons.Default.KeyOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(28.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.api_key_rejected_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text =
                        stringResource(
                            if (savesLocally) {
                                R.string.api_key_rejected_body_local
                            } else {
                                R.string.api_key_rejected_body_online
                            },
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            OpenJottyApiKeySettingsButton(color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = onRetry) {
                Text(stringResource(R.string.retry), color = MaterialTheme.colorScheme.onErrorContainer)
            }
            TextButton(onClick = onEditInstance) {
                Text(stringResource(R.string.edit_instance), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

/** The "couldn't save" snackbar text, naming the rejected API key when that is the reason. */
@Composable
fun saveFailedMessage(): String {
    val apiKeyRejected by NetworkConnectivityMonitor.isApiKeyRejected.collectAsStateWithLifecycle()
    return stringResource(if (apiKeyRejected) R.string.save_failed_api_key else R.string.save_failed)
}

/** Error text with a retry button. */
@Composable
fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}

/**
 * Keeps the last non-empty [current] list visible while [refreshing] so Room sync replace
 * (delete-all + insert) does not flash an empty state between the old and new snapshots.
 * Clears the stale cache when [refreshing] ends and [current] is still empty.
 */
@Composable
fun <T> rememberStaleListWhileRefresh(
    current: List<T>,
    refreshing: Boolean,
): StaleListDisplay<T> {
    var stale by remember { mutableStateOf(emptyList<T>()) }
    if (current.isNotEmpty()) {
        stale = current
    }
    // Room may emit an empty list for a frame after sync ends but before the replace is visible.
    // Wait until refresh finishes and the cache stays empty before dropping the stale snapshot.
    LaunchedEffect(refreshing, current) {
        if (!refreshing && current.isEmpty() && stale.isNotEmpty()) {
            delay(150)
            if (!refreshing && current.isEmpty()) {
                stale = emptyList()
            }
        }
    }
    val display = if (current.isNotEmpty()) current else stale
    val showEmpty = display.isEmpty() && !refreshing
    return StaleListDisplay(displayItems = display, showEmpty = showEmpty)
}

@Stable
data class StaleListDisplay<T>(
    val displayItems: List<T>,
    val showEmpty: Boolean,
)

/**
 * Shared list-screen layout: shows [LoadingState], [ErrorState], [EmptyState], or [PullToRefreshBox] with [content].
 * Use when you have a list that can be loading, in error, empty, or showing items with pull-to-refresh.
 *
 * [showSkeleton] — full-list shimmer (initial load). [isRefreshing] — pull-to-refresh indicator only
 * (user-initiated refresh). Do not bind background sync to [isRefreshing]; [PullToRefreshBox] blocks touches
 * while refreshing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreenContent(
    showSkeleton: Boolean,
    isRefreshing: Boolean,
    error: String?,
    isEmpty: Boolean,
    onRetry: () -> Unit,
    emptyIcon: ImageVector,
    emptyTitle: String,
    emptySubtitle: String? = null,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val pullRefreshState = rememberPullToRefreshState()
    when {
        showSkeleton -> ListLoadingSkeleton(modifier = modifier)
        else ->
            PullToRefreshBox(
                modifier = modifier,
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                state = pullRefreshState,
            ) {
                when {
                    error != null && isEmpty ->
                        ScrollableFullSize {
                            ErrorState(message = error, onRetry = onRetry)
                        }
                    isEmpty ->
                        ScrollableFullSize {
                            EmptyState(
                                icon = emptyIcon,
                                title = emptyTitle,
                                subtitle = emptySubtitle,
                            )
                        }
                    else -> content()
                }
            }
    }
}

/** Full-size vertically scrollable wrapper so a non-list child still drives pull-to-refresh. */
@Composable
private fun ScrollableFullSize(content: @Composable () -> Unit) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
    ) {
        content()
    }
}

/** Empty-list placeholder with an icon, title, and optional subtitle. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                icon,
                contentDescription = title,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.outline,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/**
 * Wraps [content] in a swipe-to-delete dismiss box when [enabled].
 * When swiped end-to-start, calls [onDelete] and shows a red delete background.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeToDeleteContainer(
    enabled: Boolean,
    onDelete: suspend () -> Unit,
    modifier: Modifier = Modifier,
    deleteConfirmMessage: String? = null,
    content: @Composable () -> Unit,
) {
    if (enabled) {
        val dismissState = rememberSwipeToDismissBoxState()
        var showDeleteConfirm by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val resolvedConfirmMessage =
            deleteConfirmMessage ?: stringResource(R.string.delete_confirm_generic)
        LaunchedEffect(dismissState.currentValue) {
            if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                showDeleteConfirm = true
            }
        }
        if (showDeleteConfirm) {
            ConfirmDeleteDialog(
                message = resolvedConfirmMessage,
                onDismiss = {
                    showDeleteConfirm = false
                    scope.launch { dismissState.reset() }
                },
                onConfirm = {
                    showDeleteConfirm = false
                    scope.launch {
                        onDelete()
                        dismissState.reset()
                    }
                },
            )
        }
        SwipeToDismissBox(
            state = dismissState,
            modifier = modifier.fillMaxWidth(),
            enableDismissFromStartToEnd = false,
            backgroundContent = {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.error)
                            .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.delete),
                        tint = MaterialTheme.colorScheme.onError,
                    )
                }
            },
        ) {
            content()
        }
    } else {
        content()
    }
}
