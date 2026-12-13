package com.jotty.android.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.gson.Gson
import com.jotty.android.data.api.API_CATEGORY_UNCATEGORIZED
import com.jotty.android.data.api.AddItemRequest
import com.jotty.android.data.api.ApiResponse
import com.jotty.android.data.api.Categories
import com.jotty.android.data.api.CategoriesResponse
import com.jotty.android.data.api.Checklist
import com.jotty.android.data.api.ChecklistItem
import com.jotty.android.data.api.ChecklistsResponse
import com.jotty.android.data.api.CreateChecklistRequest
import com.jotty.android.data.api.CreateNoteRequest
import com.jotty.android.data.api.CurrentUserResponse
import com.jotty.android.data.api.CreateTaskStatusRequest
import com.jotty.android.data.api.DEFAULT_TASK_STATUSES
import com.jotty.android.data.api.HealthResponse
import com.jotty.android.data.api.JottyApi
import com.jotty.android.data.api.Note
import com.jotty.android.data.api.NotesResponse
import com.jotty.android.data.api.SuccessResponse
import com.jotty.android.data.api.ServerThemeResponse
import com.jotty.android.data.api.SummaryResponse
import com.jotty.android.data.api.TaskChecklist
import com.jotty.android.data.api.TaskResponse
import com.jotty.android.data.api.TaskStatus
import com.jotty.android.data.api.TaskStatusesResponse
import com.jotty.android.data.api.UpdateChecklistRequest
import com.jotty.android.data.api.UpdateNoteRequest
import com.jotty.android.data.api.UpdateTaskItemStatusRequest
import com.jotty.android.data.api.UpdateTaskStatusRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.HttpException
import retrofit2.Response
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineChecklistsRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: JottyDatabase
    private val instanceId = "test-instance"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database =
            Room.inMemoryDatabaseBuilder(context, JottyDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun syncChecklists_whenCancelled_doesNotSetLastSyncError() =
        runTest {
            val block = CompletableDeferred<Unit>()
            val remote =
                mutableListOf(
                    Checklist(
                        id = "remote-1",
                        title = "Remote",
                        category = API_CATEGORY_UNCATEGORIZED,
                        type = "simple",
                        items = emptyList(),
                        createdAt = "c",
                        updatedAt = "u",
                    ),
                )
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    beforeGetChecklists = { block.await() },
                )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )
            val syncJob = async { repo.syncChecklists(force = true) }
            while (!repo.isSyncing.value) {
                yield()
            }
            syncJob.cancelAndJoin()
            assertNull(repo.lastSyncError.value)
        }

    @Test
    fun syncChecklists_whenOffline_returnsFailure() =
        runTest {
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(),
                    initialOnlineOverride = false,
                    useSharedConnectivity = false,
                )

            val result = repo.syncChecklists(force = true)

            assertTrue(result.isFailure)
        }

    @Test
    fun updateChecklist_whenOffline_marksDirtyAndUpdatesTitle() =
        runTest {
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "Old title",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson = "[]",
                    pendingOpsJson = "[]",
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = false,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )

            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(),
                    initialOnlineOverride = false,
                    useSharedConnectivity = false,
                )

            val result = repo.updateChecklist("list-1", "New title")

            assertTrue(result.isSuccess)
            assertEquals("New title", result.getOrNull()?.title)
            val entity = database.checklistDao().getById("list-1")
            assertEquals("New title", entity?.title)
            assertEquals(true, entity?.isDirty)
        }

    @Test
    fun checkItem_whenOnlineAndDirty_appliesLocallyWithoutCallingServer() =
        runTest {
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "Local list",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson =
                        Gson().toJson(
                            listOf(
                                ChecklistItem(index = 0, text = "A"),
                                ChecklistItem(index = 1, text = "B"),
                            ),
                        ),
                    pendingOpsJson = Gson().toJson(listOf(PendingItemOp(type = "ADD", text = "B"))),
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = true,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )

            var apiCheckCalled = false
            val api =
                FakeChecklistApi(
                    remoteChecklists =
                        mutableListOf(
                            Checklist(
                                id = "list-1",
                                title = "Local list",
                                category = API_CATEGORY_UNCATEGORIZED,
                                type = "simple",
                                items = listOf(ChecklistItem(index = 0, text = "A")),
                                createdAt = "c",
                                updatedAt = "u",
                            ),
                        ),
                    onCheckItem = { _, _ ->
                        apiCheckCalled = true
                        throw IllegalStateException("should not call server while dirty")
                    },
                )

            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            val result = repo.checkItem("list-1", "1")

            assertTrue(result.isSuccess)
            assertFalse(apiCheckCalled)
            assertTrue(result.getOrNull()?.items?.get(1)?.completed == true)
            val entity = database.checklistDao().getById("list-1")
            assertEquals(true, entity?.isDirty)
            assertEquals(2, entity?.pendingOps()?.size)
        }

    @Test
    fun syncChecklists_whenPendingCheckAlreadyOnServer_clearsDirty() =
        runTest {
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "List",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson =
                        Gson().toJson(
                            listOf(
                                ChecklistItem(index = 0, text = "A", completed = true),
                                ChecklistItem(index = 1, text = "B"),
                            ),
                        ),
                    pendingOpsJson = Gson().toJson(listOf(PendingItemOp(type = "CHECK", path = "0"))),
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = true,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )

            val api =
                FakeChecklistApi(
                    remoteChecklists =
                        mutableListOf(
                            Checklist(
                                id = "list-1",
                                title = "List",
                                category = API_CATEGORY_UNCATEGORIZED,
                                type = "simple",
                                items =
                                    listOf(
                                        ChecklistItem(index = 0, text = "A", completed = true),
                                        ChecklistItem(index = 1, text = "B"),
                                    ),
                                createdAt = "c",
                                updatedAt = "u",
                            ),
                        ),
                    onCheckItem = { _, _ ->
                        throw IllegalStateException("should not call check when already completed on server")
                    },
                )

            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.syncChecklists(force = true).isSuccess)

            val entity = database.checklistDao().getById("list-1")
            assertEquals(false, entity?.isDirty)
            assertTrue(entity?.pendingOps().orEmpty().isEmpty())
            // A fully replayed queue is not a conflict: no "(Local copy)" checklist.
            assertEquals(listOf("list-1"), database.checklistDao().getAllChecklists(instanceId).map { it.id })
            assertEquals(0, repo.conflictsDetected.value)
        }

    @Test
    fun syncChecklists_whenServerUsesStatusCompleted_skipsPendingCheck() =
        runTest {
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "List",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson =
                        Gson().toJson(
                            listOf(
                                ChecklistItem(index = 0, text = "A", status = "completed"),
                                ChecklistItem(index = 1, text = "B"),
                            ),
                        ),
                    pendingOpsJson = Gson().toJson(listOf(PendingItemOp(type = "CHECK", path = "0"))),
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = true,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )

            var checkCalled = false
            val api =
                FakeChecklistApi(
                    remoteChecklists =
                        mutableListOf(
                            Checklist(
                                id = "list-1",
                                title = "List",
                                category = API_CATEGORY_UNCATEGORIZED,
                                type = "simple",
                                items =
                                    listOf(
                                        ChecklistItem(index = 0, text = "A", status = "completed"),
                                        ChecklistItem(index = 1, text = "B"),
                                    ),
                                createdAt = "c",
                                updatedAt = "u",
                            ),
                        ),
                    onCheckItem = { _, _ ->
                        checkCalled = true
                        throw IllegalStateException("should not call check when status is completed")
                    },
                )

            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.syncChecklists(force = true).isSuccess)
            assertFalse(checkCalled)

            val entity = database.checklistDao().getById("list-1")
            assertEquals(false, entity?.isDirty)
            assertTrue(entity?.pendingOps().orEmpty().isEmpty())
            assertTrue(entity?.items()?.get(0)?.completed == true)
        }

    @Test
    fun syncChecklists_whenOnlyItemPending_skipsMetadataUpdate() =
        runTest {
            var updateCalled = false
            val serverList =
                Checklist(
                    id = "list-1",
                    title = "List",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    items =
                        listOf(
                            ChecklistItem(index = 0, text = "A"),
                            ChecklistItem(index = 1, text = "B", completed = true),
                        ),
                    createdAt = "c",
                    updatedAt = "u",
                )
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "List",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson = Gson().toJson(serverList.items),
                    pendingOpsJson = Gson().toJson(listOf(PendingItemOp(type = "CHECK", path = "0"))),
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = true,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )

            val api =
                FakeChecklistApi(
                    remoteChecklists = mutableListOf(serverList),
                    onUpdateChecklist = { _, _ ->
                        updateCalled = true
                        ApiResponse(true, serverList)
                    },
                )

            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.syncChecklists(force = true).isSuccess)
            assertFalse(updateCalled)
        }

    @Test
    fun syncChecklists_whenPendingReplayPartiallyFails_keepsOnlyFailedOps() =
        runTest {
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "Local list",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson = Gson().toJson(listOf(ChecklistItem(index = 0, text = "A"))),
                    pendingOpsJson =
                        Gson().toJson(
                            listOf(
                                PendingItemOp(type = "CHECK", path = "0"),
                                PendingItemOp(type = "UPDATE", path = "0", text = "Renamed"),
                            ),
                        ),
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = true,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )

            val api =
                FakeChecklistApi(
                    remoteChecklists =
                        mutableListOf(
                            Checklist(
                                id = "list-1",
                                title = "Server list",
                                category = API_CATEGORY_UNCATEGORIZED,
                                type = "simple",
                                items = listOf(ChecklistItem(index = 0, text = "A")),
                                createdAt = "c",
                                updatedAt = "u",
                            ),
                        ),
                    onUpdateItem = { _, _, _ -> throw IllegalStateException("update failed") },
                )

            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.syncChecklists(force = true).isFailure)

            val entity = database.checklistDao().getById("list-1")
            assertEquals(true, entity?.isDirty)
            assertEquals(1, entity?.pendingOps()?.size)
            assertEquals("UPDATE", entity?.pendingOps()?.single()?.type)
        }

    @Test
    fun discardPendingSync_whenDirty_restoresServerVersion() =
        runTest {
            val serverList =
                Checklist(
                    id = "list-1",
                    title = "Server title",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    items = listOf(ChecklistItem(index = 0, text = "Server item")),
                    createdAt = "c",
                    updatedAt = "u",
                )
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "Local title",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson = Gson().toJson(listOf(ChecklistItem(index = 0, text = "Local item"))),
                    pendingOpsJson = Gson().toJson(listOf(PendingItemOp(type = "ADD", text = "Local item"))),
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = true,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(remoteChecklists = mutableListOf(serverList)),
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            val result = repo.discardPendingSync("list-1")

            assertTrue(result.isSuccess)
            assertEquals("Server item", result.getOrNull()?.items?.single()?.text)
            val entity = database.checklistDao().getById("list-1")
            assertEquals(false, entity?.isDirty)
            assertTrue(entity?.pendingOps().orEmpty().isEmpty())
        }

    @Test
    fun addItem_afterLocalOnlyChecklistSynced_usesServerIdWithStaleSelectionId() =
        runTest {
            val addListIds = mutableListOf<String>()
            val api =
                FakeChecklistApi(
                    onAddChecklistItem = { listId, _ ->
                        addListIds.add(listId)
                        SuccessResponse(true)
                    },
                )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            val localId = repo.createChecklist("Groceries").getOrThrow().id
            assertTrue(repo.addItem(localId, "Milk").isSuccess)
            assertTrue(repo.syncChecklists(force = true).isSuccess)

            val serverId = repo.remappedChecklistId(localId)
            assertEquals("server-1", serverId)
            assertNull(database.checklistDao().getById(localId))

            assertTrue(repo.addItem(localId, "Eggs").isSuccess)
            assertEquals(listOf("server-1", "server-1"), addListIds)
        }

    @Test
    fun discardPendingSync_whenLocalOnly_deletesChecklist() =
        runTest {
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "local-1",
                    title = "Offline list",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson = "[]",
                    pendingOpsJson = "[]",
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = true,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = true,
                ),
            )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(),
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            val result = repo.discardPendingSync("local-1")

            assertTrue(result.isSuccess)
            assertNull(result.getOrNull())
            assertNull(database.checklistDao().getById("local-1"))
        }

    @Test
    fun discardPendingSync_whenOfflineAndDirty_fails() =
        runTest {
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "Local list",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson = "[]",
                    pendingOpsJson = Gson().toJson(listOf(PendingItemOp(type = "ADD", text = "A"))),
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = true,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(),
                    initialOnlineOverride = false,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.discardPendingSync("list-1").isFailure)
            assertEquals(true, database.checklistDao().getById("list-1")?.isDirty)
        }

    @Test
    fun syncChecklists_whenPendingReplayFails_tracksReplayFailureCount() =
        runTest {
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "Local list",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson = Gson().toJson(listOf(ChecklistItem(index = 0, text = "A"))),
                    pendingOpsJson = Gson().toJson(listOf(PendingItemOp(type = "CHECK", path = "0"))),
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = true,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )

            val api =
                FakeChecklistApi(
                    remoteChecklists =
                        mutableListOf(
                            Checklist(
                                id = "list-1",
                                title = "Server list",
                                category = API_CATEGORY_UNCATEGORIZED,
                                type = "simple",
                                items = listOf(ChecklistItem(index = 0, text = "A")),
                                createdAt = "c",
                                updatedAt = "u",
                            ),
                        ),
                    onCheckItem = { _, _ -> throw IllegalStateException("check failed") },
                )

            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            val result = repo.syncChecklists(force = true)

            assertTrue(result.isFailure)
            assertEquals(1, repo.replayFailuresDetected.value)
            val entity = database.checklistDao().getById("list-1")
            assertEquals(true, entity?.isDirty)
            assertEquals("Local list", entity?.title)
        }

    @Test
    fun updateItemText_whenOffline_keepsPositionAndCheckedState() =
        runTest {
            val existingItems =
                listOf(
                    ChecklistItem(index = 0, text = "Keep"),
                    ChecklistItem(index = 1, text = "Old", completed = true),
                )
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "Local list",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson = Gson().toJson(existingItems),
                    pendingOpsJson = "[]",
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = false,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(),
                    initialOnlineOverride = false,
                    useSharedConnectivity = false,
                )

            val result = repo.updateItemText("list-1", "1", "Renamed")

            assertTrue(result.isSuccess)
            val updatedItems = result.getOrNull()?.items.orEmpty()
            assertEquals(2, updatedItems.size)
            assertEquals("Keep", updatedItems[0].text)
            assertEquals("Renamed", updatedItems[1].text)
            assertTrue(updatedItems[1].completed)
        }

    @Test
    fun updateItemText_withChildren_updatesParentTextAndQueuesPatch() =
        runTest {
            val existingItems =
                listOf(
                    ChecklistItem(
                        index = 0,
                        text = "Parent",
                        children = listOf(ChecklistItem(index = 0, text = "Child")),
                    ),
                )
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "Local list",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "task",
                    itemsJson = Gson().toJson(existingItems),
                    pendingOpsJson = "[]",
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = false,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(),
                    initialOnlineOverride = false,
                    useSharedConnectivity = false,
                )

            val result = repo.updateItemText("list-1", "0", "Renamed")

            assertTrue(result.isSuccess)
            val updatedItems = result.getOrNull()?.items.orEmpty()
            assertEquals("Renamed", updatedItems.firstOrNull()?.text)
            assertEquals("Child", updatedItems.firstOrNull()?.children?.firstOrNull()?.text)
            val queued = database.checklistDao().getById("list-1")?.pendingOps().orEmpty()
            assertEquals(listOf(PendingItemOp(type = "UPDATE", path = "0", text = "Renamed")), queued)
        }

    @Test
    fun syncChecklists_whenPushFails_doesNotWipeLocalChecklistsWithServerSnapshot() =
        runTest {
            val serverList =
                Checklist(
                    id = "list-1",
                    title = "Server title",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    items = listOf(ChecklistItem(index = 0, text = "Server item")),
                    createdAt = "c",
                    updatedAt = "u",
                )
            val api =
                FakeChecklistApi(
                    remoteChecklists = mutableListOf(serverList),
                    onUpdateChecklist = { _, _ -> throw RuntimeException("simulated push failure") },
                )
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "Local title",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson = Gson().toJson(listOf(ChecklistItem(index = 0, text = "Local item"))),
                    pendingOpsJson = "[]",
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = true,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.syncChecklists(force = true).isFailure)

            val stored = database.checklistDao().getAllChecklists(instanceId)
            assertEquals(1, stored.size)
            val row = stored.single()
            assertEquals("list-1", row.id)
            assertTrue(row.isDirty)
            assertEquals("Local title", row.title)
        }

    @Test
    fun syncChecklists_whenDirtyChecklistDiffersFromServer_createsLocalCopy() =
        runTest {
            val serverList =
                Checklist(
                    id = "list-1",
                    title = "Server title",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    items = listOf(ChecklistItem(index = 0, text = "Server item")),
                    createdAt = "c",
                    updatedAt = "u",
                )
            val api =
                FakeChecklistApi(
                    remoteChecklists = mutableListOf(serverList),
                    onUpdateChecklist = { _, _ ->
                        // Push succeeds but pull still returns the pre-conflict server snapshot.
                        ApiResponse(true, serverList)
                    },
                )
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "list-1",
                    title = "Local title",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson = Gson().toJson(listOf(ChecklistItem(index = 0, text = "Local item"))),
                    pendingOpsJson = "[]",
                    createdAt = "c",
                    updatedAt = "u",
                    isDirty = true,
                    isDeleted = false,
                    instanceId = instanceId,
                    isLocalOnly = false,
                ),
            )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.syncChecklists(force = true).isSuccess)

            val stored = database.checklistDao().getAllChecklists(instanceId)
            assertEquals(2, stored.size)
            assertTrue(stored.any { it.title == "Local title${OfflineChecklistsRepository.LOCAL_COPY_SUFFIX}" })
            assertTrue(stored.any { it.title == "Server title" })
            assertEquals(1, repo.conflictsDetected.value)
        }

    @Test
    fun getConflictCopiesFlow_returnsOnlyLocalCopies() =
        runTest {
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(),
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "regular",
                    title = "Regular",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson = "[]",
                    pendingOpsJson = "[]",
                    createdAt = "c",
                    updatedAt = "u",
                    instanceId = instanceId,
                ),
            )
            database.checklistDao().insert(
                ChecklistEntity(
                    id = "copy",
                    title = "Regular${OfflineChecklistsRepository.LOCAL_COPY_SUFFIX}",
                    category = API_CATEGORY_UNCATEGORIZED,
                    type = "simple",
                    itemsJson = "[]",
                    pendingOpsJson = "[]",
                    createdAt = "c",
                    updatedAt = "u",
                    instanceId = instanceId,
                    isConflictCopy = true,
                    conflictOfId = "regular",
                ),
            )

            val conflictCopies = repo.getConflictCopiesFlow().first()

            assertEquals(1, conflictCopies.size)
            assertEquals("copy", conflictCopies.single().id)
        }

    // ─── Server unreachable while the device reports a network (#115) ────────

    private fun serverList(vararg items: String) =
        Checklist(
            id = "list-1",
            title = "Groceries",
            category = API_CATEGORY_UNCATEGORIZED,
            type = "simple",
            items = items.mapIndexed { index, text -> ChecklistItem(index = index, text = text) },
            createdAt = "c",
            updatedAt = "u",
        )

    private fun onlineRepo(api: JottyApi) =
        OfflineChecklistsRepository(
            context = context,
            database = database,
            instanceId = instanceId,
            api = api,
            initialOnlineOverride = true,
            useSharedConnectivity = false,
        )

    private fun unknownHost() = UnknownHostException("jotty.internal")

    @Test
    fun addItem_whenServerUnreachable_savesLocallyAndReplaysOnce() =
        runTest {
            var unreachable = false
            val remote = mutableListOf(serverList("A"))
            val added = mutableListOf<String>()
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    beforeGetChecklists = { if (unreachable) throw unknownHost() },
                    onAddChecklistItem = { _, body ->
                        if (unreachable) throw unknownHost()
                        added += body.text
                        remote.replaceAll {
                            it.copy(items = it.items + ChecklistItem(index = it.items.size, text = body.text))
                        }
                        SuccessResponse(true)
                    },
                )
            val repo = onlineRepo(api)
            assertTrue(repo.syncChecklists(force = true).isSuccess)

            unreachable = true
            val result = repo.addItem("list-1", "B")

            assertTrue("an unreachable server must not fail the save", result.isSuccess)
            assertEquals(listOf("A", "B"), result.getOrThrow().items.map { it.text })
            val queued = requireNotNull(database.checklistDao().getById("list-1"))
            assertTrue(queued.isDirty)
            assertEquals(listOf("ADD"), queued.pendingOps().map { it.type })
            assertTrue(added.isEmpty())

            unreachable = false
            assertTrue(repo.syncChecklists(force = true).isSuccess)

            assertEquals(listOf("B"), added)
            val synced = requireNotNull(database.checklistDao().getById("list-1"))
            assertFalse(synced.isDirty)
            assertEquals(listOf("A", "B"), synced.items().map { it.text })
            repo.close()
        }

    @Test
    fun addItem_whenServerAcceptsButRefreshFails_doesNotQueueDuplicate() =
        runTest {
            var unreachable = false
            val remote = mutableListOf(serverList("A"))
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    beforeGetChecklists = { if (unreachable) throw unknownHost() },
                    onAddChecklistItem = { _, body ->
                        remote.replaceAll {
                            it.copy(items = it.items + ChecklistItem(index = it.items.size, text = body.text))
                        }
                        // The connection drops right after the server stored the item.
                        unreachable = true
                        SuccessResponse(true)
                    },
                )
            val repo = onlineRepo(api)
            assertTrue(repo.syncChecklists(force = true).isSuccess)

            val result = repo.addItem("list-1", "B")

            assertTrue(result.isSuccess)
            assertEquals(listOf("A", "B"), result.getOrThrow().items.map { it.text })
            val stored = requireNotNull(database.checklistDao().getById("list-1"))
            assertTrue("already on the server: nothing to replay", stored.pendingOps().isEmpty())
            assertFalse(stored.isDirty)
            repo.close()
        }

    @Test
    fun addItem_whenServerAnswersWithError_failsWithoutLocalWrite() =
        runTest {
            val remote = mutableListOf(serverList("A"))
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    onAddChecklistItem = { _, _ ->
                        val body = "".toResponseBody("application/json".toMediaTypeOrNull())
                        throw HttpException(Response.error<Any>(500, body))
                    },
                )
            val repo = onlineRepo(api)
            assertTrue(repo.syncChecklists(force = true).isSuccess)

            val result = repo.addItem("list-1", "B")

            assertTrue(result.isFailure)
            val stored = requireNotNull(database.checklistDao().getById("list-1"))
            assertFalse(stored.isDirty)
            assertEquals(listOf("A"), stored.items().map { it.text })
            repo.close()
        }

    @Test
    fun itemEdits_whenServerUnreachable_areQueuedLocally() =
        runTest {
            var unreachable = false
            val remote = mutableListOf(serverList("A", "B", "C"))
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    beforeGetChecklists = { if (unreachable) throw unknownHost() },
                    onCheckItem = { _, _ -> throw unknownHost() },
                    onUpdateItem = { _, _, _ -> throw unknownHost() },
                    onDeleteItem = { _, _ -> throw unknownHost() },
                )
            val repo = onlineRepo(api)
            assertTrue(repo.syncChecklists(force = true).isSuccess)
            unreachable = true

            // First edit discovers the outage; later ones go local because the list is dirty.
            val checked = repo.checkItem("list-1", "0")
            assertTrue(checked.isSuccess)
            assertTrue(checked.getOrThrow().items[0].completed)

            val renamed = repo.updateItemText("list-1", "1", "B2")
            assertTrue(renamed.isSuccess)
            assertEquals("B2", renamed.getOrThrow().items[1].text)

            val deleted = repo.deleteItem("list-1", "2")
            assertTrue(deleted.isSuccess)
            assertEquals(listOf("A", "B2"), deleted.getOrThrow().items.map { it.text })

            val stored = requireNotNull(database.checklistDao().getById("list-1"))
            assertTrue(stored.isDirty)
            assertEquals(listOf("CHECK", "UPDATE", "DELETE"), stored.pendingOps().map { it.type })
            repo.close()
        }

    @Test
    fun eachItemOp_whenServerUnreachableOnCleanList_fallsBackLocally() =
        runTest {
            val remote = mutableListOf(serverList("A", "B"))
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    onUpdateItem = { _, _, _ -> throw unknownHost() },
                    onDeleteItem = { _, _ -> throw unknownHost() },
                    onReorderItems = { throw unknownHost() },
                )
            val repo = onlineRepo(api)

            suspend fun resetToCleanServerCopy() {
                database.checklistDao().insert(remote.single().toEntity(instanceId))
            }

            resetToCleanServerCopy()
            assertTrue(repo.updateItemText("list-1", "0", "A2").isSuccess)
            assertEquals(listOf("UPDATE"), database.checklistDao().getById("list-1")?.pendingOps()?.map { it.type })

            resetToCleanServerCopy()
            assertTrue(repo.updateItemDescription("list-1", "0", "note").isSuccess)
            assertEquals(listOf("UPDATE"), database.checklistDao().getById("list-1")?.pendingOps()?.map { it.type })

            resetToCleanServerCopy()
            assertTrue(repo.deleteItem("list-1", "1").isSuccess)
            assertEquals(listOf("DELETE"), database.checklistDao().getById("list-1")?.pendingOps()?.map { it.type })
            repo.close()
        }

    @Test
    fun deleteChecklist_whenServerUnreachable_staysQueued() =
        runTest {
            val remote = mutableListOf(serverList("A"))
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    onDeleteChecklist = { throw unknownHost() },
                )
            val repo = onlineRepo(api)
            assertTrue(repo.syncChecklists(force = true).isSuccess)

            val result = repo.deleteChecklist("list-1")

            assertTrue("the delete is queued, not failed", result.isSuccess)
            val marked = requireNotNull(database.checklistDao().getByIdIncludingDeleted("list-1"))
            assertTrue(marked.isDeleted)
            assertTrue(marked.isDirty)
            assertEquals(1, remote.size)
            repo.close()
        }

    // ─── API key rejected (HTTP 401): keep edits locally until the key is fixed ─────────

    private fun unauthorized() = HttpException(Response.error<Any>(401, "".toResponseBody("application/json".toMediaTypeOrNull())))

    @Test
    fun addItem_whenApiKeyRejected_savesLocallyAndReplaysOnce() =
        runTest {
            var rejected = false
            val remote = mutableListOf(serverList("A"))
            val added = mutableListOf<String>()
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    beforeGetChecklists = { if (rejected) throw unauthorized() },
                    onAddChecklistItem = { _, body ->
                        if (rejected) throw unauthorized()
                        added += body.text
                        remote.replaceAll {
                            it.copy(items = it.items + ChecklistItem(index = it.items.size, text = body.text))
                        }
                        SuccessResponse(true)
                    },
                )
            val repo = onlineRepo(api)
            assertTrue(repo.syncChecklists(force = true).isSuccess)

            rejected = true
            val result = repo.addItem("list-1", "B")

            assertTrue("a rejected API key must not lose the edit", result.isSuccess)
            assertEquals(listOf("A", "B"), result.getOrThrow().items.map { it.text })
            val queued = requireNotNull(database.checklistDao().getById("list-1"))
            assertTrue(queued.isDirty)
            assertEquals(listOf("ADD"), queued.pendingOps().map { it.type })
            assertTrue(repo.syncChecklists(force = true).isFailure)
            assertEquals(listOf("ADD"), requireNotNull(database.checklistDao().getById("list-1")).pendingOps().map { it.type })

            rejected = false
            assertTrue(repo.syncChecklists(force = true).isSuccess)

            assertEquals(listOf("B"), added)
            assertFalse(requireNotNull(database.checklistDao().getById("list-1")).isDirty)
            repo.close()
        }

    @Test
    fun deleteChecklist_whenApiKeyRejected_staysQueued() =
        runTest {
            val remote = mutableListOf(serverList("A"))
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    onDeleteChecklist = { throw unauthorized() },
                )
            val repo = onlineRepo(api)
            assertTrue(repo.syncChecklists(force = true).isSuccess)

            val result = repo.deleteChecklist("list-1")

            assertTrue("the delete is queued, not failed", result.isSuccess)
            val marked = requireNotNull(database.checklistDao().getByIdIncludingDeleted("list-1"))
            assertTrue(marked.isDeleted)
            assertTrue(marked.isDirty)
            repo.close()
        }

    private fun bulkListEntity(items: List<ChecklistItem>) =
        ChecklistEntity(
            id = "list-1",
            title = "Groceries",
            category = API_CATEGORY_UNCATEGORIZED,
            type = "simple",
            itemsJson = Gson().toJson(items),
            createdAt = "c",
            updatedAt = "u",
            isDirty = false,
            isDeleted = false,
            instanceId = instanceId,
            isLocalOnly = false,
        )

    private val bulkItems =
        listOf(
            ChecklistItem(index = 0, text = "Milk", completed = true),
            ChecklistItem(index = 1, text = "Bread"),
            ChecklistItem(index = 2, text = "Eggs", completed = true),
        )

    @Test
    fun applyBulkItemOps_whenOffline_appliesAndQueuesAllOps() =
        runTest {
            database.checklistDao().insert(bulkListEntity(bulkItems))
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(),
                    initialOnlineOverride = false,
                    useSharedConnectivity = false,
                )
            val ops = com.jotty.android.util.checklistBulkOps(bulkItems, com.jotty.android.util.ChecklistBulkAction.ClearCompleted)

            val result = repo.applyBulkItemOps("list-1", ops)

            assertTrue(result.isSuccess)
            assertEquals(listOf("Bread"), result.getOrNull()?.items?.map { it.text })
            val entity = database.checklistDao().getById("list-1")
            assertEquals(true, entity?.isDirty)
            assertEquals(listOf("2", "0"), entity?.pendingOps()?.map { it.path })
        }

    @Test
    fun applyBulkItemOps_whenServerUnreachableMidway_queuesOnlyUnsentOps() =
        runTest {
            database.checklistDao().insert(bulkListEntity(bulkItems))
            val deleted = mutableListOf<String>()
            val api =
                FakeChecklistApi(
                    remoteChecklists =
                        mutableListOf(
                            Checklist(
                                id = "list-1",
                                title = "Groceries",
                                category = API_CATEGORY_UNCATEGORIZED,
                                type = "simple",
                                items = bulkItems,
                                createdAt = "c",
                                updatedAt = "u",
                            ),
                        ),
                    onDeleteItem = { _, path ->
                        if (deleted.isNotEmpty()) throw UnknownHostException("gone")
                        deleted += path
                        SuccessResponse(true)
                    },
                )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )
            val ops = com.jotty.android.util.checklistBulkOps(bulkItems, com.jotty.android.util.ChecklistBulkAction.ClearCompleted)

            val result = repo.applyBulkItemOps("list-1", ops)

            assertTrue(result.isSuccess)
            assertEquals(listOf("2"), deleted)
            assertEquals(listOf("Bread"), result.getOrNull()?.items?.map { it.text })
            assertEquals(listOf("0"), database.checklistDao().getById("list-1")?.pendingOps()?.map { it.path })
        }

    @Test
    fun applyBulkItemOps_whenOnline_sendsAllOpsThenRefreshesOnce() =
        runTest {
            database.checklistDao().insert(bulkListEntity(bulkItems))
            val checked = mutableListOf<String>()
            var fetches = 0
            val remote =
                mutableListOf(
                    Checklist(
                        id = "list-1",
                        title = "Groceries",
                        category = API_CATEGORY_UNCATEGORIZED,
                        type = "simple",
                        items = bulkItems,
                        createdAt = "c",
                        updatedAt = "u",
                    ),
                )
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    beforeGetChecklists = { fetches++ },
                    onCheckItem = { _, path ->
                        checked += path
                        SuccessResponse(true)
                    },
                )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )
            val ops = com.jotty.android.util.checklistBulkOps(bulkItems, com.jotty.android.util.ChecklistBulkAction.CheckAll)

            val result = repo.applyBulkItemOps("list-1", ops)

            assertTrue(result.isSuccess)
            assertEquals(listOf("1"), checked)
            assertEquals(1, fetches)
            assertEquals(false, database.checklistDao().getById("list-1")?.isDirty)
        }

    @Test
    fun repeatedOfflineOps_areAllQueued() =
        runTest {
            database.checklistDao().insert(
                bulkListEntity(
                    listOf(
                        ChecklistItem(index = 0, text = "A"),
                        ChecklistItem(index = 1, text = "B"),
                        ChecklistItem(index = 2, text = "C"),
                    ),
                ),
            )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(),
                    initialOnlineOverride = false,
                    useSharedConnectivity = false,
                )

            repo.checkItem("list-1", "2")
            repo.uncheckItem("list-1", "2")
            repo.checkItem("list-1", "2")
            repo.deleteItem("list-1", "0")
            val result = repo.deleteItem("list-1", "0")

            assertEquals(listOf("C"), result.getOrNull()?.items?.map { it.text })
            assertEquals(true, result.getOrNull()?.items?.single()?.completed)
            assertEquals(
                listOf("CHECK 2", "UNCHECK 2", "CHECK 2", "DELETE 0", "DELETE 0"),
                database.checklistDao().getById("list-1")?.pendingOps()?.map { "${it.type} ${it.path}" },
            )
        }

    @Test
    fun syncChecklists_replaysRepeatedOpsInOrder() =
        runTest {
            val initial =
                listOf(
                    ChecklistItem(index = 0, text = "A"),
                    ChecklistItem(index = 1, text = "B"),
                    ChecklistItem(index = 2, text = "C"),
                )
            database.checklistDao().insert(
                bulkListEntity(listOf(ChecklistItem(index = 0, text = "C", completed = true))).copy(
                    pendingOpsJson =
                        Gson().toJson(
                            listOf(
                                PendingItemOp(type = "CHECK", path = "2"),
                                PendingItemOp(type = "UNCHECK", path = "2"),
                                PendingItemOp(type = "CHECK", path = "2"),
                                PendingItemOp(type = "DELETE", path = "0"),
                                PendingItemOp(type = "DELETE", path = "0"),
                            ),
                        ),
                    isDirty = true,
                ),
            )
            val remote =
                mutableListOf(
                    Checklist(
                        id = "list-1",
                        title = "Groceries",
                        category = API_CATEGORY_UNCATEGORIZED,
                        type = "simple",
                        items = initial,
                        createdAt = "c",
                        updatedAt = "u",
                    ),
                )
            val calls = mutableListOf<String>()

            fun mutate(transform: (List<ChecklistItem>) -> List<ChecklistItem>): SuccessResponse {
                remote[0] = remote[0].copy(items = transform(remote[0].items))
                return SuccessResponse(true)
            }

            fun setCompleted(
                path: String,
                done: Boolean,
            ) = mutate { items ->
                items.mapIndexed { i, item -> if ("$i" == path) item.copy(completed = done) else item }
            }
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    onCheckItem = { _, path ->
                        calls += "CHECK $path"
                        setCompleted(path, true)
                    },
                    onUncheckItem = { _, path ->
                        calls += "UNCHECK $path"
                        setCompleted(path, false)
                    },
                    onDeleteItem = { _, path ->
                        calls += "DELETE $path"
                        mutate { items -> items.filterIndexed { i, _ -> "$i" != path } }
                    },
                )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.syncChecklists(force = true).isSuccess)

            assertEquals(listOf("CHECK 2", "UNCHECK 2", "CHECK 2", "DELETE 0", "DELETE 0"), calls)
            assertEquals(listOf("C"), remote[0].items.map { it.text })
            assertEquals(true, remote[0].items.single().completed)
            val entity = database.checklistDao().getById("list-1")
            assertEquals(false, entity?.isDirty)
            assertEquals(true, entity?.items()?.single()?.completed)
        }

    @Test
    fun syncChecklists_whenQueuedOpsApplyOnTopOfRemoteEdits_createsNoLocalCopy() =
        runTest {
            database.checklistDao().insert(
                bulkListEntity(
                    listOf(
                        ChecklistItem(index = 0, text = "A"),
                        ChecklistItem(index = 1, text = "B", completed = true),
                    ),
                ).copy(
                    pendingOpsJson = Gson().toJson(listOf(PendingItemOp(type = "CHECK", path = "1"))),
                    isDirty = true,
                ),
            )
            // Meanwhile the web app added "C".
            val remote =
                mutableListOf(
                    Checklist(
                        id = "list-1",
                        title = "Groceries",
                        category = API_CATEGORY_UNCATEGORIZED,
                        type = "simple",
                        items =
                            listOf(
                                ChecklistItem(index = 0, text = "A"),
                                ChecklistItem(index = 1, text = "B"),
                                ChecklistItem(index = 2, text = "C"),
                            ),
                        createdAt = "c",
                        updatedAt = "u",
                    ),
                )
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    onCheckItem = { _, path ->
                        remote[0] =
                            remote[0].copy(
                                items = remote[0].items.mapIndexed { i, item -> if ("$i" == path) item.copy(completed = true) else item },
                            )
                        SuccessResponse(true)
                    },
                )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.syncChecklists(force = true).isSuccess)

            assertEquals(listOf("list-1"), database.checklistDao().getAllChecklists(instanceId).map { it.id })
            assertEquals(0, repo.conflictsDetected.value)
            val items = database.checklistDao().getById("list-1")?.items().orEmpty()
            assertEquals(listOf("A", "B", "C"), items.map { it.text })
            assertEquals(listOf(false, true, false), items.map { it.completed })
        }

    @Test
    fun syncChecklists_whenQueuedRenameTargetsItemDeletedOnServer_keepsLocalCopy() =
        runTest {
            database.checklistDao().insert(
                bulkListEntity(
                    listOf(
                        ChecklistItem(index = 0, text = "A"),
                        ChecklistItem(index = 1, text = "Oat milk"),
                    ),
                ).copy(
                    pendingOpsJson = Gson().toJson(listOf(PendingItemOp(type = "UPDATE", path = "1", text = "Oat milk"))),
                    isDirty = true,
                ),
            )
            // Meanwhile the web app deleted that item, so the rename cannot be applied.
            val remote =
                mutableListOf(
                    Checklist(
                        id = "list-1",
                        title = "Groceries",
                        category = API_CATEGORY_UNCATEGORIZED,
                        type = "simple",
                        items = listOf(ChecklistItem(index = 0, text = "A")),
                        createdAt = "c",
                        updatedAt = "u",
                    ),
                )
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    onUpdateItem = { _, _, _ ->
                        val body = "".toResponseBody("application/json".toMediaTypeOrNull())
                        throw HttpException(Response.error<Any>(404, body))
                    },
                )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.syncChecklists(force = true).isSuccess)

            val stored = database.checklistDao().getAllChecklists(instanceId)
            assertEquals(2, stored.size)
            val copy = stored.single { it.id != "list-1" }
            assertEquals("Groceries${OfflineChecklistsRepository.LOCAL_COPY_SUFFIX}", copy.title)
            assertEquals(listOf("A", "Oat milk"), copy.items().map { it.text })
            assertEquals(1, repo.conflictsDetected.value)
        }

    // ─── Conflict merge (#125) ───────────────────────────────────────────────

    private suspend fun insertChecklistConflict() {
        database.checklistDao().insert(bulkListEntity(listOf(ChecklistItem(index = 0, text = "Server item"))))
        database.checklistDao().insert(
            bulkListEntity(
                listOf(
                    ChecklistItem(index = 0, text = "Milk", completed = true),
                    ChecklistItem(
                        index = 1,
                        text = "Bake",
                        description = "for Sunday",
                        children = listOf(ChecklistItem(index = 0, text = "Flour")),
                    ),
                ),
            ).copy(
                id = "copy-1",
                title = "Groceries${OfflineChecklistsRepository.LOCAL_COPY_SUFFIX}",
                isConflictCopy = true,
                conflictOfId = "list-1",
            ),
        )
    }

    @Test
    fun syncChecklists_keepsConflictCopiesAcrossSyncs() =
        runTest {
            insertChecklistConflict()
            val remote = mutableListOf(serverList("Server item"))
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(remoteChecklists = remote),
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.syncChecklists(force = true).isSuccess)

            val stored = database.checklistDao().getAllChecklists(instanceId)
            assertEquals(setOf("list-1", "copy-1"), stored.map { it.id }.toSet())
            assertEquals(0, repo.conflictsDetected.value)
        }

    @Test
    fun resolveConflictKeepMine_offline_queuesReplaceOpsAndDropsCopy() =
        runTest {
            insertChecklistConflict()
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(),
                    initialOnlineOverride = false,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.resolveConflictKeepMine("copy-1").isSuccess)

            assertNull(database.checklistDao().getById("copy-1"))
            val original = requireNotNull(database.checklistDao().getById("list-1"))
            assertTrue(original.isDirty)
            assertEquals("Groceries", original.title)
            assertEquals(listOf("Milk", "Bake"), original.items().map { it.text })
            assertTrue(original.items()[0].completed)
            assertEquals("for Sunday", original.items()[1].description)
            assertEquals(listOf("Flour"), original.items()[1].children.orEmpty().map { it.text })
            assertEquals(
                listOf("DELETE@0", "ADD", "CHECK@0", "ADD", "UPDATE@1", "ADD@1"),
                original.pendingOps().map { op ->
                    when {
                        op.type == "ADD" && op.parentIndex != null -> "ADD@${op.parentIndex}"
                        op.path != null -> "${op.type}@${op.path}"
                        else -> op.type
                    }
                },
            )
        }

    @Test
    fun resolveConflictKeepMine_online_replaysOpsOnServer() =
        runTest {
            insertChecklistConflict()
            val calls = mutableListOf<String>()
            val remote = mutableListOf(serverList("Server item"))
            val api =
                FakeChecklistApi(
                    remoteChecklists = remote,
                    onDeleteItem = { _, path ->
                        calls += "DELETE $path"
                        SuccessResponse(true)
                    },
                    onAddChecklistItem = { _, body ->
                        calls += "ADD ${body.text}${body.parentIndex?.let { " under $it" }.orEmpty()}"
                        SuccessResponse(true)
                    },
                    onCheckItem = { _, path ->
                        calls += "CHECK $path"
                        SuccessResponse(true)
                    },
                )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = false,
                    useSharedConnectivity = false,
                )
            assertTrue(repo.resolveConflictKeepMine("copy-1").isSuccess)
            val online =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            assertTrue(online.syncChecklists(force = true).isSuccess)

            assertEquals(
                listOf("DELETE 0", "ADD Milk", "CHECK 0", "ADD Bake", "ADD Flour under 1"),
                calls,
            )
        }

    @Test
    fun resolveConflictKeepBoth_turnsCopyIntoLocalOnlyChecklist() =
        runTest {
            insertChecklistConflict()
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(),
                    initialOnlineOverride = false,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.resolveConflictKeepBoth("copy-1").isSuccess)

            val promoted = requireNotNull(database.checklistDao().getById("copy-1"))
            assertFalse(promoted.isConflictCopy)
            assertTrue(promoted.isLocalOnly)
            assertTrue(promoted.isDirty)
            assertTrue(repo.getConflictCopiesFlow().first().isEmpty())
        }

    @Test
    fun resolveConflictKeepServer_dropsCopy() =
        runTest {
            insertChecklistConflict()
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(),
                    initialOnlineOverride = false,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.resolveConflictKeepServer("copy-1").isSuccess)

            assertEquals(listOf("list-1"), database.checklistDao().getAllChecklists(instanceId).map { it.id })
        }

    @Test
    fun checkingItemOnConflictCopy_staysLocalAndIsNotQueued() =
        runTest {
            insertChecklistConflict()
            val api =
                FakeChecklistApi(
                    onCheckItem = { _, _ -> error("a conflict copy must never be pushed") },
                )
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = api,
                    initialOnlineOverride = true,
                    useSharedConnectivity = false,
                )

            assertTrue(repo.checkItem("copy-1", "1").isSuccess)

            val copy = requireNotNull(database.checklistDao().getById("copy-1"))
            assertTrue(copy.items()[1].completed)
            assertFalse(copy.isDirty)
            assertTrue(copy.pendingOps().isEmpty())
        }

    // ─── Stale cache: revalidation against the server ────────────────────────

    private val cachedAt = "2026-11-29T10:00:00.000Z"
    private val editedOnServerAt = "2026-11-29T10:05:00.000Z"

    @Test
    fun revalidate_replacesCleanRowWhenServerIsNewer() =
        runTest {
            database.checklistDao().insert(bulkListEntity(listOf(ChecklistItem(index = 0, text = "Milk"))).copy(updatedAt = cachedAt))
            // An item was renamed and another added through the API after the last sync.
            val remote = mutableListOf(serverList("Oat milk", "Bread").copy(updatedAt = editedOnServerAt))
            val repo = onlineRepo(FakeChecklistApi(remoteChecklists = remote))

            val result = repo.revalidateFromServer()

            assertEquals(1, result.getOrThrow())
            val row = requireNotNull(database.checklistDao().getById("list-1"))
            assertEquals(listOf("Oat milk", "Bread"), row.items().map { it.text })
            assertEquals(editedOnServerAt, row.updatedAt)
            assertFalse(row.isDirty)
        }

    @Test
    fun revalidate_leavesUpToDateRowUntouched() =
        runTest {
            database.checklistDao().insert(bulkListEntity(listOf(ChecklistItem(index = 0, text = "Milk"))).copy(updatedAt = cachedAt))
            val remote = mutableListOf(serverList("Milk").copy(updatedAt = cachedAt))
            val repo = onlineRepo(FakeChecklistApi(remoteChecklists = remote))

            assertEquals(0, repo.revalidateFromServer().getOrThrow())
        }

    @Test
    fun revalidate_keepsRowWithUnsentChanges() =
        runTest {
            val pending = listOf(PendingItemOp(type = "ADD", text = "Eggs"))
            database.checklistDao().insert(
                bulkListEntity(listOf(ChecklistItem(index = 0, text = "Milk"), ChecklistItem(index = 1, text = "Eggs"))).copy(
                    updatedAt = cachedAt,
                    isDirty = true,
                    pendingOpsJson = Gson().toJson(pending),
                ),
            )
            val remote = mutableListOf(serverList("Oat milk").copy(updatedAt = editedOnServerAt))
            val repo = onlineRepo(FakeChecklistApi(remoteChecklists = remote))

            assertEquals(0, repo.revalidateFromServer().getOrThrow())

            val row = requireNotNull(database.checklistDao().getById("list-1"))
            assertEquals(listOf("Milk", "Eggs"), row.items().map { it.text })
            assertTrue(row.isDirty)
            assertEquals(pending, row.pendingOps())
        }

    @Test
    fun revalidate_addsNewAndRemovesDeletedButKeepsLocalRows() =
        runTest {
            insertChecklistConflict()
            database.checklistDao().insert(bulkListEntity(emptyList()).copy(id = "gone-on-server"))
            database.checklistDao().insert(bulkListEntity(emptyList()).copy(id = "local-only", isLocalOnly = true, isDirty = true))
            database.checklistDao().insert(bulkListEntity(emptyList()).copy(id = "pending-delete", isDeleted = true, isDirty = true))
            val remote =
                mutableListOf(
                    serverList("Server item"),
                    serverList("New").copy(id = "new-on-server"),
                    serverList("Still here").copy(id = "pending-delete"),
                )
            val repo = onlineRepo(FakeChecklistApi(remoteChecklists = remote))

            assertEquals(2, repo.revalidateFromServer().getOrThrow())

            val ids = database.checklistDao().getAllIncludingDeleted(instanceId).map { it.id }.toSet()
            assertEquals(setOf("list-1", "copy-1", "local-only", "pending-delete", "new-on-server"), ids)
            assertEquals(true, database.checklistDao().getByIdIncludingDeleted("pending-delete")?.isDeleted)
        }

    @Test
    fun revalidate_whenOffline_doesNotCallTheServer() =
        runTest {
            database.checklistDao().insert(bulkListEntity(emptyList()))
            var fetches = 0
            val repo =
                OfflineChecklistsRepository(
                    context = context,
                    database = database,
                    instanceId = instanceId,
                    api = FakeChecklistApi(beforeGetChecklists = { fetches++ }),
                    initialOnlineOverride = false,
                    useSharedConnectivity = false,
                )

            assertEquals(0, repo.revalidateFromServer().getOrThrow())
            assertEquals(0, fetches)
            assertEquals(1, database.checklistDao().getAllChecklists(instanceId).size)
        }

    @Test
    fun revalidate_whenServerUnreachable_keepsCache() =
        runTest {
            database.checklistDao().insert(bulkListEntity(listOf(ChecklistItem(index = 0, text = "Milk"))))
            val repo = onlineRepo(FakeChecklistApi(beforeGetChecklists = { throw unknownHost() }))

            assertTrue(repo.revalidateFromServer().isFailure)
            assertEquals(listOf("Milk"), database.checklistDao().getById("list-1")?.items()?.map { it.text })
        }

    @Test
    fun syncChecklists_whenOneListCannotBePushed_stillRefreshesTheOthers() =
        runTest {
            database.checklistDao().insert(
                bulkListEntity(listOf(ChecklistItem(index = 0, text = "A", completed = true))).copy(
                    id = "stuck",
                    isDirty = true,
                    pendingOpsJson = Gson().toJson(listOf(PendingItemOp(type = "CHECK", path = "0"))),
                ),
            )
            database.checklistDao().insert(bulkListEntity(listOf(ChecklistItem(index = 0, text = "Milk"))).copy(updatedAt = cachedAt))
            val remote =
                mutableListOf(
                    serverList("A").copy(id = "stuck"),
                    serverList("Oat milk", "Bread").copy(updatedAt = editedOnServerAt),
                )
            val repo =
                onlineRepo(
                    FakeChecklistApi(
                        remoteChecklists = remote,
                        onCheckItem = { _, _ -> throw IllegalStateException("check failed") },
                    ),
                )

            assertTrue(repo.syncChecklists(force = true).isFailure)

            assertEquals(true, database.checklistDao().getById("stuck")?.isDirty)
            assertEquals(listOf("Oat milk", "Bread"), database.checklistDao().getById("list-1")?.items()?.map { it.text })
        }
}

private class FakeChecklistApi(
    private val remoteChecklists: MutableList<Checklist> = mutableListOf(),
    private val beforeGetChecklists: suspend () -> Unit = {},
    private val onAddChecklistItem: suspend (String, AddItemRequest) -> SuccessResponse = { _, _ ->
        SuccessResponse(true)
    },
    private val onDeleteItem: suspend (String, String) -> SuccessResponse = { _, _ -> SuccessResponse(true) },
    private val onCheckItem: suspend (String, String) -> SuccessResponse = { _, _ -> SuccessResponse(true) },
    private val onUncheckItem: suspend (String, String) -> SuccessResponse = { _, _ -> SuccessResponse(true) },
    private val onDeleteChecklist: suspend (String) -> Unit = {},
    private val onReorderItems: suspend (String) -> Unit = {},
    private val onUpdateItem: suspend (String, String, com.jotty.android.data.api.UpdateItemRequest) -> SuccessResponse =
        { _, _, _ -> SuccessResponse(true) },
    private val onUpdateChecklist: suspend (String, UpdateChecklistRequest) -> ApiResponse<Checklist> = { listId, body ->
        val existing = remoteChecklists.first { it.id == listId }
        val updated =
            existing.copy(
                title = body.title ?: existing.title,
                category = body.category ?: existing.category,
            )
        remoteChecklists.replaceAll { if (it.id == listId) updated else it }
        ApiResponse(true, updated)
    },
) : JottyApi {
    override suspend fun health(): HealthResponse = HealthResponse("ok", "1", "")

    override suspend fun getChecklists(
        category: String?,
        type: String?,
        search: String?,
    ): ChecklistsResponse {
        beforeGetChecklists()
        return ChecklistsResponse(remoteChecklists.toList())
    }

    override suspend fun createChecklist(body: CreateChecklistRequest): ApiResponse<Checklist> {
        val created =
            Checklist(
                id = "server-${remoteChecklists.size + 1}",
                title = body.title,
                category = body.category ?: API_CATEGORY_UNCATEGORIZED,
                type = body.type,
                items = emptyList(),
                createdAt = "c",
                updatedAt = "u",
            )
        remoteChecklists.add(created)
        return ApiResponse(true, created)
    }

    override suspend fun updateChecklist(
        listId: String,
        body: UpdateChecklistRequest,
    ): ApiResponse<Checklist> = onUpdateChecklist(listId, body)

    override suspend fun deleteChecklist(listId: String): SuccessResponse {
        onDeleteChecklist(listId)
        remoteChecklists.removeAll { it.id == listId }
        return SuccessResponse(true)
    }

    override suspend fun addChecklistItem(
        listId: String,
        body: AddItemRequest,
    ): SuccessResponse = onAddChecklistItem(listId, body)

    override suspend fun checkItem(
        listId: String,
        itemIndex: String,
    ): SuccessResponse = onCheckItem(listId, itemIndex)

    override suspend fun uncheckItem(
        listId: String,
        itemIndex: String,
    ): SuccessResponse = onUncheckItem(listId, itemIndex)

    override suspend fun deleteItem(
        listId: String,
        itemIndex: String,
    ): SuccessResponse = onDeleteItem(listId, itemIndex)

    override suspend fun updateItem(
        listId: String,
        itemIndex: String,
        body: com.jotty.android.data.api.UpdateItemRequest,
    ): SuccessResponse = onUpdateItem(listId, itemIndex, body)

    override suspend fun updateItemPatch(
        listId: String,
        itemIndex: String,
        body: okhttp3.RequestBody,
    ): SuccessResponse = SuccessResponse(true)

    override suspend fun reorderItems(
        listId: String,
        body: com.jotty.android.data.api.ReorderItemsRequest,
    ): SuccessResponse {
        onReorderItems(listId)
        return SuccessResponse(true)
    }

    override suspend fun sortChecklistItems(
        listId: String,
        body: com.jotty.android.data.api.SortItemsRequest,
    ): ApiResponse<Checklist> = error("not used in checklist tests")

    override suspend fun search(
        query: String,
        type: String?,
    ): com.jotty.android.data.api.SearchResponse = com.jotty.android.data.api.SearchResponse()

    override suspend fun getNotes(
        category: String?,
        search: String?,
    ): NotesResponse = NotesResponse(emptyList())

    override suspend fun getNote(noteId: String): ApiResponse<Note> =
        ApiResponse(false, Note("", "", content = "", createdAt = "", updatedAt = ""))

    override suspend fun createNote(body: CreateNoteRequest): ApiResponse<Note> = error("not used in checklist tests")

    override suspend fun getTemplates(): com.jotty.android.data.api.TemplatesResponse =
        com.jotty.android.data.api.TemplatesResponse()

    override suspend fun updateNote(
        noteId: String,
        body: UpdateNoteRequest,
    ): ApiResponse<Note> = error("not used in checklist tests")

    override suspend fun deleteNote(noteId: String): SuccessResponse = error("not used in checklist tests")

    override suspend fun getCategories(): CategoriesResponse = CategoriesResponse(Categories(notes = emptyList(), checklists = emptyList()))

    override suspend fun getCurrentUser(): CurrentUserResponse = CurrentUserResponse()

    override suspend fun getTheme(): ServerThemeResponse = ServerThemeResponse()

    override suspend fun getSummary(): SummaryResponse = SummaryResponse()

    override suspend fun getTask(taskId: String): TaskResponse =
        TaskResponse(
            TaskChecklist(
                id = taskId,
                title = "",
                items = emptyList(),
                createdAt = "",
                updatedAt = "",
            ),
        )

    override suspend fun getTaskItem(
        taskId: String,
        itemIndex: String,
    ): com.jotty.android.data.api.TaskItemResponse =
        com.jotty.android.data.api.TaskItemResponse(
            com.jotty.android.data.api.ChecklistItem(index = 0, text = ""),
        )

    override suspend fun getTaskStatuses(taskId: String): TaskStatusesResponse =
        TaskStatusesResponse(DEFAULT_TASK_STATUSES)

    override suspend fun createTaskStatus(
        taskId: String,
        body: CreateTaskStatusRequest,
    ): ApiResponse<TaskStatus> =
        ApiResponse(
            true,
            TaskStatus(
                id = body.id,
                label = body.label,
                order = body.order ?: 0,
                color = body.color,
                autoComplete = body.autoComplete,
            ),
        )

    override suspend fun updateTaskStatus(
        taskId: String,
        statusId: String,
        body: UpdateTaskStatusRequest,
    ): ApiResponse<TaskStatus> =
        ApiResponse(true, DEFAULT_TASK_STATUSES.first { it.id == statusId })

    override suspend fun deleteTaskStatus(
        taskId: String,
        statusId: String,
    ): SuccessResponse = SuccessResponse(true)

    override suspend fun updateTaskItemStatus(
        taskId: String,
        itemIndex: String,
        body: UpdateTaskItemStatusRequest,
    ): SuccessResponse = SuccessResponse(true)

    override suspend fun getShares(
        direction: String?,
        type: String?,
        item: String?,
        user: String?,
    ): com.jotty.android.data.api.SharesListResponse = com.jotty.android.data.api.SharesListResponse()

    override suspend fun grantShare(
        itemId: String,
        body: com.jotty.android.data.api.ShareGrantRequest,
    ): com.jotty.android.data.api.ItemSharesResponse =
        com.jotty.android.data.api.ItemSharesResponse(success = false)

    override suspend fun revokeShare(
        itemId: String,
        username: String,
    ): com.jotty.android.data.api.ItemSharesResponse =
        com.jotty.android.data.api.ItemSharesResponse(success = false)

    override suspend fun uploadAttachment(
        itemUuid: String,
        file: okhttp3.MultipartBody.Part,
    ): com.jotty.android.data.api.ApiResponse<com.jotty.android.data.api.AttachmentFile> = error("not used")

    override suspend fun deleteAttachment(
        itemUuid: String,
        name: String,
    ): com.jotty.android.data.api.SuccessResponse = com.jotty.android.data.api.SuccessResponse(true)

    override suspend fun getRelations(itemId: String): com.jotty.android.data.api.RelationsResponse =
        com.jotty.android.data.api.RelationsResponse()
}
