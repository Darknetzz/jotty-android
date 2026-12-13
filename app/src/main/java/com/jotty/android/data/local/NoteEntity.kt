package com.jotty.android.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.jotty.android.data.api.Note
import com.jotty.android.data.encryption.NoteEncryption

/**
 * Room entity for storing notes locally.
 * Used for offline support and caching.
 */
@Entity(
    tableName = "notes",
    indices = [Index(value = ["instanceId"])],
)
data class NoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val content: String,
    val createdAt: String,
    val updatedAt: String,
    val encrypted: Boolean?,
    val isDirty: Boolean = false,
    val isDeleted: Boolean = false,
    val instanceId: String,
    // True for notes created offline that have never been pushed to the server.
    // Used instead of the fragile createdAt == updatedAt heuristic to decide
    // whether syncNote() should call createNote or updateNote.
    @ColumnInfo(defaultValue = "0")
    val isLocalOnly: Boolean = false,
    // Category the note had at the last successful server sync, captured before a local
    // category change so syncNote() can send it as originalCategory (the server uses it to
    // move the note between category folders). Null when the category was never changed locally.
    @ColumnInfo(defaultValue = "NULL")
    val originalCategory: String? = null,
    /** Server-shaped JSON ([NoteSyncPayload]) captured when the note first became dirty. */
    @ColumnInfo(defaultValue = "NULL")
    val syncBaselineJson: String? = null,
    /** Epoch ms when local edits first made this row dirty (null when clean). */
    @ColumnInfo(defaultValue = "NULL")
    val dirtySinceEpochMs: Long? = null,
    /**
     * A "(Local copy)" kept after a sync conflict. Never pushed and kept across syncs until it is
     * resolved in the merge screen (keep server, keep mine, keep both).
     */
    @ColumnInfo(defaultValue = "0")
    val isConflictCopy: Boolean = false,
    /** Id of the row this conflict copy was split from; null when unknown (copies made before v9). */
    @ColumnInfo(defaultValue = "NULL")
    val conflictOfId: String? = null,
    /** Tags from the server, one per line (see [Note.tags]); empty when there are none. */
    @ColumnInfo(defaultValue = "")
    val tags: String = "",
)

/**
 * Convert API Note to local NoteEntity
 */
fun Note.toEntity(
    instanceId: String,
    isDirty: Boolean = false,
    syncBaselineJson: String? = null,
    dirtySinceEpochMs: Long? = null,
    /** Stored tags to keep when the server response carries none (create / update responses). */
    fallbackTags: String = "",
): NoteEntity {
    val encryptedFlag =
        when {
            encrypted == true -> true
            NoteEncryption.isEncrypted(content) -> true
            else -> encrypted
        }
    return NoteEntity(
        id = id,
        title = title,
        category = category,
        content = content,
        createdAt = createdAt,
        updatedAt = updatedAt,
        encrypted = encryptedFlag,
        isDirty = isDirty,
        isDeleted = false,
        instanceId = instanceId,
        syncBaselineJson = syncBaselineJson,
        dirtySinceEpochMs = dirtySinceEpochMs,
        tags = tags?.joinToString(NOTE_TAGS_SEPARATOR) ?: fallbackTags,
    )
}

private const val NOTE_TAGS_SEPARATOR = "\n"

/**
 * Convert local NoteEntity to API Note
 */
fun NoteEntity.toNote(): Note {
    return Note(
        id = id,
        title = title,
        category = category,
        content = content,
        createdAt = createdAt,
        updatedAt = updatedAt,
        encrypted = encrypted,
        tags = tags.split(NOTE_TAGS_SEPARATOR).filter { it.isNotBlank() }.takeIf { it.isNotEmpty() },
    )
}
