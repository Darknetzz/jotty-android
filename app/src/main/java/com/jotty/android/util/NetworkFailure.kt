package com.jotty.android.util

import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException

private const val MAX_CAUSE_DEPTH = 8
private const val HTTP_UNAUTHORIZED = 401

/**
 * True when the request never got an answer from the server (DNS failure, timeout, refused
 * connection, TLS failure, …), as opposed to the server answering with an error.
 *
 * Retrofit's `HttpException` is not an [IOException], so 4xx/5xx responses return false.
 * Offline repositories use this to queue the change locally instead of failing the save.
 */
fun Throwable.isServerUnreachable(): Boolean {
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < MAX_CAUSE_DEPTH) {
        if (current is CancellationException) return false
        if (current is IOException) return true
        val cause = current.cause
        current = if (cause === current) null else cause
        depth++
    }
    return false
}

/**
 * True when the server answered HTTP 401: the instance's API key is missing, wrong or was
 * regenerated. Nothing can sync until the key is fixed, but the server itself is fine.
 */
fun Throwable.isApiKeyRejected(): Boolean {
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < MAX_CAUSE_DEPTH) {
        if (current is CancellationException) return false
        if (current is HttpException) return current.code() == HTTP_UNAUTHORIZED
        val cause = current.cause
        current = if (cause === current) null else cause
        depth++
    }
    return false
}

/**
 * True when a write should stay on the device and sync later instead of failing: the server
 * gave no answer, or it rejected the API key.
 */
fun Throwable.shouldKeepLocally(): Boolean = isServerUnreachable() || isApiKeyRejected()
