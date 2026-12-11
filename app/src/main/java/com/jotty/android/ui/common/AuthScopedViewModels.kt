package com.jotty.android.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
 * and custom headers). When the key changes, the previous store is cleared, so ViewModels built
 * with the old instance or key (offline repositories, their sync loops, detail screens) are
 * closed instead of living on next to the new ones until the destination is popped. A
 * configuration change keeps the store, like any ViewModel.
 */
@Composable
fun AuthScopedViewModels(
    scopeKey: String,
    content: @Composable () -> Unit,
) {
    val parent = checkNotNull(LocalViewModelStoreOwner.current) { "No ViewModelStoreOwner" }
    val holder: AuthScopedStores = viewModel(viewModelStoreOwner = parent) { AuthScopedStores() }
    val owner = holder.ownerFor(scopeKey, parent)
    DisposableEffect(holder, scopeKey) {
        onDispose { holder.clearIfReplaced(scopeKey) }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { content() }
}

/** Visible for tests. */
internal class AuthScopedStores : ViewModel() {
    private var currentKey: String? = null
    private val owners = mutableMapOf<String, ViewModelStoreOwner>()

    fun ownerFor(
        key: String,
        parent: ViewModelStoreOwner,
    ): ViewModelStoreOwner {
        currentKey = key
        return owners.getOrPut(key) { ScopedOwner(parent) }
    }

    /** Called when the content for [key] leaves composition: keep it only if still current. */
    fun clearIfReplaced(key: String) {
        if (key == currentKey) return
        owners.remove(key)?.viewModelStore?.clear()
    }

    override fun onCleared() {
        owners.values.forEach { it.viewModelStore.clear() }
        owners.clear()
    }

    private class ScopedOwner(
        private val parent: ViewModelStoreOwner,
    ) : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
        override val viewModelStore = ViewModelStore()

        override val defaultViewModelProviderFactory: ViewModelProvider.Factory
            get() =
                (parent as? HasDefaultViewModelProviderFactory)?.defaultViewModelProviderFactory
                    ?: ViewModelProvider.NewInstanceFactory()

        override val defaultViewModelCreationExtras: CreationExtras
            get() =
                (parent as? HasDefaultViewModelProviderFactory)?.defaultViewModelCreationExtras
                    ?: CreationExtras.Empty
    }
}
