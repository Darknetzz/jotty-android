package com.jotty.android.data.api

import java.time.Instant

/** Category value used by the API for uncategorized items; use when comparing or sending category. */
const val API_CATEGORY_UNCATEGORIZED = "Uncategorized"

// ─── Common ─────────────────────────────────────────────────────────────────

data class HealthResponse(
    val status: String,
    val version: String?,
    val timestamp: String,
)

data class SuccessResponse(val success: Boolean = true)

data class ApiResponse<T>(val success: Boolean, val data: T)

// ─── Checklists ─────────────────────────────────────────────────────────────

data class ChecklistsResponse(val checklists: List<Checklist>)

data class Checklist(
    val id: String,
    val title: String,
    val category: String = API_CATEGORY_UNCATEGORIZED,
    val type: String = "regular",
    val items: List<ChecklistItem> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
)

/** Kanban item priority values from the Jotty REST API. */
object KanbanPriority {
    const val CRITICAL = "critical"
    const val HIGH = "high"
    const val MEDIUM = "medium"
    const val LOW = "low"
    const val NONE = "none"

    val ALL = listOf(CRITICAL, HIGH, MEDIUM, LOW, NONE)
}

data class ItemStatusChange(
    val status: String? = null,
    val timestamp: String? = null,
    val user: String? = null,
)

data class ChecklistItem(
    val id: String? = null,
    val index: Int,
    val text: String,
    val completed: Boolean = false,
    val status: String? = null,
    val time: Any? = null,
    /** Item body; may be absent on GET until upstream REST returns it. */
    val description: String? = null,
    val priority: String? = null,
    val score: Double? = null,
    val startDate: String? = null,
    val targetDate: String? = null,
    val estimatedTime: Double? = null,
    val createdBy: String? = null,
    val createdAt: String? = null,
    val lastModifiedBy: String? = null,
    val lastModifiedAt: String? = null,
    val history: List<ItemStatusChange>? = null,
    /** Repeat rule (Jotty 1.30+; top-level items only). Kept so local copies and replays don't drop it. */
    val recurrence: ItemRecurrence? = null,
    val children: List<ChecklistItem>? = null,
)

/**
 * Item recurrence as returned by Jotty 1.30+. [nextDue] and [lastCompleted] are server-computed;
 * use [toInput] when sending it back.
 */
data class ItemRecurrence(
    val rrule: String? = null,
    val dtstart: String? = null,
    val until: String? = null,
    val nextDue: String? = null,
    val lastCompleted: String? = null,
) {
    /** Writable subset for create/update bodies, or null when the rule is incomplete. */
    fun toInput(): ItemRecurrenceInput? {
        val rule = rrule?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val start = dtstart?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return ItemRecurrenceInput(rrule = rule, dtstart = start, until = until?.trim()?.takeIf { it.isNotEmpty() })
    }
}

data class ItemRecurrenceInput(
    val rrule: String,
    val dtstart: String,
    val until: String? = null,
) {
    /** PATCH body value; leaves out [until] when unset (the server refuses `null` there). */
    fun toJsonMap(): Map<String, String> =
        buildMap {
            put("rrule", rrule)
            put("dtstart", dtstart)
            until?.let { put("until", it) }
        }

    /** Local copy until the server fills in `nextDue` on the next refresh. */
    fun toRecurrence(): ItemRecurrence = ItemRecurrence(rrule = rrule, dtstart = dtstart, until = until)
}

/** True when the server returned any expanded Kanban item field (writable or metadata). */
fun ChecklistItem.hasAnyRichField(): Boolean =
    !description.isNullOrBlank() ||
        !priority.isNullOrBlank() ||
        score != null ||
        !startDate.isNullOrBlank() ||
        !targetDate.isNullOrBlank() ||
        estimatedTime != null ||
        !createdBy.isNullOrBlank() ||
        !createdAt.isNullOrBlank() ||
        !lastModifiedBy.isNullOrBlank() ||
        !lastModifiedAt.isNullOrBlank() ||
        !history.isNullOrEmpty() ||
        recurrence != null ||
        children.orEmpty().any { it.hasAnyRichField() }

/** Jotty may mark completion via [status] (`completed`) or [completed]; treat either as done. */
fun ChecklistItem.isCompletedForApi(): Boolean =
    completed || status.equals("completed", ignoreCase = true)

/** Align local storage with API completion fields so offline sync can detect already-applied ops. */
fun ChecklistItem.normalizedForLocal(): ChecklistItem {
    val done = isCompletedForApi()
    val normalizedChildren = children?.map { it.normalizedForLocal() }
    return copy(
        completed = done,
        status =
            when {
                done -> status?.takeIf { it.isNotBlank() } ?: "completed"
                else -> status?.takeIf { it.isNotBlank() } ?: "in_progress"
            },
        children = normalizedChildren,
    )
}

fun List<ChecklistItem>.normalizedForLocal(): List<ChecklistItem> = map { it.normalizedForLocal() }

data class CreateChecklistRequest(
    val title: String,
    val category: String? = API_CATEGORY_UNCATEGORIZED,
    val type: String = "simple",
)

data class UpdateChecklistRequest(
    val title: String? = null,
    val category: String? = null,
)

data class AddItemRequest(
    val text: String,
    val status: String? = null,
    val parentIndex: String? = null,
    /** Jotty 1.30+; top-level items only (the server refuses it with [parentIndex]). Older servers ignore it. */
    val recurrence: ItemRecurrenceInput? = null,
)

data class UpdateItemRequest(
    val text: String? = null,
    val description: String? = null,
    val priority: String? = null,
    val score: Double? = null,
    val startDate: String? = null,
    val targetDate: String? = null,
    val estimatedTime: Double? = null,
)

data class ReorderItemsRequest(
    val activeItemId: String,
    val overItemId: String,
    val position: String? = null,
    val isDropInto: Boolean? = null,
)

/** Body for PUT /api/checklists/{listId}/items/sort (Jotty 1.29+; simple checklists only). */
object ChecklistItemSortMode {
    const val ALPHABETICAL = "alphabetical"
    const val CREATED = "created"
    const val MODIFIED = "modified"
    const val SHUFFLE = "shuffle"

    val ALL = listOf(ALPHABETICAL, CREATED, MODIFIED, SHUFFLE)
}

object ChecklistItemSortDirection {
    const val ASC = "asc"
    const val DESC = "desc"
}

data class SortItemsRequest(
    val sort: String,
    val direction: String = ChecklistItemSortDirection.ASC,
)

// ─── Task checklists (Kanban) ───────────────────────────────────────────────

/** Kanban column definition for a task checklist. */
data class TaskStatus(
    val id: String,
    val label: String,
    val order: Int = 0,
    val color: String? = null,
    val autoComplete: Boolean? = null,
)

data class TaskStatusesResponse(val statuses: List<TaskStatus> = emptyList())

data class CreateTaskStatusRequest(
    val id: String,
    val label: String,
    val color: String? = null,
    val order: Int? = null,
    val autoComplete: Boolean? = null,
)

data class UpdateTaskStatusRequest(
    val label: String? = null,
    val color: String? = null,
    val order: Int? = null,
    val autoComplete: Boolean? = null,
)

data class UpdateTaskItemStatusRequest(val status: String)

data class TaskResponse(val task: TaskChecklist)

data class TaskItemResponse(val item: ChecklistItem)

/** Task checklist as returned by `/api/tasks` (includes column definitions). */
data class TaskChecklist(
    val id: String,
    val title: String,
    val category: String = API_CATEGORY_UNCATEGORIZED,
    val statuses: List<TaskStatus> = emptyList(),
    val items: List<ChecklistItem> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
)

/** Default accent colors when the server omits `color` (matches manage-statuses palette). */
private val KANBAN_STATUS_COLORS_BY_ID: Map<String, String> =
    mapOf(
        "todo" to "#6b7280",
        "in_progress" to "#3b82f6",
        "completed" to "#10b981",
        "done" to "#10b981",
        "paused" to "#f59e0b",
    )

private val KANBAN_STATUS_COLOR_FALLBACKS: List<String> =
    listOf(
        "#6b7280",
        "#3b82f6",
        "#10b981",
        "#f59e0b",
        "#ef4444",
        "#8b5cf6",
        "#ec4899",
    )

/** Hex color for Kanban dots when [color] is null or blank (Jotty API often omits it on default columns). */
fun TaskStatus.effectiveColorHex(): String {
    color?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
    KANBAN_STATUS_COLORS_BY_ID[id.lowercase()]?.let { return it }
    val index = order.coerceAtLeast(0) % KANBAN_STATUS_COLOR_FALLBACKS.size
    return KANBAN_STATUS_COLOR_FALLBACKS[index]
}

/** Default Kanban columns when the server does not return custom statuses. */
val DEFAULT_TASK_STATUSES: List<TaskStatus> =
    listOf(
        TaskStatus(id = "todo", label = "To Do", order = 0, color = KANBAN_STATUS_COLORS_BY_ID["todo"]),
        TaskStatus(id = "in_progress", label = "In Progress", order = 1, color = KANBAN_STATUS_COLORS_BY_ID["in_progress"]),
        TaskStatus(id = "completed", label = "Completed", order = 2, color = KANBAN_STATUS_COLORS_BY_ID["completed"]),
    )

// ─── Attachments (Jotty 1.31+) ──────────────────────────────────────────────

/** A file stored next to a note or checklist, as returned by `POST api/attachment/{itemUuid}`. */
data class AttachmentFile(
    /** Name the server stored the file under (made safe, numbered when the name was taken). */
    val fileName: String? = null,
    val name: String? = null,
    /** Root-relative path to the file, e.g. `/api/attachment/{itemUuid}/cat.png`. */
    val url: String? = null,
    /** `image`, `video` or `file`. */
    val type: String? = null,
    val mimeType: String? = null,
    val size: Long? = null,
    val uploadedAt: String? = null,
    val itemUuid: String? = null,
)

// ─── Search ─────────────────────────────────────────────────────────────────

data class SearchResponse(
    val query: String? = null,
    val total: Int? = null,
    val results: List<SearchResult> = emptyList(),
    /** True while Jotty 1.28+ builds its search index; ranked search may return empty. */
    val indexing: Boolean? = null,
)

data class SearchResult(
    val id: String,
    val uuid: String? = null,
    val type: String,
    val title: String,
    val category: String = API_CATEGORY_UNCATEGORIZED,
    val excerpt: String? = null,
)

/**
 * Prefer [SearchResult.uuid] (Jotty 1.28+); fall back to [SearchResult.id] on older servers
 * where `id` is still the item uuid.
 */
fun SearchResult.addressableId(): String =
    uuid?.takeIf { it.isNotBlank() } ?: id

// ─── Notes ──────────────────────────────────────────────────────────────────

data class NotesResponse(val notes: List<Note>)

data class Note(
    val id: String,
    val title: String,
    val category: String = API_CATEGORY_UNCATEGORIZED,
    val content: String = "",
    val createdAt: String,
    val updatedAt: String,
    /** Set by API when the note is stored encrypted (Jotty server may send this). */
    val encrypted: Boolean? = null,
    /** `#hashtags` the server found in the content, without the `#`. Null when the server sends none. */
    val tags: List<String>? = null,
)

/**
 * Some servers can return sparse/corrupt note objects (e.g. null title/content on malformed notes).
 * Normalize note fields so clients can still list/open these notes instead of dropping them.
 */
fun Note.normalizedForClient(): Note {
    val now = Instant.now().toString()
    val safeId = (id as String?)?.takeIf { it.isNotBlank() } ?: "missing-id-${now.hashCode()}"
    val safeTitle = (title as String?)?.ifBlank { "Untitled" } ?: "Untitled"
    val safeCategory = (category as String?)?.ifBlank { API_CATEGORY_UNCATEGORIZED } ?: API_CATEGORY_UNCATEGORIZED
    val safeContent = (content as String?) ?: ""
    val safeCreatedAt = (createdAt as String?)?.ifBlank { now } ?: now
    val safeUpdatedAt = (updatedAt as String?)?.ifBlank { safeCreatedAt } ?: safeCreatedAt
    val safeEncrypted = encrypted as Boolean?
    return copy(
        id = safeId,
        title = safeTitle,
        category = safeCategory,
        content = safeContent,
        createdAt = safeCreatedAt,
        updatedAt = safeUpdatedAt,
        encrypted = safeEncrypted,
    )
}

data class CreateNoteRequest(
    val title: String,
    val content: String? = "",
    val category: String? = API_CATEGORY_UNCATEGORIZED,
    /** Jotty 1.29+: start from a template; leave [content] empty when set. */
    val templateId: String? = null,
)

data class NoteTemplate(
    val id: String,
    val title: String,
    val encrypted: Boolean? = null,
    val updatedAt: String? = null,
)

data class TemplatesResponse(
    val templates: List<NoteTemplate> = emptyList(),
)

data class UpdateNoteRequest(
    val title: String? = null,
    val content: String? = null,
    val category: String? = null,
    val originalCategory: String? = null,
)

// ─── Sharing (Jotty 1.29+ /api/shares; 404 on older servers) ───────────────

/** Permission codes for PUT /api/shares/{itemId}. */
object SharePermission {
    const val READ = "r"
    const val WRITE = "rw"
    const val DELETE = "rwd"

    /** Username that enables/disables the read-only public link. */
    const val PUBLIC_USER = "public"

    val ALL = listOf(READ, WRITE, DELETE)
}

data class SharePermissions(
    val canRead: Boolean = true,
    val canEdit: Boolean = false,
    val canDelete: Boolean = false,
    val canCreate: Boolean? = null,
)

data class ShareHolder(
    val username: String,
    val permissions: SharePermissions = SharePermissions(),
)

/** PUT/DELETE /api/shares/{itemId} response body under `data`. */
data class ItemShares(
    val id: String,
    val type: String,
    val isPublic: Boolean = false,
    val sharedWith: List<ShareHolder> = emptyList(),
)

data class ItemSharesResponse(
    val success: Boolean = true,
    val data: ItemShares? = null,
)

data class ShareGrantRequest(
    val username: String,
    val permission: String = SharePermission.READ,
)

/** GET /api/shares list entry (withMe / byMe). */
data class ShareListing(
    val uuid: String,
    val type: String,
    val title: String = "",
    val category: String = API_CATEGORY_UNCATEGORIZED,
    val direction: String? = null,
    val viaCategory: String? = null,
    val permissions: SharePermissions? = null,
    val isPublic: Boolean? = null,
    val sharedWith: List<ShareHolder>? = null,
)

data class SharesListResponse(
    val shares: List<ShareListing> = emptyList(),
    val total: Int? = null,
)

/** Maps a byMe listing (or empty) into the grant view used by the share dialog. */
fun itemSharesFromListing(
    itemId: String,
    itemType: String,
    listing: ShareListing?,
): ItemShares =
    ItemShares(
        id = listing?.uuid?.takeIf { it.isNotBlank() } ?: itemId,
        type = listing?.type?.takeIf { it.isNotBlank() } ?: itemType,
        isPublic = listing?.isPublic == true,
        sharedWith = listing?.sharedWith.orEmpty(),
    )

// ─── Categories ─────────────────────────────────────────────────────────────

data class CategoriesResponse(
    val categories: Categories,
)

data class Categories(
    val notes: List<CategoryInfo> = emptyList(),
    val checklists: List<CategoryInfo> = emptyList(),
)

data class CategoryInfo(
    val name: String,
    val path: String,
    val count: Int,
    val level: Int,
)

// ─── Current user / theme ──────────────────────────────────────────────────

/** GET api/user – the API key owner. Preferences the app does not use are left out. */
data class CurrentUserResponse(
    val user: JottyUser? = null,
)

data class JottyUser(
    val username: String? = null,
    val isAdmin: Boolean? = null,
    val isSuperAdmin: Boolean? = null,
    /** Path or URL of the avatar image; null when the user has none. */
    val avatarUrl: String? = null,
    val lastLogin: String? = null,
    val encryptionSettings: UserEncryptionSettings? = null,
)

data class UserEncryptionSettings(
    /** `xchacha` or `pgp`. */
    val method: String? = null,
)

/** GET api/theme (Jotty 1.29+). */
data class ServerThemeResponse(
    val data: ServerTheme? = null,
)

/**
 * The owner's Jotty theme. Colours are CSS custom properties such as `--background: 12 20 53`
 * (space separated RGB). With [mode] `system`, [variables] is the light palette and
 * [darkVariables] the dark one; with `fixed` there is only [variables].
 */
data class ServerTheme(
    val id: String? = null,
    val name: String? = null,
    val mode: String? = null,
    val variables: Map<String, String>? = null,
    val darkVariables: Map<String, String>? = null,
)

// ─── Summary ───────────────────────────────────────────────────────────────

/** GET api/summary – user summary (notes, checklists, items). Used for dashboard overview. */
data class SummaryResponse(
    val summary: SummaryData? = null,
)

data class SummaryData(
    val username: String? = null,
    val notes: SummaryNotes? = null,
    val checklists: SummaryChecklists? = null,
    val items: SummaryItems? = null,
    val tasks: SummaryTasks? = null,
)

data class SummaryNotes(val total: Int? = null)

data class SummaryChecklists(val total: Int? = null)

data class SummaryItems(
    val total: Int? = null,
    val completed: Int? = null,
    val pending: Int? = null,
    val completionRate: Int? = null,
)

data class SummaryTasks(
    val total: Int? = null,
    val completed: Int? = null,
    val inProgress: Int? = null,
    val todo: Int? = null,
    val completionRate: Int? = null,
)

// ─── Relations (Jotty 1.28+; 404 on older servers) ───────────────────────────

data class RelationsResponse(
    val uuid: String? = null,
    val type: String? = null,
    val title: String? = null,
    val category: String? = null,
    val status: String? = null,
    val tags: List<String> = emptyList(),
    val backlinks: List<RelatedItem> = emptyList(),
    val links: List<RelatedItem> = emptyList(),
    val unwritten: List<String> = emptyList(),
)

data class RelatedItem(
    val uuid: String,
    val type: String,
    val title: String,
    val category: String = API_CATEGORY_UNCATEGORIZED,
    val kind: String? = null,
    val owner: String? = null,
)
