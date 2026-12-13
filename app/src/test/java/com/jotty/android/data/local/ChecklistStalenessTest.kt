package com.jotty.android.data.local

import com.google.gson.Gson
import com.jotty.android.data.api.Checklist
import com.jotty.android.data.api.ChecklistItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecklistStalenessTest {
    private val t0 = "2026-11-29T10:00:00.000Z"
    private val t1 = "2026-11-29T10:05:00.000Z"

    private fun items(vararg texts: String) = texts.mapIndexed { index, text -> ChecklistItem(index = index, text = text) }

    private fun server(
        updatedAt: String = t0,
        title: String = "Groceries",
        category: String = "Home",
        items: List<ChecklistItem> = items("Milk"),
    ) = Checklist(
        id = "list-1",
        title = title,
        category = category,
        type = "simple",
        items = items,
        createdAt = "c",
        updatedAt = updatedAt,
    )

    private fun cached(
        updatedAt: String = t0,
        items: List<ChecklistItem> = items("Milk"),
    ) = server(updatedAt = updatedAt, items = items).toEntity("i")

    @Test
    fun timestamp_newerOnlyWhenServerIsLater() {
        assertTrue(isServerTimestampNewer(server = t1, cached = t0))
        assertFalse(isServerTimestampNewer(server = t0, cached = t1))
        assertFalse(isServerTimestampNewer(server = t0, cached = t0))
    }

    @Test
    fun timestamp_comparesInstantsNotText() {
        // Same instant, different notation.
        assertFalse(isServerTimestampNewer(server = "2026-11-29T10:00:00Z", cached = t0))
        assertTrue(isServerTimestampNewer(server = "2026-11-29T10:00:00.001Z", cached = "2026-11-29T10:00:00Z"))
    }

    @Test
    fun timestamp_unparsableAndDifferentCountsAsNewer() {
        assertTrue(isServerTimestampNewer(server = "later", cached = "earlier"))
        assertTrue(isServerTimestampNewer(server = t1, cached = ""))
        assertFalse(isServerTimestampNewer(server = "same", cached = "same"))
    }

    @Test
    fun cache_missingRowIsStale() {
        assertTrue(isChecklistCacheStale(null, server()))
    }

    @Test
    fun cache_sameSnapshotIsFresh() {
        assertFalse(isChecklistCacheStale(cached(), server()))
    }

    @Test
    fun cache_staleWhenServerUpdatedAtIsNewer() {
        assertTrue(isChecklistCacheStale(cached(updatedAt = t0), server(updatedAt = t1)))
    }

    @Test
    fun cache_staleWhenItemAddedOrEditedOnServer() {
        assertTrue(isChecklistCacheStale(cached(), server(items = items("Milk", "Bread"))))
        assertTrue(isChecklistCacheStale(cached(), server(items = items("Oat milk"))))
        assertTrue(isChecklistCacheStale(cached(), server(items = listOf(ChecklistItem(index = 0, text = "Milk", completed = true)))))
    }

    @Test
    fun cache_staleWhenContentDiffersAlthoughCachedTimestampIsAhead() {
        // A row the app stamped with the device clock after mirroring a change.
        assertTrue(isChecklistCacheStale(cached(updatedAt = t1), server(updatedAt = t0, items = items("Milk", "Bread"))))
        assertFalse(isChecklistCacheStale(cached(updatedAt = t1), server(updatedAt = t0)))
    }

    @Test
    fun cache_staleWhenTitleOrCategoryChanged() {
        assertTrue(isChecklistCacheStale(cached(), server(title = "Shopping")))
        assertTrue(isChecklistCacheStale(cached(), server(category = "Work")))
    }

    @Test
    fun cache_rowsWithUnsentChangesAreNeverStale() {
        val newer = server(updatedAt = t1, items = items("Oat milk", "Bread"))
        val queued = Gson().toJson(listOf(PendingItemOp(type = "CHECK", path = "0")))

        assertFalse(isChecklistCacheStale(cached().copy(isDirty = true), newer))
        assertFalse(isChecklistCacheStale(cached().copy(pendingOpsJson = queued), newer))
        assertFalse(isChecklistCacheStale(cached().copy(isDeleted = true, isDirty = true), newer))
        assertFalse(isChecklistCacheStale(cached().copy(isLocalOnly = true), newer))
        assertFalse(isChecklistCacheStale(cached().copy(isConflictCopy = true), newer))
    }

    @Test
    fun snapshot_onlineListIsStaleWhenServerChanged() {
        assertFalse(isChecklistSnapshotStale(server(), server()))
        assertTrue(isChecklistSnapshotStale(server(), server(updatedAt = t1)))
        assertTrue(isChecklistSnapshotStale(server(), server(items = items("Milk", "Bread"))))
    }
}
