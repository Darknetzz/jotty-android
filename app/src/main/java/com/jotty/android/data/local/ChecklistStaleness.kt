package com.jotty.android.data.local

import com.google.gson.Gson
import com.jotty.android.data.api.Checklist
import com.jotty.android.data.api.normalizedForLocal
import java.time.Instant

/*
 * Stale-cache detection for checklists: decides whether a copy held by the app (a Room row, or the
 * list an online-only screen loaded earlier) must be replaced by what the server has now.
 * See docs/OFFLINE_SYNC.md ("Revalidation").
 */

private val gson = Gson()

/** How often an open checklist is checked against the server while it is on screen. */
const val CHECKLIST_REVALIDATE_INTERVAL_MS = 30_000L

/**
 * True when [server] is later than [cached]. Timestamps the app cannot parse are compared as text:
 * any difference then counts as newer, since refetching is cheaper than showing stale data.
 */
internal fun isServerTimestampNewer(
    server: String,
    cached: String,
): Boolean {
    if (server == cached) return false
    val serverInstant = runCatching { Instant.parse(server) }.getOrNull()
    val cachedInstant = runCatching { Instant.parse(cached) }.getOrNull()
    return if (serverInstant != null && cachedInstant != null) serverInstant.isAfter(cachedInstant) else true
}

/**
 * True when [cached] no longer matches [server]: the server's `updatedAt` is newer, or the title,
 * category, type or items differ. The content check also catches a cached `updatedAt` that is ahead
 * of the server's (a row the app stamped with the device clock).
 */
internal fun isChecklistSnapshotStale(
    cached: Checklist,
    server: Checklist,
): Boolean =
    isServerTimestampNewer(server.updatedAt, cached.updatedAt) ||
        cached.title != server.title ||
        cached.category != server.category ||
        cached.type != server.type ||
        gson.toJson(cached.items.normalizedForLocal()) != gson.toJson(server.items.normalizedForLocal())

/** Changes that have not reached the server yet; such a row is never replaced by a server snapshot. */
internal fun ChecklistEntity.hasUnsentChanges(): Boolean = isDirty || isDeleted || isLocalOnly || pendingOps().isNotEmpty()

/**
 * Whether the Room row [cached] must be replaced by [server]. A missing row is stale (new on the
 * server). Rows with unsent changes and conflict copies are never stale: the sync push and the
 * conflict screen own those.
 */
internal fun isChecklistCacheStale(
    cached: ChecklistEntity?,
    server: Checklist,
): Boolean {
    if (cached == null) return true
    if (cached.isConflictCopy || cached.hasUnsentChanges()) return false
    return isChecklistSnapshotStale(cached.toChecklist(), server)
}
