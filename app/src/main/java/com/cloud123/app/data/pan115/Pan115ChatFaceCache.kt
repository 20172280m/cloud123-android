package com.cloud123.app.data.pan115

import com.cloud123.app.data.BoundedInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Only the small, versioned public catalog is shared. Never store chat attachments here. */
internal class ChatFaceCache<T : Any>(
    private val directory: File,
    private val download: suspend (String) -> ByteArray,
    private val decode: (ByteArray) -> T?,
) {
    private val entries = ConcurrentHashMap<String, T>()
    private val locks = default115Faces.values.associateWith { Mutex() }
    private val parallel = Semaphore(4)

    fun peek(url: String): T? = entries[url]

    suspend fun load(url: String): T? {
        val lock = locks[url] ?: return null
        return lock.withLock {
            peek(url) ?: parallel.withPermit {
                withContext(Dispatchers.IO) {
                    val key = url.substringAfterLast('/').replace('?', '_')
                    val file = File(directory, key)
                    val cached = try {
                        if (file.isFile) file.inputStream().use { decode(BoundedInput.read(it, MAX_BYTES)) } else null
                    } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }
                    val face = cached ?: run {
                        file.delete()
                        val bytes = try {
                            download(url)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) { return@withContext null }
                        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return@withContext null
                        val decoded = decode(bytes) ?: return@withContext null
                        val temp = File(directory, "$key.tmp")
                        try {
                            directory.mkdirs()
                            temp.writeBytes(bytes)
                            temp.renameTo(file)
                        } catch (_: IOException) {
                            // The decoded face still works if the device is short on storage.
                        } finally { temp.delete() }
                        decoded
                    }
                    entries[url] = face
                    face
                }
            }
        }
    }

    companion object { const val MAX_BYTES = 512L * 1024 }
}
