package com.jotty.android.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Gives [content] its own ViewModel store for [scopeKey] (instance id plus server URL, API key
 * and custom headers), so ViewModels built with another instance or key (offline repositories,
 * their sync loops, detail screens) are never reused. [CloseStaleAuthScopesEffect] clears the
 * stores of every other key. A configuration change keeps the store, like any ViewModel.
 */
@Composable
fun AuthScopedViewModels(
    scopeKey: String,
    content: @Composable () -> Unit,
) {
    val parent = checkNotNull(LocalViewModelStoreOwner.current) { "No ViewModelStoreOwner" }
    val holder: AuthScopedStores = viewModel(viewModelStoreOwner = parent) { AuthScopedStores() }
    val store = holder.storeFor(scopeKey)
    // Built per composition: the holder outlives a configuration change, so it must not keep
    // the parent (a navigation entry that holds the old Activity).
    val owner = remember(store, parent) { ScopedOwner(store, parent) }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { content() }
}

/**
 * Clears the ViewModels of every [AuthScopedViewModels] scope whose key is not [scopeKey],
 * including those of destinations that are not on screen (the key is edited in Manage
 * instances while Checklists and Notes sit on the back stack or in a saved tab). Call once,
 * above the navigation host.
 */
@Composable
fun CloseStaleAuthScopesEffect(scopeKey: String) {
    LaunchedEffect(scopeKey) { AuthScopedStores.retainOnlyEverywhere(scopeKey) }
}

/** One per destination (lives in its ViewModel store). Main thread only. Visible for tests. */
internal class AuthScopedStores : ViewModel() {
    private val stores = mutableMapOf<String, ViewModelStore>()

    init {
        live += this
    }

    fun storeFor(key: String): ViewModelStore = stores.getOrPut(key) { ViewModelStore() }

    fun retainOnly(key: String) {
        val stale = stores.keys.filter { it != key }
        stale.forEach { stores.remove(it)?.clear() }
    }

    public override fun onCleared() {
        live -= this
        stores.values.forEach { it.clear() }
        stores.clear()
    }

    companion object {
        private val live = mutableSetOf<AuthScopedStores>()

        fun retainOnlyEverywhere(key: String) {
            live.toList().forEach { it.retainOnly(key) }
        }
    }
}

private class ScopedOwner(
    override val viewModelStore: ViewModelStore,
    private val parent: ViewModelStoreOwner,
) : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory
        get() =
            (parent as? HasDefaultViewModelProviderFactory)?.defaultViewModelProviderFactory
                ?: ViewModelProvider.NewInstanceFactory()

    override val defaultViewModelCreationExtras: CreationExtras
        get() =
            (parent as? HasDefaultViewModelProviderFactory)?.defaultViewModelCreationExtras
                ?: CreationExtras.Empty
}
