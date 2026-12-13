package com.jotty.android.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import coil.request.ImageRequest
import com.jotty.android.R
import com.jotty.android.data.api.JottyApi
import com.jotty.android.data.api.JottyUser
import com.jotty.android.data.api.SummaryData
import com.jotty.android.data.preferences.SettingsRepository
import com.jotty.android.ui.common.EmptyState
import com.jotty.android.ui.common.LoadingState
import com.jotty.android.ui.common.mainScreenTabContentPadding
import com.jotty.android.util.ListDateFormat
import com.jotty.android.util.formatNoteListDate
import com.jotty.android.util.resolveNoteImageUrl
import com.jotty.android.ui.common.ErrorState
import com.jotty.android.util.ApiErrorHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun DashboardOverviewScreen(
    api: JottyApi?,
    settingsRepository: SettingsRepository,
    serverUrl: String? = null,
    imageLoader: ImageLoader? = null,
) {
    val scope = rememberCoroutineScope()
    val contentPaddingMode by settingsRepository.contentPaddingMode.collectAsStateWithLifecycle(initialValue = "comfortable")
    val contentVerticalDp = if (contentPaddingMode == "compact") 8 else 16
    var summary by remember { mutableStateOf<SummaryData?>(null) }
    var user by remember { mutableStateOf<JottyUser?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var initialLoadDone by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    fun refreshDashboard(showRefreshingIndicator: Boolean) {
        scope.launch {
            if (showRefreshingIndicator) isRefreshing = true
            try {
                var error: Exception? = null
                summary =
                    try {
                        api?.getSummary()?.summary
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e
                        null
                    }
                user =
                    try {
                        api?.getCurrentUser()?.user
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Optional (older servers); the summary's error is the one worth showing.
                        null
                    }
                loadError = error?.let { ApiErrorHelper.userMessage(context, it) }
            } finally {
                initialLoadDone = true
                if (showRefreshingIndicator) isRefreshing = false
            }
        }
    }

    LaunchedEffect(api) {
        refreshDashboard(showRefreshingIndicator = false)
    }

    val hasContent = dashboardHasVisibleContent(summary) || user?.username != null
    val pullRefreshState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { refreshDashboard(showRefreshingIndicator = true) },
        state = pullRefreshState,
    ) {
        when {
            !initialLoadDone && !hasContent ->
                LoadingState(Modifier.fillMaxSize(), stringResource(R.string.loading))
            initialLoadDone && !hasContent && loadError != null ->
                ErrorState(
                    message = loadError.orEmpty(),
                    onRetry = { refreshDashboard(showRefreshingIndicator = true) },
                    modifier = Modifier.fillMaxSize(),
                )
            initialLoadDone && !hasContent ->
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                ) {
                    EmptyState(
                        icon = Icons.Default.Dashboard,
                        title = stringResource(R.string.dashboard_overview_empty_title),
                        subtitle = stringResource(R.string.dashboard_overview_empty_subtitle),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            else ->
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .mainScreenTabContentPadding(topComfortDp = contentVerticalDp)
                            .verticalScroll(rememberScrollState()),
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    user?.takeIf { it.username != null }?.let {
                        AccountCard(user = it, serverUrl = serverUrl, imageLoader = imageLoader)
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    summary?.let { DashboardSummaryCard(it, showUsername = user?.username == null) }
                    Spacer(modifier = Modifier.height(32.dp))
                }
        }
    }
}

private fun dashboardHasVisibleContent(summary: SummaryData?): Boolean {
    summary ?: return false
    val notesTotal = summary.notes?.total ?: 0
    val listsTotal = summary.checklists?.total ?: 0
    return notesTotal > 0 || listsTotal > 0 || summary.items != null || summary.tasks != null || summary.username != null
}

@Composable
private fun DashboardSummaryCard(
    summary: SummaryData,
    showUsername: Boolean,
) {
    val notesTotal = summary.notes?.total ?: 0
    val listsTotal = summary.checklists?.total ?: 0
    val items = summary.items
    val tasks = summary.tasks
    val hasAny =
        notesTotal > 0 || listsTotal > 0 || items != null || tasks != null

    if (!hasAny) return

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SectionTitleRow(
                text = stringResource(R.string.dashboard_personal_section_title),
                icon = Icons.Default.Person,
            )
            summary.username?.takeIf { showUsername }?.let { u ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(R.string.user_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(u, style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            }
            DashboardStatGrid(
                chips =
                    buildList {
                        if (notesTotal > 0 || summary.notes != null) add(stringResource(R.string.stat_notes) to notesTotal)
                        if (listsTotal > 0 || summary.checklists != null) add(stringResource(R.string.stat_checklists) to listsTotal)
                    },
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
            )

            items?.let { i ->
                DashboardBreakdown(
                    title = stringResource(R.string.dashboard_items_title),
                    icon = Icons.Default.Checklist,
                    completionRate = i.completionRate,
                    chips =
                        buildList {
                            i.total?.let { add(stringResource(R.string.stat_total) to it) }
                            i.completed?.let { add(stringResource(R.string.stat_completed) to it) }
                            i.pending?.let { add(stringResource(R.string.stat_pending) to it) }
                        },
                )
            }

            tasks?.let { t ->
                DashboardBreakdown(
                    title = stringResource(R.string.dashboard_tasks_title),
                    icon = Icons.Default.TaskAlt,
                    completionRate = t.completionRate,
                    chips =
                        buildList {
                            t.total?.let { add(stringResource(R.string.stat_total) to it) }
                            t.completed?.let { add(stringResource(R.string.stat_completed) to it) }
                            t.inProgress?.let { add(stringResource(R.string.stat_in_progress) to it) }
                            t.todo?.let { add(stringResource(R.string.stat_todo) to it) }
                        },
                )
            }
        }
    }
}

/** Who the API key belongs to: avatar, username, role, encryption method and last login. */
@Composable
private fun AccountCard(
    user: JottyUser,
    serverUrl: String?,
    imageLoader: ImageLoader?,
) {
    val context = LocalContext.current
    val username = user.username.orEmpty()
    val avatar = rememberAvatar(user.avatarUrl, serverUrl, imageLoader)
    val role =
        stringResource(
            when {
                user.isSuperAdmin == true -> R.string.account_role_owner
                user.isAdmin == true -> R.string.account_role_admin
                else -> R.string.account_role_user
            },
        )
    val encryptionMethod =
        when (user.encryptionSettings?.method?.lowercase()) {
            "xchacha" -> "XChaCha20-Poly1305"
            "pgp" -> "PGP"
            else -> null
        }
    val lastLogin =
        user.lastLogin
            ?.takeIf { it.isNotBlank() }
            ?.let { formatNoteListDate(context, it, ListDateFormat.RELATIVE) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitleRow(
                text = stringResource(R.string.dashboard_account_section_title),
                icon = Icons.Default.AccountCircle,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (avatar != null) {
                        Image(
                            bitmap = avatar,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            username.take(2).uppercase(),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Column {
                    Text(
                        username,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        role,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (encryptionMethod != null || lastLogin != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            }
            encryptionMethod?.let { AccountDetailRow(stringResource(R.string.account_encryption_label), it) }
            lastLogin?.let { AccountDetailRow(stringResource(R.string.account_last_login_label), it) }
        }
    }
}

@Composable
private fun AccountDetailRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Loads the avatar through the instance's image loader (API key and custom headers); null until loaded or on failure. */
@Composable
private fun rememberAvatar(
    avatarUrl: String?,
    serverUrl: String?,
    imageLoader: ImageLoader?,
): ImageBitmap? {
    val context = LocalContext.current
    val avatar by produceState<ImageBitmap?>(initialValue = null, avatarUrl, serverUrl, imageLoader) {
        value =
            if (avatarUrl.isNullOrBlank() || imageLoader == null) {
                null
            } else {
                val request =
                    ImageRequest.Builder(context)
                        .data(resolveNoteImageUrl(avatarUrl, serverUrl))
                        .size(AVATAR_SIZE_PX)
                        .allowHardware(false)
                        .build()
                imageLoader.execute(request).drawable?.toBitmap()?.asImageBitmap()
            }
    }
    return avatar
}

private const val AVATAR_SIZE_PX = 176

@Composable
private fun DashboardBreakdown(
    title: String,
    icon: ImageVector,
    completionRate: Int?,
    chips: List<Pair<String, Int>>,
) {
    if (chips.isEmpty() && completionRate == null) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionTitleRow(
                text = title,
                icon = icon,
                textStyle = MaterialTheme.typography.labelLarge,
                textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DashboardStatGrid(
                chips = chips,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            )
            completionRate?.let { rate ->
                LinearProgressIndicator(
                    progress = { (rate.coerceIn(0, 100)) / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                Text(
                    stringResource(R.string.dashboard_completion_format, rate),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SectionTitleRow(
    text: String,
    icon: ImageVector,
    textStyle: TextStyle = MaterialTheme.typography.titleSmall,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    iconTint: Color = MaterialTheme.colorScheme.primary,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(18.dp),
        )
        Text(text = text, style = textStyle, color = textColor)
    }
}

@Composable
private fun DashboardStatGrid(
    chips: List<Pair<String, Int>>,
    containerColor: Color,
    contentColor: Color,
) {
    if (chips.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.chunked(2).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { (label, value) ->
                    StatChip(
                        label = label,
                        value = value,
                        modifier = Modifier.weight(1f),
                        containerColor = containerColor,
                        contentColor = contentColor,
                    )
                }
                repeat(2 - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun StatChip(
    label: String,
    value: Int,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Transparent,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Text("$value", style = MaterialTheme.typography.titleMedium, color = contentColor)
            Text(label, style = MaterialTheme.typography.labelSmall, color = contentColor.copy(alpha = 0.9f))
        }
    }
}
