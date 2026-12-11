package com.jotty.android.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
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

    private val parent =
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }

    private fun AuthScopedStores.tracked(key: String): Tracked =
        ViewModelProvider.create(
            ownerFor(key, parent),
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = Tracked() as T
            },
        )[Tracked::class.java]

    @Test
    fun keyChange_clearsTheOldStore() {
        val stores = AuthScopedStores()
        val old = stores.tracked("instance|old-key")
        val new = stores.tracked("instance|new-key")
        stores.clearIfReplaced("instance|old-key")

        assertTrue(old.cleared)
        assertFalse(new.cleared)
    }

    @Test
    fun sameKeyLeavingComposition_keepsTheStore() {
        // Configuration change: the content is disposed but the key is still current.
        val stores = AuthScopedStores()
        val vm = stores.tracked("instance|key")
        stores.clearIfReplaced("instance|key")

        assertFalse(vm.cleared)
        assertSame(vm, stores.tracked("instance|key"))
    }
}
