package com.mujassir.daura.feature.practice

import android.content.Context
import android.util.AtomicFile
import com.mujassir.daura.core.audio.HifzDrillPlan
import com.mujassir.daura.core.data.db.AppScope
import com.mujassir.daura.core.data.json.DauraJson
import com.mujassir.daura.core.data.json.InstantSerializer
import com.mujassir.daura.core.data.json.UuidSerializer
import com.mujassir.daura.core.data.lessons.WordLevel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer

/** One Hifz drill, and how each word went on the listener's turns. */
@Serializable
data class DrillRecord(
    @Serializable(UuidSerializer::class) val id: UUID = UUID.randomUUID(), @Serializable(InstantSerializer::class) val date: Instant = Instant.now(),
    val surah: Int, val times: Int, val turns: List<Turn> = emptyList(),
) {
    /** [round]: which time, from 1. [count]: how many words the ayah has. [levels]: those heard or left out, by their place in it; a word not reached in time is missing. */
    @Serializable data class Turn(val ayah: Int, val round: Int, val count: Int, val levels: Map<Int, WordLevel>)

    val ayat get() = turns.map { it.ayah }.distinct().sorted()

    /** The share of the words that were right; nearly right counts as half. */
    val score: Double get() {
        val levels = turns.flatMap { it.levels.values }
        return if (levels.isEmpty()) 0.0 else levels.sumOf { if (it.isRight) 1.0 else if (it == WordLevel.Maybe) 0.5 else 0.0 } / levels.size
    }

    /** With what was heard. [isSame]: the turn goes on, as after a pause. */
    fun with(heard: Map<Int, WordLevel>, count: Int, ayah: Int, round: Int, isSame: Boolean): DrillRecord {
        val last = turns.lastOrNull()?.takeIf { isSame && it.ayah == ayah && it.round == round }
        return copy(turns = if (last != null) turns.dropLast(1) + last.copy(levels = last.levels + heard) else turns + Turn(ayah, round, count, heard))
    }
}

/** The Hifz drills done so far, the newest first, on this phone only. The voice itself is not kept. Everything on the main thread. */
@Singleton
class DrillLog internal constructor(private val scope: CoroutineScope, place: File) {
    @Inject constructor(@ApplicationContext context: Context, @AppScope scope: CoroutineScope) : this(scope, File(context.filesDir, "hifz-drills.json"))

    private val file = AtomicFile(place)
    private val list = ListSerializer(DrillRecord.serializer())
    private val writing = Mutex()
    private val _records = MutableStateFlow(
        try { DauraJson.decodeFromString(list, file.readFully().decodeToString()) } catch (_: IOException) { emptyList() } catch (_: SerializationException) { emptyList() },
    )
    val records: StateFlow<List<DrillRecord>> = _records

    /** The drill that is going on. It is written down once something was heard. */
    private var now: DrillRecord? = null
    private var turn = 0
    private var lastTurn = -1

    fun begin(drill: HifzDrillPlan) { now = DrillRecord(surah = drill.surah, times = drill.times); nextTurn() }

    /** What is heard from now on is another turn, even at the same ayah. */
    fun nextTurn() { turn++ }

    fun heard(levels: Map<Int, WordLevel>, count: Int, drill: HifzDrillPlan) {
        val record = now?.takeIf { it.surah == drill.surah }?.with(levels, count, drill.ayah, drill.round, lastTurn == turn) ?: return
        lastTurn = turn
        now = record
        _records.update { all -> (listOf(record) + all.filter { it.id != record.id }).take(MOST) }
        save()
    }

    fun delete(id: UUID) {
        _records.update { all -> all.filter { it.id != id } }
        if (now?.id == id) { now = now?.copy(turns = emptyList()); nextTurn() }
        save()
    }

    private fun save() {
        scope.launch(Dispatchers.IO) {
            writing.withLock {
                val stream = try { file.startWrite() } catch (_: IOException) { return@withLock }
                try { stream.write(DauraJson.encodeToString(list, _records.value).encodeToByteArray()); file.finishWrite(stream) } catch (_: IOException) { file.failWrite(stream) }
            }
        }
    }

    private companion object { const val MOST = 100 }
}
