package com.jotty.android.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jotty.android.R
import com.jotty.android.data.local.OfflineNotesRepository
import com.jotty.android.data.preferences.JottyInstance
import com.jotty.android.data.preferences.SettingsRepository
import com.jotty.android.ui.common.InlineAlert
import com.jotty.android.ui.common.InlineAlertVariant
import com.jotty.android.ui.common.ServerUrlInputField
import com.jotty.android.ui.common.accentColor
import com.jotty.android.ui.common.mainScreenTabContentPadding
import com.jotty.android.util.ApiErrorHelper
import com.jotty.android.util.ConnectionDiagnostics
import com.jotty.android.util.CustomHttpHeaders
import com.jotty.android.util.apiKeySettingsUrlFromServerUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun SetupScreen(
    settingsRepository: SettingsRepository,
    onConfigured: () -> Unit,
    standaloneMode: Boolean = false,
    onBack: (() -> Unit)? = null,
) {
    val setupVm: SetupViewModel = viewModel { SetupViewModel() }
    val instances by settingsRepository.instances.collectAsStateWithLifecycle(initialValue = emptyList())
    val defaultInstanceId by settingsRepository.defaultInstanceId.collectAsStateWithLifecycle(initialValue = null)
    val contentPaddingMode by settingsRepository.contentPaddingMode.collectAsStateWithLifecycle(initialValue = "comfortable")
    val contentVerticalDp = if (contentPaddingMode == "compact") 8 else 16
    val showAddForm by setupVm.showAddForm.collectAsStateWithLifecycle()
    val instanceToEdit by setupVm.instanceToEdit.collectAsStateWithLifecycle()
    val instanceToDelete by setupVm.instanceToDelete.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current.applicationContext

    LaunchedEffect(instances) {
        setupVm.syncWithInstances(instances.isEmpty())
    }

    val showingInstanceList = standaloneMode && instanceToEdit == null && !showAddForm

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .then(
                    if (standaloneMode) {
                        Modifier.mainScreenTabContentPadding(
                            topComfortDp = contentVerticalDp,
                            horizontal = 24.dp,
                        )
                    } else {
                        Modifier.padding(horizontal = 24.dp, vertical = contentVerticalDp.dp)
                    },
                ),
    ) {
        if (showingInstanceList) {
            Text(
                text = stringResource(R.string.manage_instances_default_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (!standaloneMode) {
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = stringResource(R.string.connect_to_jotty),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = stringResource(R.string.choose_saved_instance),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        if (instanceToEdit != null) {
            InstanceForm(
                initialInstance = instanceToEdit,
                settingsRepository = settingsRepository,
                setAsCurrentOnConnect = !standaloneMode,
                onDone = onConfigured,
                onSaved = { setupVm.setInstanceToEdit(null) },
                onCancel = { setupVm.setInstanceToEdit(null) },
            )
        } else if (showAddForm) {
            InstanceForm(
                initialInstance = null,
                settingsRepository = settingsRepository,
                setAsCurrentOnConnect = !standaloneMode,
                onDone = onConfigured,
                onSaved =
                    if (standaloneMode) {
                        { setupVm.setShowAddForm(false) }
                    } else {
                        null
                    },
                onCancel = { if (instances.isNotEmpty()) setupVm.setShowAddForm(false) },
            )
        } else {
            if (instances.isNotEmpty()) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(instances, key = { it.id }) { instance ->
                        InstanceCard(
                            instance = instance,
                            isDefault = instance.id == defaultInstanceId,
                            onClick = {
                                scope.launch {
                                    settingsRepository.setCurrentInstanceId(instance.id)
                                    if (standaloneMode) onBack?.invoke() else onConfigured()
                                }
                            },
                            onSetDefault = {
                                scope.launch {
                                    settingsRepository.setDefaultInstanceId(instance.id)
                                }
                            },
                            onEdit = { setupVm.setInstanceToEdit(instance) },
                            onDelete = { setupVm.setInstanceToDelete(instance) },
                        )
                    }
                    item {
                        OutlinedCard(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { setupVm.setShowAddForm(true) },
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add))
                                Text(stringResource(R.string.add_new_instance), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                instanceToDelete?.let { instance ->
                    AlertDialog(
                        onDismissRequest = { setupVm.setInstanceToDelete(null) },
                        title = { Text(stringResource(R.string.remove_instance_title)) },
                        text = { Text(stringResource(R.string.remove_instance_message, instance.name)) },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        OfflineNotesRepository.clearLocalNotes(appContext, instance.id)
                                        settingsRepository.removeInstance(instance.id)
                                        setupVm.setInstanceToDelete(null)
                                    }
                                },
                            ) {
                                Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { setupVm.setInstanceToDelete(null) }) {
                                Text(stringResource(R.string.cancel))
                            }
                        },
                    )
                }
            } else {
                InstanceForm(
                    initialInstance = null,
                    settingsRepository = settingsRepository,
                    setAsCurrentOnConnect = !standaloneMode,
                    onDone = onConfigured,
                    onSaved = null,
                    onCancel = null,
                )
            }
        }
    }
}

@Composable
private fun InstanceCard(
    instance: JottyInstance,
    isDefault: Boolean,
    onClick: () -> Unit,
    onSetDefault: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            instance.accentColor()?.let { accent ->
                Box(
                    modifier =
                        Modifier
                            .size(12.dp)
                            .background(accent, CircleShape),
                )
            }
            Icon(Icons.Default.Link, contentDescription = stringResource(R.string.cd_link))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = instance.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = instance.serverUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            IconButton(
                onClick = onSetDefault,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    if (isDefault) Icons.Default.Star else Icons.Outlined.Star,
                    contentDescription =
                        if (isDefault) {
                            stringResource(
                                R.string.default_instance,
                            )
                        } else {
                            stringResource(R.string.set_as_default_instance)
                        },
                    tint = if (isDefault) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = onEdit,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit_instance_action))
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = stringResource(R.string.remove_instance),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun InstanceForm(
    initialInstance: JottyInstance?,
    settingsRepository: SettingsRepository,
    setAsCurrentOnConnect: Boolean = true,
    onDone: () -> Unit,
    onSaved: (() -> Unit)?,
    onCancel: (() -> Unit)?,
) {
    var name by remember(initialInstance) { mutableStateOf(initialInstance?.name ?: "") }
    var serverUrl by remember(initialInstance) { mutableStateOf(initialInstance?.serverUrl ?: "") }
    var apiKey by remember(initialInstance) { mutableStateOf(initialInstance?.apiKey ?: "") }
    var colorHex by remember(initialInstance) { mutableStateOf(initialInstance?.colorHex) }
    // Custom headers: immutable list of (name, value) pairs; reassigned on every edit
    var customHeaders by remember(initialInstance) {
        mutableStateOf<List<Pair<String, String>>>(
            initialInstance?.customHeaders
                ?.entries
                ?.map { it.key to it.value }
                ?: emptyList()
        )
    }
    var apiKeyVisible by remember { mutableStateOf(false) }
    var headerValuesVisible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val isEdit = initialInstance != null
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val fillUrlAndKeyMsg = stringResource(R.string.fill_url_and_key)
    val openBrowserFailedMsg = stringResource(R.string.open_jotty_browser_failed)
    val connectionFailedFmt = stringResource(R.string.connection_failed)
    val invalidHeaderFmt = stringResource(R.string.custom_header_invalid)
    var showAdvancedFields by remember(initialInstance) { mutableStateOf(initialInstance != null) }
    var testState by remember(initialInstance) { mutableStateOf<ConnectionTestState>(ConnectionTestState.Idle) }
    val busy = loading || testState == ConnectionTestState.Running

    // A previous test result is stale once the connection inputs change.
    LaunchedEffect(serverUrl, apiKey, customHeaders) {
        if (!loading && testState is ConnectionTestState.Done) testState = ConnectionTestState.Idle
    }

    /** Normalized headers, or null after surfacing a validation error. */
    fun validatedHeaders(): Map<String, String>? {
        error = null
        val headers = CustomHttpHeaders.normalize(customHeaders)
        CustomHttpHeaders.firstInvalid(headers)?.let { (badName, _) ->
            error = String.format(invalidHeaderFmt, badName)
            return null
        }
        return headers
    }

    fun openApiKeySettings() {
        val url = serverUrl.trim()
        if (url.isBlank()) {
            error = fillUrlAndKeyMsg
        } else {
            runCatching { uriHandler.openUri(apiKeySettingsUrlFromServerUrl(url)) }
                .onFailure { error = openBrowserFailedMsg }
        }
    }

    val instanceColors: List<Long?> =
        listOf(
            null,
            0xFF6200EEL,
            0xFF03DAC6L,
            0xFF018786L,
            0xFFBB86FCL,
            0xFFCF6679L,
        )

    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        if (isEdit) {
            Text(
                text = stringResource(R.string.edit_instance),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        Text(
            text = stringResource(R.string.setup_step_connection),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        ServerUrlInputField(
            value = serverUrl,
            onValueChange = {
                serverUrl = it
                error = null
            },
            isError = error == fillUrlAndKeyMsg,
            resetKey = initialInstance?.id,
        )
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedTextField(
            value = apiKey,
            onValueChange = {
                apiKey = it
                error = null
            },
            label = { Text(stringResource(R.string.api_key)) },
            placeholder = { Text(stringResource(R.string.api_key_placeholder)) },
            singleLine = true,
            visualTransformation = if (apiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                TextButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                    Text(if (apiKeyVisible) stringResource(R.string.hide) else stringResource(R.string.show))
                }
            },
            isError = error == fillUrlAndKeyMsg,
        )
        Text(
            text = stringResource(R.string.api_key_setup_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        TextButton(
            onClick = { openApiKeySettings() },
            enabled = !loading,
            contentPadding = PaddingValues(horizontal = 0.dp),
        ) {
            Text(stringResource(R.string.open_jotty_in_browser))
        }
        Spacer(modifier = Modifier.height(8.dp))
        TextButton(
            onClick = { showAdvancedFields = !showAdvancedFields },
            contentPadding = PaddingValues(horizontal = 0.dp),
        ) {
            Text(
                if (showAdvancedFields) {
                    stringResource(R.string.setup_hide_advanced)
                } else {
                    stringResource(R.string.setup_show_advanced)
                },
            )
        }
        if (showAdvancedFields) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.setup_step_optional),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    error = null
                },
                label = { Text(stringResource(R.string.name)) },
                placeholder = { Text(stringResource(R.string.name_placeholder)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.color),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                instanceColors.forEach { hex ->
                    val selected = colorHex == hex
                    Surface(
                        modifier =
                            Modifier
                                .size(if (hex == null) 36.dp else 32.dp)
                                .clip(CircleShape)
                                .then(
                                    if (hex != null) {
                                        Modifier.background(Color(((hex and 0xFFFFFFFFL).toInt() and 0xFFFFFF) or 0xFF000000.toInt()))
                                    } else {
                                        Modifier.background(MaterialTheme.colorScheme.surfaceVariant)
                                    },
                                )
                                .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier),
                        shape = CircleShape,
                        onClick = { colorHex = hex },
                    ) {
                        if (hex == null) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    stringResource(R.string.no_color),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.custom_headers_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (customHeaders.isNotEmpty()) {
                    TextButton(
                        onClick = { headerValuesVisible = !headerValuesVisible },
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) {
                        Text(
                            if (headerValuesVisible) {
                                stringResource(R.string.hide)
                            } else {
                                stringResource(R.string.show)
                            },
                        )
                    }
                }
            }
            Text(
                text = stringResource(R.string.custom_headers_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
            )
            for (index in customHeaders.indices) {
                val (headerName, headerValue) = customHeaders[index]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = headerName,
                        onValueChange = { newName ->
                            customHeaders =
                                customHeaders.toMutableList().also { list ->
                                    list[index] = newName to list[index].second
                                }
                        },
                        label = { Text(stringResource(R.string.custom_header_name)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = headerValue,
                        onValueChange = { newValue ->
                            customHeaders =
                                customHeaders.toMutableList().also { list ->
                                    list[index] = list[index].first to newValue
                                }
                        },
                        label = { Text(stringResource(R.string.custom_header_value)) },
                        singleLine = true,
                        visualTransformation =
                            if (headerValuesVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            customHeaders = customHeaders.toMutableList().also { it.removeAt(index) }
                        },
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = stringResource(R.string.custom_header_remove),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
            TextButton(
                onClick = { customHeaders = customHeaders + ("" to "") },
                contentPadding = PaddingValues(horizontal = 0.dp),
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.custom_header_add))
            }
        }

        error?.let { msg ->
            InlineAlert(
                message = msg,
                variant = InlineAlertVariant.Danger,
                modifier = Modifier.padding(top = 12.dp),
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        OutlinedButton(
            onClick = {
                val headers = validatedHeaders() ?: return@OutlinedButton
                scope.launch {
                    testState = ConnectionTestState.Running
                    testState =
                        ConnectionTestState.Done(
                            ConnectionDiagnostics.run(serverUrl.trim(), apiKey.trim(), headers),
                        )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy && serverUrl.trim().isNotBlank() && apiKey.trim().isNotBlank(),
        ) {
            Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.conn_test_button))
        }
        ConnectionTestResultCard(state = testState, onOpenApiKeySettings = { openApiKeySettings() })

        Spacer(modifier = Modifier.height(24.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (onCancel != null) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
            Button(
                onClick = {
                    val url = serverUrl.trim()
                    val key = apiKey.trim()
                    if (url.isBlank() || key.isBlank()) {
                        error = fillUrlAndKeyMsg
                        return@Button
                    }
                    val headers = validatedHeaders() ?: return@Button
                    scope.launch {
                        loading = true
                        testState = ConnectionTestState.Running
                        try {
                            val result = ConnectionDiagnostics.run(url, key, headers)
                            if (result !is ConnectionDiagnostics.Result.Success) {
                                testState = ConnectionTestState.Done(result)
                                return@launch
                            }
                            testState = ConnectionTestState.Idle

                            val instance =
                                JottyInstance(
                                    id = initialInstance?.id ?: UUID.randomUUID().toString(),
                                    name = name.ifBlank { url.replace(Regex("^https?://"), "").split("/").firstOrNull() ?: "Jotty" },
                                    serverUrl = url,
                                    apiKey = key,
                                    colorHex = colorHex,
                                    customHeaders = headers,
                                )
                            settingsRepository.addInstance(instance, setAsCurrent = setAsCurrentOnConnect)
                            if (isEdit) {
                                onSaved?.invoke()
                            } else if (setAsCurrentOnConnect) {
                                onDone()
                            } else {
                                onSaved?.invoke()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            testState = ConnectionTestState.Idle
                            error = String.format(connectionFailedFmt, ApiErrorHelper.userMessage(context, e))
                        } finally {
                            loading = false
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                enabled = !busy && serverUrl.trim().isNotBlank() && apiKey.trim().isNotBlank(),
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(Icons.Default.Check, contentDescription = stringResource(R.string.cd_success))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isEdit) stringResource(R.string.save) else stringResource(R.string.connect))
                }
            }
        }
    }
}
