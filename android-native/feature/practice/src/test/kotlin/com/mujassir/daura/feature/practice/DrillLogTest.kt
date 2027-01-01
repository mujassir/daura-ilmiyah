package com.mujassir.daura.feature.practice

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.audio.HifzDrillPlan
import com.mujassir.daura.core.data.lessons.WordLevel
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class DrillLogTest {
    private val scope = CoroutineScope(Dispatchers.Default)
    private val file = File(ApplicationProvider.getApplicationContext<Application>().cacheDir, "drills-${System.nanoTime()}.json")
    private val drill = HifzDrillPlan.of(112, 4, times = 2).advanced()
    private val ok = mapOf(0 to WordLevel.Ok, 1 to WordLevel.Maybe)

    private fun log() = DrillLog(scope, file)
    private fun written(done: (List<DrillRecord>) -> Boolean) { val end = System.nanoTime() + 5_000_000_000; while (!done(log().records.value)) { check(System.nanoTime() < end) { "Not written" }; Thread.sleep(20) } }

    @Test fun `a drill is one record, written down once something was heard`() {
        val log = log()
        log.begin(drill)
        assertTrue(log.records.value.isEmpty())
        log.heard(ok, 4, drill)
        // After a pause the same turn goes on.
        log.heard(mapOf(2 to WordLevel.Likely), 4, drill)
        log.nextTurn()
        log.heard(ok, 4, drill.advanced().advanced())
        val record = log.records.value.single()
        assertEquals(listOf(1 to 1, 1 to 2), record.turns.map { it.ayah to it.round })
        assertEquals(3, record.turns[0].levels.size)
        // Two right, two nearly right, one missed.
        assertEquals(0.6, record.score, 0.001)
        written { it.singleOrNull()?.turns == record.turns }
        log.begin(drill)
        log.heard(ok, 4, drill)
        assertEquals(2, log.records.value.size)
        log.delete(record.id)
        written { it.size == 1 && it.single().id != record.id }
    }

    @Test fun `a round with one ayah is a turn each time`() {
        val log = log()
        val one = HifzDrillPlan.of(112, 4, listOf(1), times = 1).advanced()
        log.begin(one)
        repeat(3) { log.nextTurn(); log.heard(ok, 4, one) }
        assertEquals(3, log.records.value.single().turns.size)
    }

    @Test fun `the last hundred are kept`() {
        val log = log()
        repeat(103) { log.begin(drill); log.heard(ok, 4, drill) }
        assertEquals(100, log.records.value.size)
    }

    @Test fun `its report`() {
        val record = DrillRecord(surah = 112, times = 2).with(ok, 2, 1, 1, false).with(mapOf(0 to WordLevel.Ok), 2, 2, 1, false)
        val report = PracticeReport.of(record, "Al-Ikhlas", List(4) { listOf("a", "b") }) { _, words -> words }
        assertEquals("2 turns heard", report.headline)
        assertEquals("Ayat 1–2", report.ayat)
        assertEquals(listOf("2 of 3 words correct"), report.lines)
        assertEquals(listOf("Ayah 1 · Turn 1 of 2", "Ayah 2 · Turn 1 of 2"), report.rows.map { it.note })
        assertEquals(PracticeReport.Outcome.Partial, report.outcomes.last().second)
    }
}
