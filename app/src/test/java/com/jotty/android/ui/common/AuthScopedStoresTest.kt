package com.jotty.android.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthScopedStoresTest {
    private class Tracked : ViewModel() {
        var cleared = false

        override fun onCleared() {
            cleared = true
        }
    }

    private val created = mutableListOf<AuthScopedStores>()

    private fun stores() = AuthScopedStores().also { created += it }

    @After
    fun tearDown() {
        created.forEach { it.onCleared() }
    }

    private fun AuthScopedStores.tracked(key: String): Tracked {
        val store = storeFor(key)
        val owner =
            object : ViewModelStoreOwner {
                override val viewModelStore = store
            }
        return ViewModelProvider.create(
            owner,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = Tracked() as T
            },
        )[Tracked::class.java]
    }

    @Test
    fun keyChange_clearsTheOldStore() {
        val stores = stores()
        val old = stores.tracked("instance|old-key")
        val new = stores.tracked("instance|new-key")
        AuthScopedStores.retainOnlyEverywhere("instance|new-key")

        assertTrue(old.cleared)
        assertFalse(new.cleared)
        assertSame(new, stores.tracked("instance|new-key"))
    }

    @Test
    fun keyChange_clearsDestinationsThatAreNotOnScreen() {
        // The key is edited in Manage instances: Notes and Checklists are not composed and
        // have not asked for a store with the new key yet.
        val notes = stores()
        val checklists = stores()
        val oldNotes = notes.tracked("instance|old-key")
        val oldChecklists = checklists.tracked("instance|old-key")
        AuthScopedStores.retainOnlyEverywhere("instance|new-key")

        assertTrue(oldNotes.cleared)
        assertTrue(oldChecklists.cleared)
    }

    @Test
    fun sameKey_keepsTheStore() {
        // Configuration change or returning to the destination: the key is still current.
        val stores = stores()
        val vm = stores.tracked("instance|key")
        AuthScopedStores.retainOnlyEverywhere("instance|key")

        assertFalse(vm.cleared)
        assertSame(vm, stores.tracked("instance|key"))
    }

    @Test
    fun poppedDestination_clearsItsStoresAndIsForgotten() {
        val stores = AuthScopedStores()
        val vm = stores.tracked("instance|key")
        stores.onCleared()
        assertTrue(vm.cleared)

        // No longer registered: a later key change must not touch it (or leak it).
        val later = stores.tracked("instance|key")
        AuthScopedStores.retainOnlyEverywhere("instance|other")
        assertFalse(later.cleared)
        stores.onCleared()
    }
}
