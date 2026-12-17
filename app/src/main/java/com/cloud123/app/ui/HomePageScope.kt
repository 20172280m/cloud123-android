package com.cloud123.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Keep preloaded pages composed without letting an invisible page consume system Back. */
private class HomePageOwner : LifecycleOwner {
    val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry

    fun update(parent: Lifecycle.State, active: Boolean) {
        if (registry.currentState == Lifecycle.State.DESTROYED) return
        registry.currentState = if (active) parent else minOf(parent, Lifecycle.State.CREATED)
    }
}

@Composable
internal fun HomePageScope(active: Boolean, content: @Composable () -> Unit) {
    val parent = LocalLifecycleOwner.current
    val owner = remember(parent) { HomePageOwner() }
    DisposableEffect(owner) {
        onDispose {
            if (owner.registry.currentState != Lifecycle.State.INITIALIZED) {
                owner.registry.currentState = Lifecycle.State.DESTROYED
            }
        }
    }
    DisposableEffect(parent, owner, active) {
        val observer = LifecycleEventObserver { _, _ -> owner.update(parent.lifecycle.currentState, active) }
        parent.lifecycle.addObserver(observer)
        owner.update(parent.lifecycle.currentState, active)
        onDispose { parent.lifecycle.removeObserver(observer) }
    }
    CompositionLocalProvider(LocalLifecycleOwner provides owner, content = content)
}
