package com.mujassir.daura.core.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.data.db.DauraDatabase
import com.mujassir.daura.core.data.db.PrayerDayEntity
import com.mujassir.daura.core.data.db.TasbeehEntity
import com.mujassir.daura.core.data.family.FakeService
import com.mujassir.daura.core.data.family.Phone
import com.mujassir.daura.core.data.json.key
import com.mujassir.daura.core.data.people.Who
import com.mujassir.daura.core.data.prayer.Dhikr
import com.mujassir.daura.core.data.prayer.TasbeehHistory
import com.mujassir.daura.core.data.prayer.TasbeehLog
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Counting tasbeeh: rounds, going on to the next dhikr, taking back, and each person's own days. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class TasbeehLogTest {
    private val service = FakeService()
    private val phone = Phone(service).start()
    private val log = TasbeehLog(phone.db.prayers(), phone.settings)
    private val day = LocalDate.parse("2026-12-29")
    private val me = Who.MYSELF

    @After fun stop() { phone.stop(); service.server.close() }

    private fun history(person: String = me): TasbeehHistory = runBlocking { log.history(person).first() }
    private fun chosen(person: String = me): Dhikr = runBlocking { log.chosen(person).first() }
    private fun add(times: Int, person: String = me, on: LocalDate = day) = runBlocking { repeat(times) { log.add(person, on) } }

    @Test fun `the dhikr after salah go on by themselves`() {
        add(33)
        assertEquals(Dhikr.Alhamdulillah, chosen())
        add(33)
        assertEquals(Dhikr.AllahuAkbar, chosen())
        add(34)
        assertEquals(Dhikr.SubhanAllah, chosen())
        assertEquals(listOf(33, 33, 34), listOf(Dhikr.SubhanAllah, Dhikr.Alhamdulillah, Dhikr.AllahuAkbar).map { history().count(it, day) })
        assertEquals(100, history().total(day))
        assertEquals(3, history().rounds(day))
    }

    @Test fun rounds() {
        assertEquals(listOf(0, 1, 32, 0, 1, 0), listOf(0, 1, 32, 33, 34, 66).map(Dhikr.SubhanAllah::inRound))
        assertEquals(listOf(0, 0, 1, 2), listOf(0, 32, 33, 66).map(Dhikr.SubhanAllah::rounds))
        assertEquals(250, Dhikr.Free.inRound(250))
        assertEquals(0, Dhikr.Free.rounds(250))
    }

    @Test fun `undo goes back to the full round, and stops at zero`() = runBlocking {
        log.undo(me, day)
        assertEquals(0, history().total(day))
        add(33)
        assertEquals(Dhikr.SubhanAllah, log.undoes(me).first())
        log.undo(me, day)
        assertEquals(Dhikr.SubhanAllah, chosen())
        assertEquals(32, history().count(Dhikr.SubhanAllah, day))
        assertEquals(0, history().count(Dhikr.Alhamdulillah, day))
        // Choosing another forgets what was counted last.
        log.choose(me, Dhikr.Free)
        log.undo(me, day)
        assertEquals(32, history().total(day))
    }

    @Test fun `reset clears only the chosen dhikr`() = runBlocking {
        add(38)
        log.reset(me, day)
        assertEquals(0, history().count(Dhikr.Alhamdulillah, day))
        assertEquals(33, history().count(Dhikr.SubhanAllah, day))
    }

    @Test fun `the free counter has no end`() = runBlocking {
        log.choose(me, Dhikr.Free)
        add(150)
        assertEquals(Dhikr.Free, chosen())
        assertEquals(150, history().count(Dhikr.Free, day))
    }

    @Test fun `each person and day apart, and a removed child is forgotten`() = runBlocking {
        val child = phone.child("Aisha")
        add(3)
        add(1, on = day.minusDays(1))
        add(34, child.id.key)
        assertEquals(3, history().total(day))
        assertEquals(1, history().total(day.minusDays(1)))
        assertEquals(34, history(child.id.key).total(day))
        phone.people.remove(child)
        withTimeout(5_000) { while (history(child.id.key).total(day) > 0) delay(10) }
        assertEquals(Dhikr.SubhanAllah, chosen(child.id.key))
        assertEquals(3, history().total(day))
    }

    /** Whoever updates keeps their prayers. */
    @Test fun `a database of version 1 is taken over`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = context.getDatabasePath("old.db").also { it.parentFile!!.mkdirs() }
        val schema = Json.parseToJsonElement(File("schemas/com.mujassir.daura.core.data.db.DauraDatabase/1.json").readText()).jsonObject["database"]!!.jsonObject
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            for (entity in schema["entities"]!!.jsonArray.map { it.jsonObject }) {
                val table = entity["tableName"]!!.jsonPrimitive.content
                val made = listOf(entity) + entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
                for (one in made) old.execSQL(one["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
            for (query in schema["setupQueries"]!!.jsonArray) old.execSQL(query.jsonPrimitive.content)
            old.execSQL("INSERT INTO prayer_log VALUES ('myself', '2026-12-28', 'fajr,isha')")
            old.version = 1
        }
        val db = Room.databaseBuilder(context, DauraDatabase::class.java, "old.db").build()
        assertEquals(PrayerDayEntity(me, "2026-12-28", "fajr,isha"), db.prayers().day(me, "2026-12-28"))
        db.prayers().put(TasbeehEntity(me, "2026-12-29", "free", 7))
        assertEquals(7, db.prayers().tasbeeh(me, "2026-12-29", "free"))
        db.close()
    }

    @Test fun `the same dhikr as in the iPhone app`() {
        val ios = File("../../../ios/Daura/TasbeehLog.swift").readText()
        val listed = Regex("""Dhikr\(id: "([^"]*)", title: "([^"]*)",\s*arabic: "([^"]*)",\s*meaning: "([^"]*)",\s*source: "([^"]*)", target: (\d+)(?:, next: "([^"]*)")?\)""").findAll(ios)
            .map { it.groupValues.drop(1) }.toList()
        assertEquals(listed, Dhikr.entries.filter { it != Dhikr.Free }.map { listOf(it.id, it.title, it.arabic, it.meaning, it.source, "${it.target}", it.next?.id.orEmpty()) })
    }
}
