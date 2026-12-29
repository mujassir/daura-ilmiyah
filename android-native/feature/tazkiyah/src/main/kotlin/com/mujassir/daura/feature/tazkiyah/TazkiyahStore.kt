package com.mujassir.daura.feature.tazkiyah

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.mujassir.daura.core.data.AppStart
import com.mujassir.daura.core.data.db.AppScope
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.setting
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * What a person wrote in Self Tazkiyah: one file on this phone. It is in the folder that Android leaves out of the backup, and
 * not in the database whose documents the family syncs. It belongs to Myself; a child's profile or phone never opens it.
 */
@Singleton
class TazkiyahStore @Inject constructor(@ApplicationContext private val context: Context, private val settings: AppSettings, @AppScope private val scope: CoroutineScope) : AppStart {
    data class State(
        val record: TazkiyahRecord = TazkiyahRecord(),
        /** The file was read. Until then nothing is saved, so that what is in it is never lost. */
        val isOpen: Boolean = false,
        val problem: String? = null,
    )

    private val file = AtomicFile(File(File(context.noBackupFilesDir, "Tazkiyah"), "record.json"))
    private val lock = Mutex()
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /** Opened with the screen lock, until the app leaves the screen. */
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked
    /** The phone's own prompt covers the app: that is not leaving it. */
    internal var isChecking = false
    val hasLock get() = settings[LOCK]
    fun unlock() { _unlocked.value = true }
    fun useLock(on: Boolean) { settings[LOCK] = on }
    override fun onBackground() { if (!isChecking) _unlocked.value = false }

    /** Reads the file. Safe to call again and again. */
    suspend fun open() = lock.withLock {
        if (_state.value.isOpen) return@withLock
        _state.value = withContext(Dispatchers.IO) {
            try {
                if (file.baseFile.exists()) State(json.decodeFromString(TazkiyahRecord.serializer(), file.readFully().decodeToString()), true) else State(isOpen = true)
            } catch (error: IOException) {
                Log.w("Tazkiyah", "The file cannot be read: ${error.javaClass.simpleName}")
                State(problem = "Your notes could not be read. Please try again.")
            } catch (_: SerializationException) {
                // Never written over. What is in it is not logged.
                State(problem = "Your notes could not be read. They are still on this phone.")
            } catch (_: IllegalArgumentException) {
                State(problem = "Your notes could not be read. They are still on this phone.")
            }
        }
    }

    fun change(edit: (TazkiyahRecord) -> TazkiyahRecord) {
        if (!_state.value.isOpen) return
        _state.update { it.copy(record = edit(it.record)) }
        scope.launch { save() }
    }

    /** Writes what is there now, so of several changes the last one always stays. */
    private suspend fun save() = lock.withLock {
        val record = _state.value.record
        val saved = withContext(Dispatchers.IO) {
            var stream: java.io.FileOutputStream? = null
            try {
                file.baseFile.parentFile?.mkdirs()
                stream = file.startWrite()
                stream.write(json.encodeToString(TazkiyahRecord.serializer(), record).encodeToByteArray())
                file.finishWrite(stream)
                true
            } catch (_: IOException) {
                file.failWrite(stream)
                false
            }
        }
        _state.update { it.copy(problem = if (saved) null else "Your last change could not be saved. Check that your phone has free space.") }
    }

    /** Everything goes, also a file that could not be read. */
    suspend fun deleteAll() = lock.withLock {
        withContext(Dispatchers.IO) { file.delete() }
        _state.value = if (file.baseFile.exists()) _state.value.copy(problem = "Your notes could not be deleted. Please try again.") else State(isOpen = true)
    }

    internal companion object {
        val LOCK = setting("tazkiyah.lock", false)
        val json = Json { ignoreUnknownKeys = true }
    }
}
