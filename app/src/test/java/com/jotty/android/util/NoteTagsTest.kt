package com.jotty.android.util

import com.jotty.android.data.api.Note
import com.jotty.android.data.local.toEntity
import com.jotty.android.data.local.toNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteTagsTest {
    private fun note(
        id: String,
        vararg tags: String,
    ) = Note(id = id, title = id, createdAt = "2026-01-01T00:00:00Z", updatedAt = "2026-01-01T00:00:00Z", tags = tags.toList())

    @Test
    fun tagList_dropsBlanksHashesAndDuplicates() {
        assertEquals(listOf("work", "home/garden"), note("a", "#work", " ", "Work", "home/garden").tagList())
        assertEquals(emptyList<String>(), note("b").copy(tags = null).tagList())
    }

    @Test
    fun tagCounts_countsNotesPerTagSortedByName() {
        val notes = listOf(note("a", "work", "home"), note("b", "Work"), note("c"))
        assertEquals(listOf(TagCount("home", 1), TagCount("work", 2)), tagCounts(notes))
    }

    @Test
    fun filterNotesForTag_matchesTagAndNestedTags() {
        val notes = listOf(note("a", "home"), note("b", "home/garden"), note("c", "homework"), note("d"))
        assertEquals(listOf("a", "b"), filterNotesForTag(notes, "Home").map { it.id })
        assertEquals(listOf("b"), filterNotesForTag(notes, "#home/garden").map { it.id })
        assertEquals(notes, filterNotesForTag(notes, null))
        assertEquals(notes, filterNotesForTag(notes, " "))
    }

    @Test
    fun entityRoundTrip_keepsTags() {
        assertEquals(listOf("work", "home/garden"), note("a", "work", "home/garden").toEntity("i1").toNote().tags)
        assertNull(note("b").toEntity("i1").toNote().tags)
    }
}
