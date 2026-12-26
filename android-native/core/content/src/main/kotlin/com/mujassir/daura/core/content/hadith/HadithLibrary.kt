package com.mujassir.daura.core.content.hadith

import android.content.Context
import android.net.ConnectivityManager
import com.mujassir.daura.core.data.db.AppScope
import com.mujassir.daura.core.data.net.BadDownload
import com.mujassir.daura.core.data.net.Downloader
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The hadith books on this phone: the six are downloaded once, when Hadith is opened, and each of the others when it is first opened. An
 * index of their words is then made here, for the search.
 */
@Singleton
class HadithLibrary(
    private val context: Context, private val downloader: Downloader, private val scope: CoroutineScope, private val address: String, private val checksum: String,
    /** The folder the other books are in, and which there are. */
    private val moreAddress: String = "https://content.mujassir.com/hadith/", val more: List<HadithBook> = HadithBook.more,
) {
    @Inject constructor(@ApplicationContext context: Context, downloader: Downloader, @AppScope scope: CoroutineScope) :
        this(context, downloader, scope, "https://audio.mujassir.com/hadith/$VERSION.db", CHECKSUM)

    data class State(
        /** null until the books are on the phone. */
        val text: HadithText? = null,
        /** 0 to 1 while downloading. */
        val progress: Float? = null, val error: String? = null,
        /** 0 to 1 while the index is made. The books can be read meanwhile. */
        val indexing: Float? = null, val canSearch: Boolean = false,
        /** The indexes of the books that are files of their own. */
        internal val moreIndexes: List<File> = emptyList(),
        /** The books that are being downloaded, and what went wrong with one, by their ids. */
        val getting: Set<Int> = emptySet(), val failed: Map<Int, String> = emptyMap(),
    ) {
        fun has(book: HadithBook) = text?.book(book.id) != null
        /** Changes with what the search can find. */
        val searched get() = listOf(text != null, canSearch, moreIndexes.size)
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private val folder = File(context.noBackupFilesDir, "HadithBooks")
    private val file = File(folder, "$VERSION.db")
    private val index = File(folder, "$VERSION-words.db")
    /** Not in the folder of the six, which is emptied for a new file. */
    private val moreFolder = File(context.noBackupFilesDir, "HadithMoreBooks")
    private fun place(file: HadithBook.File) = File(moreFolder, "${file.name}.db")
    private fun index(file: HadithBook.File) = File(moreFolder, "${file.name}-words.db")
    private var opening: Job? = null
    /** Whether the books are on the phone, opened or not. */
    val isDownloaded get() = file.exists()

    /**
     * Gets everything ready: opens the books, or downloads them, and then makes the index. Safe to call again and again.
     * [inBackground]: nobody asked for the books yet, so with Data Saver on they are left for later.
     */
    @Synchronized fun prepare(inBackground: Boolean = false) {
        if (opening?.isActive == true || _state.value.canSearch) return
        if (inBackground && !isDownloaded && savesData()) return
        _state.update { it.copy(error = null) }
        opening = scope.launch(Dispatchers.IO) {
            val six = _state.value.text ?: open(file) ?: download() ?: return@launch
            // One that is already open has all its books.
            val others = if (_state.value.text != null) emptyList() else more.mapNotNull { it.file }.mapNotNull { file -> open(place(file))?.let { file to it } }
            _state.update { it.copy(text = it.text ?: others.fold(six) { all, (_, one) -> all + one }, progress = null) }
            for ((file, one) in others) makeIndex(one, file)
            makeIndex(six)
        }
    }

    /** Downloads a book that is a file of its own, when it is first opened. Safe to call again and again. */
    @Synchronized fun get(book: HadithBook) {
        val file = book.file ?: return
        val now = _state.value
        if (now.text == null || now.has(book) || book.id in now.getting) return
        _state.update { it.copy(getting = it.getting + book.id, failed = it.failed - book.id) }
        scope.launch(Dispatchers.IO) {
            val error = try {
                downloader.download("$moreAddress${file.name}.db", place(file), file.checksum)
                moreFolder.listFiles()?.filter { it.name.startsWith("${book.slug}-v") && !it.name.startsWith(file.name) }?.forEach { it.delete() } // an older version
                val one = open(place(file))
                if (one != null) {
                    _state.update { it.copy(text = it.text?.plus(one), getting = it.getting - book.id) }
                    return@launch makeIndex(one, file)
                }
                BOOK_LATER
            } catch (_: BadDownload) { BOOK_LATER } catch (_: IOException) { UNFINISHED }
            _state.update { it.copy(getting = it.getting - book.id, failed = it.failed + (book.id to error)) }
        }
    }

    /** Of a small book: it takes a moment, and until then only the search does not know the book. */
    private suspend fun makeIndex(text: HadithText, file: HadithBook.File) {
        val index = index(file)
        val job = currentCoroutineContext()
        try { if (!HadithIndex.isWhole(index, text)) HadithIndex.build(text, index) { job.ensureActive() } } catch (stopped: CancellationException) { throw stopped } catch (_: Exception) { return }
        _state.update { it.copy(moreIndexes = it.moreIndexes + index) }
    }

    private fun savesData() = context.getSystemService(ConnectivityManager::class.java).let {
        it.isActiveNetworkMetered && it.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    }

    private fun open(file: File): HadithText? = if (!file.exists()) null else try { HadithText(file) } catch (_: Exception) { file.delete(); null }

    private suspend fun download(): HadithText? {
        _state.update { it.copy(progress = 0f) }
        val error = try {
            // It gets its name only when it is whole and the one expected.
            downloader.download(address, file, checksum) { value -> percent(value, _state.value.progress) { part -> _state.update { it.copy(progress = part) } } }
            folder.listFiles()?.filter { !it.name.startsWith(VERSION) }?.forEach { it.delete() } // an older version
            open(file)?.let { return it }
            LATER
        } catch (_: BadDownload) { LATER } catch (_: IOException) { UNFINISHED }
        _state.update { it.copy(progress = null, error = error) }
        return null
    }

    private suspend fun makeIndex(text: HadithText) {
        if (!HadithIndex.isWhole(index, text)) try {
            val job = currentCoroutineContext()
            HadithIndex.build(text, index) { value -> job.ensureActive(); percent(value, _state.value.indexing) { part -> _state.update { it.copy(indexing = part) } } }
        } catch (stopped: CancellationException) { throw stopped } catch (_: Exception) {
            // Without it, everything but the search works. The next time Hadith is opened it goes on.
            return _state.update { it.copy(indexing = null) }
        }
        _state.update { it.copy(indexing = null, canSearch = true) }
    }

    /** The screens are told of whole hundredths only. */
    private fun percent(value: Float, shown: Float?, tell: (Float) -> Unit) { if (shown == null || (value * 100).toInt() != (shown * 100).toInt()) tell(value) }

    /** Hadith with the words, or the one named by its book and number: "Bukhari 52". */
    suspend fun find(query: String): List<HadithEntry> = search(query) { HadithIndex.find(listOf(query), listOf(index) + it.moreIndexes) }

    /** For Ask AI, from the six: the best sahih and hasan hadith for any of these searches. A hadith named by its number comes alone. */
    suspend fun suggest(searches: List<String>, question: String, limit: Int = 20): List<HadithEntry> =
        search(question, { it.isAskable }) { HadithIndex.find(searches, listOf(index), sahihAndHasanOnly = true, limit) }

    private suspend fun search(named: String, accept: (HadithEntry) -> Boolean = { true }, find: (State) -> List<Int>): List<HadithEntry> {
        val now = _state.value
        val text = now.text ?: return emptyList()
        return withContext(Dispatchers.IO) {
            val one = text.named(named)
            if (one != null) text.entries(listOf(one)) else if (now.canSearch) text.entries(find(now)).filter(accept) else emptyList()
        }
    }

    fun isNamed(question: String) = _state.value.text?.named(question) != null

    companion object {
        // For a new file: run ios/tools/hadith_books.py, upload it, and change these together, here and in HadithBooks.swift.
        private const val VERSION = "hadith-books-v2"
        private const val CHECKSUM = "a84250f5000c261487d9a6c1a5ca8e038051857ee2af5c6cc5063939406715e4"
        const val MEGABYTES = 16
        private const val UNFINISHED = "The download did not finish. Check your internet connection and try again."
        private const val BOOK_LATER = "This book could not be downloaded. Please try again later."
        private const val LATER = "The hadith books could not be downloaded. Please try again later."
    }
}
