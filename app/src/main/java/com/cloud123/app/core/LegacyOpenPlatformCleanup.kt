package com.cloud123.app.core

import android.content.Context
import androidx.work.Operation
import androidx.work.WorkManager
import java.io.File
import java.security.KeyStore
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Remove saved tokens and renewal work left by older releases; this does not retain an authorization path. */
object LegacyOpenPlatformCleanup {
    fun run(context: Context) {
        val app = context.applicationContext
        val marker = app.getSharedPreferences("cloud123_migrations", Context.MODE_PRIVATE)
        if (marker.getBoolean(MIGRATION_KEY, false)) return

        try {
            val work = WorkManager.getInstance(app)
            val operations = mutableListOf<Operation>()
            val prefsDir = File(app.applicationInfo.dataDir, "shared_prefs")
            val prefFiles = if (prefsDir.exists()) {
                prefsDir.listFiles() ?: error("Could not inspect legacy authorization preferences")
            } else {
                emptyArray()
            }
            prefFiles
                .filter { it.isFile && it.name.startsWith(PREF_PREFIX) && it.name.endsWith(".xml") }
                .forEach { file ->
                    val name = file.name.removeSuffix(".xml")
                    val owner = name.removePrefix(PREF_PREFIX)
                    operations += work.cancelUniqueWork("cloud123-open-platform-renew-$owner")
                    check(app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()) {
                        "Could not clear a legacy authorization preference file"
                    }
                }

            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val aliases = mutableListOf<String>()
            val entries = keys.aliases()
            while (entries.hasMoreElements()) aliases += entries.nextElement()
            aliases.filter { it.startsWith(KEY_PREFIX) }.forEach(keys::deleteEntry)

            if (operations.isEmpty()) {
                if (!marker.edit().putBoolean(MIGRATION_KEY, true).commit()) {
                    throw IllegalStateException("Could not persist legacy cleanup state")
                }
                return
            }

            // WorkManager cancellation is asynchronous. Commit the marker only after every cancellation
            // succeeds, so a process exit or database error causes the next launch to retry.
            val remaining = AtomicInteger(operations.size)
            val failed = AtomicBoolean(false)
            val finishIfReady = {
                if (remaining.decrementAndGet() == 0 && !failed.get()) {
                    if (!marker.edit().putBoolean(MIGRATION_KEY, true).commit()) failed.set(true)
                }
            }
            operations.forEach { operation ->
                operation.result.addListener(
                    {
                        try {
                            operation.result.get()
                        } catch (_: Exception) {
                            failed.set(true)
                        } finally {
                            finishIfReady()
                        }
                    },
                    DIRECT_EXECUTOR,
                )
            }
        } catch (_: Exception) {
            // Retry on next launch if saved credentials or scheduled work could not be removed.
        }
    }

    private const val MIGRATION_KEY = "open_platform_removed_v1"
    private const val PREF_PREFIX = "cloud123_open_platform_account_"
    private const val KEY_PREFIX = "cloud123-open-platform-v1-"
    private val DIRECT_EXECUTOR = Executor { command -> command.run() }
}
