package com.mujassir.daura.core.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.data.db.DauraDatabase
import com.mujassir.daura.core.data.db.PrayerDayEntity
import com.mujassir.daura.core.data.family.FakeService
import com.mujassir.daura.core.data.family.Phone
import com.mujassir.daura.core.data.json.key
import com.mujassir.daura.core.data.people.Who
import com.mujassir.daura.core.data.prayer.Azkar
import com.mujassir.daura.core.data.prayer.Dhikr
import com.mujassir.daura.core.data.prayer.PrayerKind
import com.mujassir.daura.core.data.prayer.TasbeehHistory
import com.mujassir.daura.core.data.prayer.TasbeehItem
import com.mujassir.daura.core.data.prayer.TasbeehLog
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ticking tasbeeh: after each salah and once a day, each person's own days, and the counts from before there were ticks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class TasbeehLogTest {
    private val service = FakeService()
    private val phone = Phone(service).start()
    private val log = TasbeehLog(phone.db.prayers(), phone.settings)
    private val day = LocalDate.parse("2026-12-29")
    private val me = Who.MYSELF
    private val fajr = TasbeehItem.AfterSalah(PrayerKind.Fajr)

    @After fun stop() { phone.stop(); service.server.close() }

    private fun history(person: String = me): TasbeehHistory = runBlocking { log.history(person).first() }

    @Test fun `the dhikr`() {
        assertEquals(listOf(33, 33, 34), Dhikr.afterSalah.map { it.target })
        assertEquals(listOf("bihamdihi", "istighfar", "tahlil"), Dhikr.daily.map { it.id })
        assertEquals(listOf(100, 100, 100), Dhikr.daily.map { it.target })
        assertEquals("لَا إِلَهَ إِلَّا اللَّهُ", Dhikr.Tahlil.opening)
        assertEquals(Dhikr.Istighfar.arabic, Dhikr.Istighfar.opening)
    }

    @Test fun `ticking and taking back`() = runBlocking {
        log.toggle(me, fajr, day)
        log.toggle(me, TasbeehItem.AfterSalah(PrayerKind.Isha), day)
        log.toggle(me, TasbeehItem.Daily(Dhikr.Istighfar), day)
        assertTrue(history().isTicked(PrayerKind.Fajr, day))
        assertFalse(history().isTicked(PrayerKind.Asr, day))
        assertEquals(2 to 1, history().salah(day) to history().daily(day))
        log.toggle(me, fajr, day)
        assertFalse(history().isTicked(PrayerKind.Fajr, day))
        assertEquals(1, history().salah(day))
    }

    @Test fun `quick taps never see the same state`() = runBlocking {
        List(21) { launch { log.toggle(me, fajr, day) } }.forEach { it.join() }
        assertTrue(history().isTicked(PrayerKind.Fajr, day))
    }

    @Test fun `each person and day apart, and a removed child is forgotten`() = runBlocking {
        val child = phone.child("Aisha")
        log.toggle(me, fajr, day)
        log.toggle(child.id.key, TasbeehItem.AfterSalah(PrayerKind.Asr), day)
        assertEquals(1, history(child.id.key).salah(day))
        assertFalse(history().isTicked(PrayerKind.Asr, day))
        assertEquals(0, history().salah(day.minusDays(1)))
        phone.people.remove(child)
        withTimeout(5_000) { while (history(child.id.key).salah(day) > 0) delay(10) }
        assertEquals(1, history().salah(day))
    }

    /** A database as [version] of the app left it, filled by [fill] and opened by this one. */
    private fun takenOver(version: Int, fill: (SQLiteDatabase) -> Unit): DauraDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = context.getDatabasePath("old$version.db").also { it.parentFile!!.mkdirs() }
        val schema = Json.parseToJsonElement(File("schemas/com.mujassir.daura.core.data.db.DauraDatabase/$version.json").readText()).jsonObject["database"]!!.jsonObject
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            for (entity in schema["entities"]!!.jsonArray.map { it.jsonObject }) {
                val table = entity["tableName"]!!.jsonPrimitive.content
                val made = listOf(entity) + entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
                for (one in made) old.execSQL(one["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
            for (query in schema["setupQueries"]!!.jsonArray) old.execSQL(query.jsonPrimitive.content)
            fill(old)
            old.version = version
        }
        return Room.databaseBuilder(context, DauraDatabase::class.java, "old$version.db").build()
    }

    /** Whoever updates keeps their prayers. */
    @Test fun `a database of version 1 is taken over`() = runBlocking {
        val db = takenOver(1) { it.execSQL("INSERT INTO prayer_log VALUES ('myself', '2026-12-28', 'fajr,isha')") }
        assertEquals(PrayerDayEntity(me, "2026-12-28", "fajr,isha"), db.prayers().day(me, "2026-12-28"))
        TasbeehLog(db.prayers(), phone.settings).toggle(me, fajr, day)
        assertEquals(1, TasbeehLog(db.prayers(), phone.settings).history(me).first().salah(day))
        db.close()
    }

    @Test fun `full counts become ticks`() = runBlocking {
        val db = takenOver(2) { old ->
            for ((person, dhikr, count) in listOf(
                Triple(me, "istighfar", 100), Triple(me, "tahlil", 99), Triple(me, "subhanallah", 330), Triple(me, "free", 500), Triple("child", "bihamdihi", 210),
            )) old.execSQL("INSERT INTO tasbeeh_log VALUES ('$person', '2026-12-29', '$dhikr', $count)")
            old.execSQL("INSERT INTO prayer_log VALUES ('myself', '2026-12-28', 'fajr')")
        }
        val mine = TasbeehLog(db.prayers(), phone.settings).history(me).first()
        assertTrue(mine.isTicked(Dhikr.Istighfar, day))
        assertEquals(0 to 1, mine.salah(day) to mine.daily(day))
        assertTrue(TasbeehLog(db.prayers(), phone.settings).history("child").first().isTicked(Dhikr.BiHamdihi, day))
        assertEquals(PrayerDayEntity(me, "2026-12-28", "fajr"), db.prayers().day(me, "2026-12-28"))
        db.prayers().deleteAll("child")
        db.openHelper.readableDatabase.query("SELECT (SELECT count(*) FROM tasbeeh_log WHERE person = 'child') + (SELECT count(*) FROM tasbeeh_ticks WHERE person = 'child')").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.close()
    }

    @Test fun `morning and evening azkar are ticked apart`() {
        val evening = TasbeehItem.Dua(Azkar.Evening, "protection")
        runBlocking { log.toggle(me, evening, day); log.toggle(me, TasbeehItem.Dua(Azkar.Evening, "evening"), day) }
        assertTrue(history().isTicked(evening, day))
        assertFalse(history().isTicked(TasbeehItem.Dua(Azkar.Morning, "protection"), day))
        assertEquals(2, history().azkar(Azkar.Evening, day))
        assertEquals(0, history().azkar(Azkar.Morning, day))
        assertEquals(0, history().azkar(Azkar.Evening, day.plusDays(1)))
        // They are not counted with the others.
        assertEquals(0, history().salah(day) + history().daily(day))
    }

    @Test fun `duas are added to the morning and removed, for each person apart`() = runBlocking {
        val child = phone.child("Aisha")
        val morning = TasbeehItem.Dua(Azkar.Morning, "protection")
        log.toggle(me, morning, day)
        log.choose(me, Azkar.Morning, "protection", isIn = false)
        log.choose(me, Azkar.Morning, "waking", isIn = true)
        assertEquals(Azkar.Morning.duas.toSet() - "protection" + "waking", history().duas(Azkar.Morning).toSet())
        assertEquals(Azkar.Evening.duas, history().duas(Azkar.Evening))
        assertEquals(Azkar.Morning.duas, history(child.id.key).duas(Azkar.Morning))
        // A tick counts only while its dua is in the list.
        assertEquals(0, history().azkar(Azkar.Morning, day))
        log.choose(me, Azkar.Morning, "protection", isIn = true)
        assertEquals(1, history().azkar(Azkar.Morning, day))
        // Every one can be removed, and the app's own list comes back.
        for (dua in history().duas(Azkar.Morning)) log.choose(me, Azkar.Morning, dua, isIn = false)
        assertEquals(emptyList<String>(), history().duas(Azkar.Morning))
        log.resetDuas(me, Azkar.Morning)
        assertEquals(Azkar.Morning.duas, history().duas(Azkar.Morning))
        // A removed child's list goes with them.
        log.choose(child.id.key, Azkar.Evening, "waking", isIn = true)
        phone.people.remove(child)
        assertEquals(Azkar.Evening.duas, history(child.id.key).duas(Azkar.Evening))
    }

    @Test fun `the azkar are all in Duas, and the same as in the iPhone app`() {
        val duas = Json.parseToJsonElement(File("../../../ios/Daura/Resources/learn-duas.json").readText()).jsonObject.getValue("duas").jsonArray
            .filter { it.jsonObject.getValue("set").jsonPrimitive.content == Azkar.SET }.map { it.jsonObject.getValue("id").jsonPrimitive.content }
        assertEquals(duas.toSet(), Azkar.entries.flatMap { it.duas }.toSet())
        val ios = File("../../../ios/Daura/TasbeehLog.swift").readText()
        for (azkar in Azkar.entries) assertTrue(azkar.title, azkar.duas.joinToString(", ", "[", "]") { "\"$it\"" } in ios)
    }

    @Test fun `the same dhikr as in the iPhone app`() {
        val ios = File("../../../ios/Daura/TasbeehLog.swift").readText()
        val listed = Regex("""Dhikr\(id: "([^"]*)", title: "([^"]*)",\s*arabic: "([^"]*)",\s*meaning: "([^"]*)",\s*source: "([^"]*)", target: (\d+)\)""").findAll(ios)
            .map { it.groupValues.drop(1) }.toList()
        assertEquals(listed, Dhikr.entries.map { listOf(it.id, it.title, it.arabic, it.meaning, it.source, "${it.target}") })
    }
}
