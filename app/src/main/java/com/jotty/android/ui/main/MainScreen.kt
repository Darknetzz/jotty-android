package com.jotty.android.ui.main

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Note
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.jotty.android.R
import com.jotty.android.data.api.ApiClient
import com.jotty.android.data.api.checkApiKey
import com.jotty.android.data.local.NetworkConnectivityMonitor
import com.jotty.android.data.local.SyncBackupKind
import com.jotty.android.data.preferences.JottyInstance
import com.jotty.android.data.preferences.SettingsRepository
import com.jotty.android.ui.categories.ManageCategoriesScreen
import com.jotty.android.ui.checklists.OfflineChecklistsScreen
import com.jotty.android.ui.common.ApiKeyRejectedBanner
import com.jotty.android.ui.common.AuthScopedViewModels
import com.jotty.android.ui.common.CloseStaleAuthScopesEffect
import com.jotty.android.ui.common.LoadingState
import com.jotty.android.ui.common.RefreshOnResumeEffect
import com.jotty.android.ui.common.LocalReducedMotionEnabled
import com.jotty.android.ui.common.accentColor
import com.jotty.android.ui.common.navEnterTransition
import com.jotty.android.ui.common.navExitTransition
import com.jotty.android.ui.common.navPopEnterTransition
import com.jotty.android.ui.common.navPopExitTransition
import com.jotty.android.ui.common.LocalMainTabTopBarController
import com.jotty.android.ui.common.LocalOpenJottyApiKeySettings
import com.jotty.android.ui.common.MainTabTopBarActions
import com.jotty.android.ui.common.ProvideMainTabTopBarController
import com.jotty.android.ui.notes.OfflineNotesScreen
import com.jotty.android.ui.settings.AppearanceSettingsScreen
import com.jotty.android.ui.settings.BehaviorSettingsScreen
import com.jotty.android.ui.settings.DashboardOverviewScreen
import com.jotty.android.ui.settings.SettingsScreen
import com.jotty.android.ui.setup.SetupScreen
import com.jotty.android.ui.sync.ConflictMergeScreen
import com.jotty.android.ui.sync.PendingSyncDetailScreen
import com.jotty.android.ui.sync.PendingSyncScreen
import com.jotty.android.ui.theme.THEME_COLOR_SERVER
import com.jotty.android.util.apiKeySettingsUrlFromServerUrl
import com.jotty.android.util.createNoteImageLoader
import com.jotty.android.util.refreshServerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val ROUTE_MANAGE_INSTANCES = "manage_instances"
private const val ROUTE_MANAGE_CATEGORIES = "manage_categories"
private const val ROUTE_APPEARANCE = "appearance"
private const val ROUTE_DASHBOARD = "dashboard"
private const val ROUTE_BEHAVIOR = "behavior"
private const val ROUTE_PENDING_SYNC = "pending_sync"
private const val ROUTE_PENDING_SYNC_DETAIL = "pending_sync/{kind}/{id}"
private const val ROUTE_CONFLICT_MERGE = "pending_sync/conflict/{kind}/{id}"

/** Routes that only use [SettingsRepository], not a live [JottyApi] / current instance. */
private val ROUTES_WITHOUT_API =
    setOf(ROUTE_MANAGE_INSTANCES, ROUTE_APPEARANCE, ROUTE_BEHAVIOR)

sealed class MainRoute(val route: String, val titleRes: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    data object Checklists : MainRoute("checklists", R.string.nav_checklists, Icons.Default.Checklist)

    data object Notes : MainRoute("notes", R.string.nav_notes, Icons.AutoMirrored.Filled.Note)

    data object Settings : MainRoute("settings", R.string.nav_settings, Icons.Default.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    settingsRepository: SettingsRepository,
    onDisconnect: () -> Unit = {},
    deepLinkNoteId: MutableState<String?>? = null,
    sharedNoteText: MutableState<String?>? = null,
) {
    val navController = rememberNavController()
    var startDestination by rememberSaveable { mutableStateOf<String?>(null) }
    var checklistsTabReselectToken by rememberSaveable { mutableIntStateOf(0) }
    var notesTabReselectToken by rememberSaveable { mutableIntStateOf(0) }
    var deepLinkChecklistId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (startDestination == null) {
            startDestination = settingsRepository.startTab.first() ?: MainRoute.Checklists.route
        }
    }
    LaunchedEffect(deepLinkNoteId?.value) {
        val id = deepLinkNoteId?.value
        if (!id.isNullOrBlank()) {
            navController.navigate(MainRoute.Notes.route) {
                popUpTo(MainRoute.Checklists.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    LaunchedEffect(deepLinkChecklistId) {
        val id = deepLinkChecklistId
        if (!id.isNullOrBlank()) {
            navController.navigate(MainRoute.Checklists.route) {
                popUpTo(MainRoute.Checklists.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    LaunchedEffect(sharedNoteText?.value) {
        if (sharedNoteText?.value != null) {
            navController.navigate(MainRoute.Notes.route) {
                popUpTo(MainRoute.Checklists.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val instances by settingsRepository.instances.collectAsStateWithLifecycle(initialValue = emptyList())
    val currentInstance by settingsRepository.currentInstance.collectAsStateWithLifecycle(initialValue = null)
    val serverUrl by settingsRepository.serverUrl.collectAsStateWithLifecycle(initialValue = null)
    val apiKey by settingsRepository.apiKey.collectAsStateWithLifecycle(initialValue = null)
    val swipeToDeleteEnabled by settingsRepository.swipeToDeleteEnabled.collectAsStateWithLifecycle(initialValue = false)
    val bottomNavLabels by settingsRepository.bottomNavLabels.collectAsStateWithLifecycle(initialValue = "show")
    val showBottomNavLabels = bottomNavLabels != "icons_only"
    val reducedMotion = LocalReducedMotionEnabled.current
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val selectedRoute =
        when {
            currentRoute == ROUTE_MANAGE_INSTANCES ||
                currentRoute == ROUTE_MANAGE_CATEGORIES ||
                currentRoute == ROUTE_APPEARANCE ||
                currentRoute == ROUTE_DASHBOARD ||
                currentRoute == ROUTE_BEHAVIOR ||
                currentRoute == ROUTE_PENDING_SYNC ||
                currentRoute?.startsWith("pending_sync/") == true -> MainRoute.Settings.route
            else -> currentRoute
        }
    val titleRes =
        when {
            currentRoute == MainRoute.Checklists.route -> MainRoute.Checklists.titleRes
            currentRoute == MainRoute.Notes.route -> MainRoute.Notes.titleRes
            currentRoute == MainRoute.Settings.route -> MainRoute.Settings.titleRes
            currentRoute == ROUTE_MANAGE_INSTANCES -> R.string.manage_instances
            currentRoute == ROUTE_MANAGE_CATEGORIES -> R.string.manage_categories
            currentRoute == ROUTE_APPEARANCE -> R.string.appearance
            currentRoute == ROUTE_DASHBOARD -> R.string.dashboard_overview
            currentRoute == ROUTE_BEHAVIOR -> R.string.settings_category_behavior
            currentRoute == ROUTE_PENDING_SYNC || currentRoute?.startsWith("pending_sync/") == true ->
                R.string.pending_sync_manager_title
            else -> R.string.app_name
        }

    val imageLoader =
        remember(context, serverUrl, apiKey, currentInstance?.id, currentInstance?.customHeaders) {
            val url = serverUrl
            val key = apiKey
            createNoteImageLoader(
                context,
                url,
                key,
                currentInstance?.id,
                currentInstance?.customHeaders.orEmpty(),
            )
        }

    val api =
        remember(serverUrl, apiKey, currentInstance?.customHeaders, currentInstance?.id) {
            val url = serverUrl
            val key = apiKey
            if (!url.isNullOrBlank() && !key.isNullOrBlank()) {
                ApiClient.create(url, key, currentInstance?.customHeaders.orEmpty(), currentInstance?.id)
            } else {
                null
            }
        }

    // Screens whose ViewModels hold the API client get a fresh ViewModel store when this changes
    // (AuthScopedViewModels), so the old instance's or key's repositories are closed.
    val authScopeKey =
        remember(currentInstance?.id, serverUrl, apiKey, currentInstance?.customHeaders) {
            "${currentInstance?.id.orEmpty()}|${serverUrl.orEmpty()}|${apiKey.orEmpty()}|${currentInstance?.customHeaders.orEmpty()}"
        }
    CloseStaleAuthScopesEffect(authScopeKey)

    // A rejected API key (HTTP 401): warn on every screen until the server accepts a key again.
    val apiKeyRejected by NetworkConnectivityMonitor.isApiKeyRejected.collectAsStateWithLifecycle()
    val offlineModeEnabled by settingsRepository.offlineModeEnabled.collectAsStateWithLifecycle(initialValue = true)
    // New URL or key: forget the old verdict so the next request decides. Only a hash is saved,
    // so a rotation (same key) keeps the warning and the key never lands in saved state.
    val authHash = if (serverUrl == null || apiKey == null) null else "$serverUrl|$apiKey".hashCode()
    var seenAuthHash by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(authHash, currentInstance?.id) {
        val hash = authHash ?: return@LaunchedEffect
        val instanceId = currentInstance?.id ?: return@LaunchedEffect
        NetworkConnectivityMonitor.onInstanceActive(instanceId)
        if (seenAuthHash != null && seenAuthHash != hash) {
            NetworkConnectivityMonitor.reportApiKeyAccepted(instanceId)
        }
        seenAuthHash = hash
    }
    RefreshOnResumeEffect(key = api, enabled = apiKeyRejected && api != null) {
        // The key may have been fixed on the server while the app was in the background.
        api?.checkApiKey()
    }

    // Keep the cached Jotty theme fresh while the "Jotty server" theme colour is selected.
    val themeColor by settingsRepository.themeColor.collectAsStateWithLifecycle(initialValue = "default")
    LaunchedEffect(api, currentInstance?.id, themeColor) {
        val instanceId = currentInstance?.id
        if (themeColor == THEME_COLOR_SERVER && api != null && instanceId != null) {
            refreshServerTheme(api, settingsRepository, instanceId)
        }
    }

    val mainRoutes = listOf(MainRoute.Checklists, MainRoute.Notes, MainRoute.Settings)
    val showBottomBar = currentRoute in mainRoutes.map { it.route }
    fun onMainRouteClick(route: MainRoute) {
        if (selectedRoute == route.route) {
            when (route) {
                MainRoute.Checklists -> checklistsTabReselectToken++
                MainRoute.Notes -> notesTabReselectToken++
                MainRoute.Settings -> {
                    if (currentRoute != MainRoute.Settings.route) {
                        navController.popBackStack(MainRoute.Settings.route, false)
                    }
                }
            }
        } else {
            navController.navigate(route.route) {
                popUpTo(MainRoute.Checklists.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val openBrowserFailedMsg = stringResource(R.string.open_jotty_browser_failed)
    val uriHandler = LocalUriHandler.current
    val openApiKeySettings: (() -> Unit)? =
        remember(serverUrl, uriHandler, context, openBrowserFailedMsg) {
            serverUrl?.takeIf { it.isNotBlank() }?.let { url ->
                {
                    runCatching { uriHandler.openUri(apiKeySettingsUrlFromServerUrl(url)) }
                        .onFailure { Toast.makeText(context, openBrowserFailedMsg, Toast.LENGTH_SHORT).show() }
                    Unit
                }
            }
        }
    ProvideMainScreenLocals(openApiKeySettings) {
        val topBarController = LocalMainTabTopBarController.current
        val tabTopBarState = topBarController.state
        val suppressMainTopBar = topBarController.suppressMainTopBar

        Scaffold(
            topBar = {
                if (suppressMainTopBar) return@Scaffold
                TopAppBar(
                    title = { Text(stringResource(titleRes)) },
                    navigationIcon = {
                        if (
                            currentRoute == ROUTE_MANAGE_INSTANCES ||
                                currentRoute == ROUTE_MANAGE_CATEGORIES ||
                                currentRoute == ROUTE_APPEARANCE ||
                                currentRoute == ROUTE_DASHBOARD ||
                                currentRoute == ROUTE_BEHAVIOR ||
                                currentRoute == ROUTE_PENDING_SYNC ||
                                currentRoute?.startsWith("pending_sync/") == true
                        ) {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                            }
                        } else {
                            InstanceSwitcher(
                                instances = instances,
                                currentInstance = currentInstance,
                                onSelectInstance = { id ->
                                    scope.launch { settingsRepository.setCurrentInstanceId(id) }
                                },
                                onManageInstances = { navController.navigate(ROUTE_MANAGE_INSTANCES) },
                            )
                        }
                    },
                    actions = {
                        tabTopBarState?.let { MainTabTopBarActions(it) }
                    },
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            titleContentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                )
            },
            bottomBar = {
                if (showBottomBar && reducedMotion) {
                    Surface(
                        modifier = Modifier.windowInsetsPadding(NavigationBarDefaults.windowInsets),
                        tonalElevation = 3.dp,
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            mainRoutes.forEach { route ->
                                val selected = selectedRoute == route.route
                                val color =
                                    if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                TextButton(
                                    onClick = { onMainRouteClick(route) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            route.icon,
                                            contentDescription = stringResource(route.titleRes),
                                            tint = color,
                                        )
                                        if (showBottomNavLabels) {
                                            Text(
                                                text = stringResource(route.titleRes),
                                                color = color,
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (showBottomBar) {
                    NavigationBar {
                        mainRoutes.forEach { route ->
                            NavigationBarItem(
                                selected = selectedRoute == route.route,
                                onClick = { onMainRouteClick(route) },
                                icon = { Icon(route.icon, contentDescription = stringResource(route.titleRes)) },
                                label = { Text(stringResource(route.titleRes)) },
                                alwaysShowLabel = showBottomNavLabels,
                            )
                        }
                    }
                }
            },
    ) { padding ->
        val currentApi = api
        val currentStart = startDestination
        val navHostWithoutApi = currentRoute in ROUTES_WITHOUT_API
        when {
            currentStart == null -> LoadingState(Modifier.fillMaxSize(), stringResource(R.string.loading))
            currentApi == null && !navHostWithoutApi ->
                LoadingState(Modifier.fillMaxSize(), stringResource(R.string.loading))
            else ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                if (apiKeyRejected && currentRoute != ROUTE_MANAGE_INSTANCES) {
                    ApiKeyRejectedBanner(
                        savesLocally = offlineModeEnabled,
                        onEditInstance = { navController.navigate(ROUTE_MANAGE_INSTANCES) },
                        onRetry = { scope.launch { currentApi?.checkApiKey() } },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                NavHost(
                    navController = navController,
                    startDestination = currentStart,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    enterTransition = navEnterTransition(reducedMotion),
                    exitTransition = navExitTransition(reducedMotion),
                    popEnterTransition = navPopEnterTransition(reducedMotion),
                    popExitTransition = navPopExitTransition(reducedMotion),
                ) {
                    composable(MainRoute.Checklists.route) {
                        AuthScopedViewModels(authScopeKey) {
                            val instanceId = currentInstance?.id
                            val checklistsApi = currentApi
                            if (instanceId != null && checklistsApi != null) {
                                OfflineChecklistsScreen(
                                    api = checklistsApi,
                                    settingsRepository = settingsRepository,
                                    instanceId = instanceId,
                                    authFingerprint = authScopeKey,
                                    swipeToDeleteEnabled = swipeToDeleteEnabled,
                                    tabReselectToken = checklistsTabReselectToken,
                                    onOpenPendingSync = { navController.navigate(ROUTE_PENDING_SYNC) },
                                    onManageCategories = { navController.navigate(ROUTE_MANAGE_CATEGORIES) },
                                    initialChecklistId = deepLinkChecklistId,
                                    onDeepLinkConsumed = { deepLinkChecklistId = null },
                                )
                            } else {
                                LoadingState(Modifier.fillMaxSize(), stringResource(R.string.loading))
                            }
                        }
                    }
                    composable(MainRoute.Notes.route) {
                        AuthScopedViewModels(authScopeKey) {
                            val instanceId = currentInstance?.id
                            val notesApi = currentApi
                            if (instanceId != null && notesApi != null) {
                                OfflineNotesScreen(
                                    api = notesApi,
                                    settingsRepository = settingsRepository,
                                    instanceId = instanceId,
                                    authFingerprint = authScopeKey,
                                    initialNoteId = deepLinkNoteId?.value,
                                    onDeepLinkConsumed = { deepLinkNoteId?.value = null },
                                    sharedText = sharedNoteText?.value,
                                    onSharedTextConsumed = { sharedNoteText?.value = null },
                                    swipeToDeleteEnabled = swipeToDeleteEnabled,
                                    imageLoader = imageLoader,
                                    jottyServerUrl = serverUrl,
                                    apiKey = apiKey,
                                    customHeaders = currentInstance?.customHeaders.orEmpty(),
                                    tabReselectToken = notesTabReselectToken,
                                    onOpenPendingSync = { navController.navigate(ROUTE_PENDING_SYNC) },
                                    onManageCategories = { navController.navigate(ROUTE_MANAGE_CATEGORIES) },
                                    onOpenChecklist = { checklistId ->
                                        deepLinkChecklistId = checklistId
                                    },
                                )
                            } else {
                                LoadingState(Modifier.fillMaxSize(), stringResource(R.string.loading))
                            }
                        }
                    }
                    composable(MainRoute.Settings.route) {
                        SettingsScreen(
                            api = currentApi,
                            settingsRepository = settingsRepository,
                            onDisconnect = onDisconnect,
                            onManageInstances = { navController.navigate(ROUTE_MANAGE_INSTANCES) },
                            onManageCategories = { navController.navigate(ROUTE_MANAGE_CATEGORIES) },
                            onAppearance = { navController.navigate(ROUTE_APPEARANCE) },
                            onDashboard = { navController.navigate(ROUTE_DASHBOARD) },
                            onBehavior = { navController.navigate(ROUTE_BEHAVIOR) },
                        )
                    }
                    composable(ROUTE_APPEARANCE) {
                        AppearanceSettingsScreen(settingsRepository = settingsRepository)
                    }
                    composable(ROUTE_BEHAVIOR) {
                        BehaviorSettingsScreen(
                            settingsRepository = settingsRepository,
                            onOpenPendingSync = { navController.navigate(ROUTE_PENDING_SYNC) },
                        )
                    }
                    composable(ROUTE_PENDING_SYNC) {
                        AuthScopedViewModels(authScopeKey) {
                            val pendingApi = currentApi
                            val pendingInstanceId = currentInstance?.id
                            if (pendingApi != null && pendingInstanceId != null) {
                                PendingSyncScreen(
                                    api = pendingApi,
                                    instanceId = pendingInstanceId,
                                    onOpenItem = { kind, id ->
                                        navController.navigate("pending_sync/${kind.name}/$id")
                                    },
                                    onOpenConflict = { kind, id ->
                                        navController.navigate("pending_sync/conflict/${kind.name}/$id")
                                    },
                                )
                            } else {
                                LoadingState(modifier = Modifier.fillMaxSize(), message = stringResource(R.string.loading))
                            }
                        }
                    }
                    composable(
                        route = ROUTE_PENDING_SYNC_DETAIL,
                        arguments =
                            listOf(
                                navArgument("kind") { type = NavType.StringType },
                                navArgument("id") { type = NavType.StringType },
                            ),
                    ) { entry ->
                        AuthScopedViewModels(authScopeKey) {
                            val pendingApi = currentApi
                            val pendingInstanceId = currentInstance?.id
                            val kindName = entry.arguments?.getString("kind").orEmpty()
                            val itemId = entry.arguments?.getString("id").orEmpty()
                            val kind =
                                runCatching { SyncBackupKind.valueOf(kindName) }.getOrNull()
                            if (pendingApi != null && pendingInstanceId != null && kind != null && itemId.isNotBlank()) {
                                PendingSyncDetailScreen(
                                    api = pendingApi,
                                    instanceId = pendingInstanceId,
                                    kind = kind,
                                    itemId = itemId,
                                    onBack = { navController.popBackStack() },
                                )
                            } else {
                                LoadingState(modifier = Modifier.fillMaxSize(), message = stringResource(R.string.loading))
                            }
                        }
                    }
                    composable(
                        route = ROUTE_CONFLICT_MERGE,
                        arguments =
                            listOf(
                                navArgument("kind") { type = NavType.StringType },
                                navArgument("id") { type = NavType.StringType },
                            ),
                    ) { entry ->
                        AuthScopedViewModels(authScopeKey) {
                            val conflictApi = currentApi
                            val conflictInstanceId = currentInstance?.id
                            val kind =
                                runCatching { SyncBackupKind.valueOf(entry.arguments?.getString("kind").orEmpty()) }.getOrNull()
                            val copyId = entry.arguments?.getString("id").orEmpty()
                            if (conflictApi != null && conflictInstanceId != null && kind != null && copyId.isNotBlank()) {
                                ConflictMergeScreen(
                                    api = conflictApi,
                                    instanceId = conflictInstanceId,
                                    kind = kind,
                                    copyId = copyId,
                                    onBack = { navController.popBackStack() },
                                )
                            } else {
                                LoadingState(modifier = Modifier.fillMaxSize(), message = stringResource(R.string.loading))
                            }
                        }
                    }
                    composable(ROUTE_DASHBOARD) {
                        val dashboardApi = currentApi
                        if (dashboardApi != null) {
                            DashboardOverviewScreen(
                                api = dashboardApi,
                                settingsRepository = settingsRepository,
                                serverUrl = serverUrl,
                                imageLoader = imageLoader,
                            )
                        } else {
                            LoadingState(Modifier.fillMaxSize(), stringResource(R.string.loading))
                        }
                    }
                    composable(ROUTE_MANAGE_INSTANCES) {
                        SetupScreen(
                            settingsRepository = settingsRepository,
                            onConfigured = { /* no-op; we stay in manage mode */ },
                            standaloneMode = true,
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(ROUTE_MANAGE_CATEGORIES) {
                        val categoriesApi = currentApi
                        if (categoriesApi != null) {
                            ManageCategoriesScreen(api = categoriesApi)
                        } else {
                            LoadingState(modifier = Modifier.fillMaxSize(), message = stringResource(R.string.loading))
                        }
                    }
                }
                }
        }
        }
    }
}

/**
 * Header control showing the current instance's accent dot; tapping opens a menu to switch between
 * configured instances or jump to "Manage instances". Hidden when only one instance is configured.
 */
/** The top bar controller plus the "open API key settings" action for the rejected-key states. */
@Composable
private fun ProvideMainScreenLocals(
    openApiKeySettings: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalOpenJottyApiKeySettings provides openApiKeySettings) {
        ProvideMainTabTopBarController(content)
    }
}

@Composable
private fun InstanceSwitcher(
    instances: List<JottyInstance>,
    currentInstance: JottyInstance?,
    onSelectInstance: (String) -> Unit,
    onManageInstances: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val switchDescription = stringResource(R.string.switch_instance)
    Box {
        IconButton(onClick = { expanded = true }) {
            val accent = currentInstance?.accentColor()
            if (accent != null) {
                Box(
                    modifier =
                        Modifier
                            .size(16.dp)
                            .background(accent, CircleShape)
                            .semantics { contentDescription = switchDescription },
                )
            } else {
                Icon(Icons.Default.Dns, contentDescription = switchDescription)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            instances.forEach { instance ->
                DropdownMenuItem(
                    text = { Text(instance.name) },
                    onClick = {
                        expanded = false
                        if (instance.id != currentInstance?.id) onSelectInstance(instance.id)
                    },
                    leadingIcon = {
                        val accent = instance.accentColor()
                        val instanceLabel = instance.name
                        if (accent != null) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(14.dp)
                                        .background(accent, CircleShape)
                                        .semantics { contentDescription = instanceLabel },
                            )
                        } else {
                            Icon(Icons.Default.Dns, contentDescription = instanceLabel)
                        }
                    },
                    trailingIcon = {
                        if (instance.id == currentInstance?.id) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = stringResource(R.string.cd_filter_selected),
                            )
                        }
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.manage_instances)) },
                onClick = {
                    expanded = false
                    onManageInstances()
                },
                leadingIcon = {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = stringResource(R.string.manage_instances),
                    )
                },
            )
        }
    }
}
