package com.mujassir.daura.core.content.hadith

import android.app.Application
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.data.net.Downloader
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class HadithLibraryTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    /** A file in the form of the real ones. The texts are only for this test. */
    private fun file(books: String, places: String, vararg chapters: List<Any>) = File(context.cacheDir, "books-${System.nanoTime()}.db").also { file ->
        BundledSQLiteDriver().open(file.path).use { db ->
            db.execSQL("CREATE TABLE book(id INTEGER PRIMARY KEY, slug TEXT, en TEXT, ar TEXT, ur TEXT, count INTEGER)")
            db.execSQL("CREATE TABLE chapter(id INTEGER PRIMARY KEY, book INTEGER, number TEXT, en TEXT, ar TEXT, first INTEGER, count INTEGER, span TEXT, data BLOB)")
            db.execSQL("CREATE TABLE place(book INTEGER, label TEXT, hadith INTEGER, PRIMARY KEY(book, label)) WITHOUT ROWID")
            db.execSQL("INSERT INTO book VALUES$books")
            for (chapter in chapters) db.prepare("INSERT INTO chapter VALUES(?, ?, '1', 'Chapter', 'كتاب', ?, ?, '1', ?)").use {
                for (index in 0..3) it.bindLong(index + 1, (chapter[index] as Int).toLong())
                it.bindBlob(5, ByteArrayOutputStream().also { out -> XZOutputStream(out, LZMA2Options()).use { xz -> xz.write((chapter[4] as String).toByteArray()) } }.toByteArray())
                it.step()
            }
            db.execSQL("INSERT INTO place VALUES$places")
        }
    }.readBytes()
    /** Two books with three chapters. */
    private val bytes = file(
        "(1, 'bukhari', 'Sahih al-Bukhari', 'صحيح البخاري', 'صحیح بخاری', 3), (4, 'abudawud', 'Sunan Abi Dawud', 'سنن أبي داود', 'سنن ابوداؤد', 1)",
        "(1, '1', 1), (1, '2', 2), (1, '3', 2), (1, '8a', 3), (4, '5', 4)",
        listOf(1, 1, 1, 2, """[{"n":"1","ar":"الصَّبْرُ","en":"Words about patience","ur":"صبر کے بارے میں","ce":"Heading","k":0},{"n":"2, 3","ar":"وَالسَّفَرُ","en":"Words about journeys","k":0}]"""),
        listOf(2, 1, 3, 1, """[{"n":"8a","ar":"العلم","en":"Knowledge, and patience with it","k":0}]"""),
        listOf(3, 4, 4, 1, """[{"n":"5","ar":"صبر","en":"Weak words of patience","g":[["Someone","Daif"]],"k":2}]"""),
    )
    /** A book that is a file of its own. */
    private val forty = file(
        "(9, 'forty', 'Forty Hadith', 'الأربعينات', 'اربعین', 2)", "(9, 'nawawi1', 900001), (9, 'qudsi1', 900002)",
        listOf(9001, 9, 900001, 2, """[{"n":"Nawawi 1","ar":"صبر","en":"Patience again","ur":"صبر","us":"HadeethEnc.com","k":0},{"n":"Qudsi 1","ar":"رحمة","en":"Mercy"}]"""),
    )
    private fun sum(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val sum = sum(bytes)
    private var status = 200
    private var asked = 0
    private val http = OkHttpClient.Builder().addInterceptor {
        asked++
        Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(status).message("").body((if ("forty" in it.request().url.encodedPath) forty else bytes).toResponseBody()).build()
    }.build()
    private val book = HadithBook(9, "forty", "Forty Hadith", "الأربعينات", "اربعین", 2, HadithBook.File("forty-v3", forty.size, sum(forty)))
    private fun library(checksum: String = sum, more: HadithBook = book) = HadithLibrary(context, Downloader(http), CoroutineScope(SupervisorJob() + Dispatchers.Default), "https://books.test/books.db", checksum, "https://more.test/", listOf(more))
    private fun HadithLibrary.wait(until: (HadithLibrary.State) -> Boolean) = runBlocking { withTimeout(20_000) { state.first(until) } }
    private fun HadithLibrary.names(query: String) = runBlocking { find(query).map { it.name } }

    @Test fun `the books are downloaded once, read and searched`() = runBlocking {
        val library = library()
        assertFalse(library.isDownloaded)
        library.prepare(inBackground = true)
        val text = library.wait { it.canSearch }.text!!
        assertEquals(listOf(2, 1), text.books.map { text.chapters(it).size })
        assertEquals(listOf("Bukhari 1", "Bukhari 2, 3"), text.entries(text.chapters[0]).map { it.name })
        assertEquals("Heading", text.entries(text.chapters[0])[0].hadith.ce)
        assertEquals(2, text.chapterOf(3)!!.id)
        // Words, in any spelling and with what is written onto their front.
        assertEquals(setOf("Bukhari 1", "Bukhari 8a", "Abu Dawud 5"), library.names("patience").toSet())
        assertEquals(setOf("Bukhari 1", "Abu Dawud 5"), library.names("صبر").toSet())
        assertEquals(listOf("Bukhari 2, 3"), library.names("السفر"))
        assertEquals(listOf("Bukhari 2, 3"), library.names("journey"))
        assertEquals(listOf("Bukhari 1"), library.names("صبر کے"))
        assertEquals(emptyList<String>(), library.names("patience journeys"))
        assertEquals(emptyList<String>(), library.names("\" OR *"))
        // By its number, in English, Arabic and Urdu.
        for (name in listOf("Bukhari 3", "bukhari:2", "Sahih al-Bukhari 2", "صحیح بخاری 3", "صحيح البخاري 2")) assertEquals(name, listOf("Bukhari 2, 3"), library.names(name))
        assertEquals(listOf("Bukhari 8a"), library.names("Bukhari 8"))
        assertTrue(library.isNamed("Abu Dawud 5"))
        assertFalse(library.isNamed("Bukhari 99") || library.isNamed("patience"))
        // Ask AI gets no weak ones, unless it is asked for by its number.
        assertEquals(setOf("hadith:bukhari:1", "hadith:bukhari:8a"), library.suggest(listOf("patience", "صبر"), "What about patience?").map { it.place }.toSet())
        assertEquals(listOf("hadith:abudawud:5"), library.suggest(emptyList(), "Abu Dawud 5").map { it.place })

        // The next start needs neither the internet nor a new index.
        status = 500
        val again = library()
        assertTrue(again.isDownloaded)
        again.prepare()
        again.wait { it.canSearch }
        assertEquals(1, asked)
    }

    @Test fun `what goes wrong can be tried again`() {
        val wrong = library(checksum = "0")
        wrong.prepare()
        assertNull(wrong.wait { it.error != null }.text)
        assertFalse(wrong.isDownloaded)
        status = 404
        val library = library()
        library.prepare()
        library.wait { it.error != null }
        status = 200
        // The job that failed ends a moment after it said so.
        Thread.sleep(200)
        library.prepare()
        assertNull(library.wait { it.canSearch }.error)
    }

    @Test fun `another book is downloaded when it is opened, and read and searched with the six`() = runBlocking {
        val library = library()
        library.get(book) // not before the six are there
        library.prepare()
        assertFalse(library.wait { it.canSearch }.has(book))
        assertEquals(1, asked)
        val folder = File(context.noBackupFilesDir, "HadithMoreBooks").apply { mkdirs() }
        val old = File(folder, "forty-v2.db").apply { writeText("old") }
        val other = File(folder, "adab-v2.db").apply { writeText("another book") }

        status = 404
        library.get(book)
        assertEquals("This book could not be downloaded. Please try again later.", library.wait { it.failed.isNotEmpty() }.failed[9])
        status = 200
        library.get(book)
        library.get(book)
        val state = library.wait { it.moreIndexes.isNotEmpty() }
        assertTrue(state.has(book) && state.getting.isEmpty() && state.failed.isEmpty())
        assertEquals(3, asked)
        assertTrue(!old.exists() && other.exists())
        val text = state.text!!
        assertEquals(listOf(1, 4, 9), text.books.map { it.id })
        assertEquals(9001, text.chapterOf(900002)!!.id)
        assertNull("No book has it", text.chapterOf(500000))
        assertEquals(listOf("Forty Hadith, Nawawi 1", "Forty Hadith, Qudsi 1"), text.entries(text.chapter(9001)!!).map { it.name })
        // One search over all of them; Ask AI has only the six.
        assertEquals(setOf("Bukhari 1", "Bukhari 8a", "Abu Dawud 5", "Forty Hadith, Nawawi 1"), library.names("patience").toSet())
        for (name in listOf("Nawawi 1", "Forty Hadith, Nawawi 1", "forty nawawi 1")) assertEquals(name, listOf("Forty Hadith, Nawawi 1"), library.names(name))
        assertEquals(setOf("hadith:bukhari:1", "hadith:bukhari:8a"), library.suggest(listOf("patience"), "What about patience?").map { it.place }.toSet())
        val entries = library.find("Nawawi 1") + library.find("Qudsi 1")
        assertEquals(listOf(null, "Not graded"), entries.map { it.withoutGrade })
        assertTrue(entries[0].shared(SalahLanguage.Urdu).endsWith("Nawawi 1\nUrdu: HadeethEnc.com"))
        assertFalse("HadeethEnc" in entries[0].shared(SalahLanguage.English))

        // The next start has it without the internet.
        status = 500
        val again = library()
        again.prepare()
        assertTrue(again.wait { it.canSearch && it.moreIndexes.isNotEmpty() }.has(book))
        assertEquals(listOf("Forty Hadith, Qudsi 1"), again.names("mercy"))
        assertEquals(3, asked)
    }

    @Test fun `a file that is not the one expected is not kept`() {
        val wrong = book.copy(file = book.file!!.copy(checksum = "0"))
        val library = library(more = wrong)
        library.prepare()
        library.wait { it.canSearch }
        library.get(wrong)
        assertFalse(library.wait { it.failed.isNotEmpty() }.has(wrong))
        assertTrue(File(context.noBackupFilesDir, "HadithMoreBooks").listFiles().isNullOrEmpty())
    }

    @Test fun `the books after the six`() {
        assertEquals((7..14).toList(), HadithBook.more.map { it.id })
        assertEquals("268 duas", HadithBook.more.last().let { "${it.count} ${it.unit}" })
        for (one in HadithBook.more) assertTrue(one.slug, one.file!!.name.startsWith("${one.slug}-v") && one.file!!.checksum.length == 64 && one.file!!.bytes > 0)
        // The same as on iPhone.
        val swift = File("../../../ios/Daura/HadithBooks.swift").readText()
        for (one in HadithBook.more) assertTrue(one.slug, "name: \"${one.file!!.name}\", bytes: ${one.file!!.bytes}, checksum: \"${one.file!!.checksum}\"" in swift)
    }

    @Test fun `an index that was interrupted goes on`() {
        val file = File(context.cacheDir, "text-${System.nanoTime()}.db").apply { writeBytes(bytes) }
        val index = File(context.cacheDir, "index-${System.nanoTime()}.db")
        val text = HadithText(file)
        assertTrue(runCatching { HadithIndex.build(text, index) { if (it > 0.5f) error("closed") } }.isFailure)
        assertFalse(HadithIndex.isWhole(index, text))
        HadithIndex.build(text, index) {}
        assertTrue(HadithIndex.isWhole(index, text))
        assertEquals(3, HadithIndex.find(listOf("patience"), listOf(index)).size)
    }

    @Test fun `a piece of a long hadith is around the words looked for`() {
        val book = HadithBook(1, "bukhari", "Sahih al-Bukhari", "", "", 1)
        val long = "a ".repeat(1000) + "Patience is light " + "b ".repeat(1000)
        val piece = HadithEntry(1, book, FullHadith("1", en = long)).piece(listOf("patience"))
        assertTrue(piece.length < 600 && "Patience is light" in piece)
        val one = HadithEntry(1, book, FullHadith("1", ar = "ع", en = "Short", g = listOf(listOf("Someone", "Sahih"))))
        assertEquals("Short", one.piece(listOf("patience")))
        // Without Urdu the English is shared.
        assertEquals("ع\n\nShort\n\n— Bukhari 1 (Sahih, Someone)", one.shared(SalahLanguage.Urdu))
        assertNotNull(one.place)
        assertFalse(HadithEntry(1, book, FullHadith("Introduction 5")).isAskable)
    }
}
