package com.jotty.android.data.api

import com.jotty.android.data.local.NetworkConnectivityMonitor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The API client's interceptor records whether the server accepts the instance's API key. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApiClientAuthReportTest {
    @Before
    fun setUp() {
        NetworkConnectivityMonitor.setOnlineForTests(true)
    }

    @After
    fun tearDown() {
        NetworkConnectivityMonitor.resetForTests()
    }

    private fun response(
        path: String,
        code: Int,
    ) = Response.Builder()
        .request(Request.Builder().url("https://jotty.example/$path").build())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("")
        .build()

    @Test
    fun unauthorized_marksKeyRejected_untilAnAuthenticatedCallSucceeds() {
        ApiClient.reportApiKeyResult("instance-1", response("api/notes", 401))
        assertTrue(NetworkConnectivityMonitor.isApiKeyRejected.value)
        assertFalse(NetworkConnectivityMonitor.isOnline.value)

        ApiClient.reportApiKeyResult("instance-1", response("api/summary", 200))
        assertFalse(NetworkConnectivityMonitor.isApiKeyRejected.value)
        assertTrue(NetworkConnectivityMonitor.isOnline.value)
    }

    @Test
    fun health_needsNoKey_soItsSuccessDoesNotClearTheRejection() {
        ApiClient.reportApiKeyResult("instance-1", response("api/health", 200))
        assertFalse(NetworkConnectivityMonitor.isApiKeyRejected.value)

        ApiClient.reportApiKeyResult("instance-1", response("api/notes", 401))
        ApiClient.reportApiKeyResult("instance-1", response("api/health", 200))
        assertTrue(NetworkConnectivityMonitor.isApiKeyRejected.value)
    }

    @Test
    fun otherErrors_leaveTheKeyStateAlone() {
        ApiClient.reportApiKeyResult("instance-1", response("api/notes", 500))
        assertFalse(NetworkConnectivityMonitor.isApiKeyRejected.value)

        ApiClient.reportApiKeyResult("instance-1", response("api/notes", 401))
        ApiClient.reportApiKeyResult("instance-1", response("api/notes", 403))
        assertTrue(NetworkConnectivityMonitor.isApiKeyRejected.value)
    }

    @Test
    fun staleClient_afterKeyChange_cannotFlipTheVerdict() {
        val oldClient = Any()
        val newClient = Any()
        NetworkConnectivityMonitor.registerAuthClient("instance-1", oldClient)
        ApiClient.reportApiKeyResult("instance-1", response("api/notes", 401), oldClient)
        assertTrue(NetworkConnectivityMonitor.isApiKeyRejected.value)

        NetworkConnectivityMonitor.registerAuthClient("instance-1", newClient)
        ApiClient.reportApiKeyResult("instance-1", response("api/summary", 200), newClient)
        assertFalse(NetworkConnectivityMonitor.isApiKeyRejected.value)

        // A repository still holding the old key keeps getting 401: that must not count.
        ApiClient.reportApiKeyResult("instance-1", response("api/notes", 401), oldClient)
        assertFalse(NetworkConnectivityMonitor.isApiKeyRejected.value)
        assertTrue(NetworkConnectivityMonitor.isOnline.value)
    }
}
