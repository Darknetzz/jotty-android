package com.jotty.android.util

import com.jotty.android.data.api.JottyApi
import com.jotty.android.data.preferences.SettingsRepository
import retrofit2.HttpException
import kotlin.coroutines.cancellation.CancellationException

enum class ServerThemeRefresh {
    /** The theme was fetched and cached. */
    UPDATED,

    /** The server has no theme endpoint (older than Jotty 1.29); any cached theme was dropped. */
    UNSUPPORTED,

    /** No usable answer (offline, server error); a cached theme is kept. */
    FAILED,
}

/**
 * Fetches the API key owner's theme (`GET api/theme`, Jotty 1.29+) and caches it for
 * [instanceId], so the "Jotty server" theme colour also works offline and at startup.
 */
suspend fun refreshServerTheme(
    api: JottyApi,
    settingsRepository: SettingsRepository,
    instanceId: String,
): ServerThemeRefresh =
    try {
        val theme = api.getTheme().data
        if (theme?.variables.isNullOrEmpty()) {
            ServerThemeRefresh.FAILED
        } else {
            settingsRepository.setServerTheme(instanceId, theme)
            ServerThemeRefresh.UPDATED
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        if (e.code() == 404 || e.code() == 405) {
            settingsRepository.setServerTheme(instanceId, null)
            ServerThemeRefresh.UNSUPPORTED
        } else {
            ServerThemeRefresh.FAILED
        }
    } catch (e: Exception) {
        AppLog.d("theme", "Server theme refresh failed: ${e.javaClass.simpleName}")
        ServerThemeRefresh.FAILED
    }
