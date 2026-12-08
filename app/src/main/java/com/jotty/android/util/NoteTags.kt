package com.jotty.android.util

import com.jotty.android.data.api.Note

/** A tag and how many of the given notes carry it. */
data class TagCount(
    val tag: String,
    val count: Int,
)

/** The note's tags without blanks or duplicates (case-insensitive), in server order. */
fun Note.tagList(): List<String> =
    tags
        .orEmpty()
        .map { it.trim().removePrefix("#") }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }

/** Every tag on [notes] with its note count, sorted by name. */
fun tagCounts(notes: List<Note>): List<TagCount> =
    notes
        .flatMap { it.tagList() }
        .groupBy { it.lowercase() }
        .map { (_, same) -> TagCount(tag = same.first(), count = same.size) }
        .sortedBy { it.tag.lowercase() }

/**
 * Notes carrying [tag] or a tag nested under it (`home` also matches `home/garden`), like the
 * server's `notes?tag=`. A null or blank [tag] keeps every note.
 */
fun filterNotesForTag(
    notes: List<Note>,
    tag: String?,
): List<Note> {
    val wanted = tag?.trim()?.removePrefix("#")?.lowercase().takeIf { !it.isNullOrEmpty() } ?: return notes
    return notes.filter { note ->
        note.tagList().any {
            val candidate = it.lowercase()
            candidate == wanted || candidate.startsWith("$wanted/")
        }
    }
}
