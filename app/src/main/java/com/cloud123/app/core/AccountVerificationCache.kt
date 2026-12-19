package com.cloud123.app.core

import android.content.Context
import com.cloud123.app.auth.AuthState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Keeps observing logout/expiry even when AppRoot removes AccountDataGate before auth.logout(). */
internal object AccountVerificationCache {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val observed = mutableMapOf<CloudProvider, StateFlow<AuthState>>()
    private val observers = mutableMapOf<CloudProvider, Job>()

    @Synchronized fun observe(context: Context, states: StateFlow<AuthState>) =
        observe(context, CloudProvider.CLOUD123, states)

    @Synchronized fun observe(context: Context, provider: CloudProvider, states: StateFlow<AuthState>) {
        if (observed[provider] === states && observers[provider]?.isActive == true) return
        observers[provider]?.cancel()
        observed[provider] = states
        val app = context.applicationContext
        observers[provider] = scope.launch {
            states.collect {
                try {
                    // Resolve the current state inside the storage lock, rather than clearing
                    // from an old queued LoggedOut emission after another login has completed.
                    AccountStorage.discardUnmatchedVerification(app, provider) {
                        (states.value as? AuthState.LoggedIn)?.session
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // An unreadable cache cannot authorize startup. Never fail login/logout
                    // because of this optional acceleration, and never log credentials here.
                }
            }
        }
    }
}
