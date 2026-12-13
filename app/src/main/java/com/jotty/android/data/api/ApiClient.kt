package com.jotty.android.data.api

import com.jotty.android.BuildConfig
import com.jotty.android.data.local.NetworkConnectivityMonitor
import com.jotty.android.util.CustomHttpHeaders
import com.jotty.android.util.isApiKeyRejected
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit

object ApiClient {
    private const val HEADER_API_KEY = "x-api-key"
    private const val HTTP_UNAUTHORIZED = 401
    private const val HEALTH_PATH = "api/health"

    fun create(
        baseUrl: String,
        apiKey: String,
        customHeaders: Map<String, String> = emptyMap(),
        /**
         * Instance these requests belong to. When set, a 401 marks its API key as rejected in
         * [NetworkConnectivityMonitor] and a successful authenticated call clears that again.
         */
        instanceId: String? = null,
    ): JottyApi {
        val normalizedBase = normalizeBaseUrl(baseUrl)
        val headers = CustomHttpHeaders.normalize(customHeaders)
        // Identifies this client to NetworkConnectivityMonitor: only the newest one per instance
        // may report whether the key is accepted.
        val authClient = Any()
        if (instanceId != null) NetworkConnectivityMonitor.registerAuthClient(instanceId, authClient)

        val client =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val builder =
                        chain.request().newBuilder()
                            .addHeader(HEADER_API_KEY, apiKey)
                    CustomHttpHeaders.applyTo(builder, headers)
                    val response = chain.proceed(builder.build())
                    if (instanceId != null) reportApiKeyResult(instanceId, response, authClient)
                    response
                }
                .apply {
                    if (BuildConfig.DEBUG) {
                        addInterceptor(
                            HttpLoggingInterceptor().apply {
                                level = HttpLoggingInterceptor.Level.HEADERS
                                redactHeader(HEADER_API_KEY)
                                CustomHttpHeaders.redactIn(this, headers)
                            },
                        )
                    }
                }
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()

        return Retrofit.Builder()
            .baseUrl("$normalizedBase/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(JottyApi::class.java)
            .withIdentityEquality()
    }

    /**
     * Retrofit's service proxy forwards `equals` to its invocation handler, so a client is not
     * equal to itself. Compose compares `LaunchedEffect` / `remember` keys with `equals`, which
     * made every `LaunchedEffect(api)` restart on each recomposition (an endless reload in
     * Manage categories). This wrapper gives the client identity equality and forwards the rest.
     */
    private fun JottyApi.withIdentityEquality(): JottyApi {
        val delegate = this
        return Proxy.newProxyInstance(
            JottyApi::class.java.classLoader,
            arrayOf(JottyApi::class.java),
        ) { proxy, method, args ->
            when {
                method.declaringClass != Any::class.java ->
                    try {
                        method.invoke(delegate, *(args ?: emptyArray()))
                    } catch (e: InvocationTargetException) {
                        throw e.targetException
                    }
                method.name == "equals" -> proxy === args?.firstOrNull()
                method.name == "hashCode" -> System.identityHashCode(proxy)
                else -> "JottyApi@" + Integer.toHexString(System.identityHashCode(proxy))
            }
        } as JottyApi
    }

    /** Visible for testing. `api/health` needs no key, so its success says nothing about it. */
    internal fun reportApiKeyResult(
        instanceId: String,
        response: Response,
        client: Any? = null,
    ) {
        when {
            response.code == HTTP_UNAUTHORIZED -> NetworkConnectivityMonitor.reportApiKeyRejected(instanceId, client)
            response.isSuccessful && !response.request.url.encodedPath.endsWith(HEALTH_PATH) ->
                NetworkConnectivityMonitor.reportApiKeyAccepted(instanceId, client)
        }
    }

    /**
     * Normalizes base URL for API: trims trailing slash, adds https if no scheme.
     * Visible for testing.
     */
    internal fun normalizeBaseUrl(baseUrl: String): String =
        baseUrl.trimEnd('/').let {
            if (!it.startsWith("http")) "https://$it" else it
        }
}

/**
 * Asks the server whether it accepts this client's API key, with a cheap authenticated call.
 * True when accepted, false on HTTP 401, null when it could not be told (server unreachable or
 * another error). A client created with an instance id also records the answer in
 * [NetworkConnectivityMonitor].
 */
suspend fun JottyApi.checkApiKey(): Boolean? =
    try {
        getSummary()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (e.isApiKeyRejected()) false else null
    }
