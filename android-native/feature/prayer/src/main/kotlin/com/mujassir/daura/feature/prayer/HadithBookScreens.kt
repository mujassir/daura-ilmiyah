package com.mujassir.daura.feature.prayer

import android.content.ClipData
import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mujassir.daura.core.content.hadith.HadithBook
import com.mujassir.daura.core.content.hadith.HadithChapter
import com.mujassir.daura.core.content.hadith.HadithEntry
import com.mujassir.daura.core.content.hadith.HadithLibrary
import com.mujassir.daura.core.content.hadith.HadithText
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.data.settings.SupportLanguages
import com.mujassir.daura.core.data.settings.setting
import com.mujassir.daura.core.design.ArabicLabel
import com.mujassir.daura.core.design.ArabicText
import com.mujassir.daura.core.design.Badge
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.HadithGrade
import com.mujassir.daura.core.design.HeroCard
import com.mujassir.daura.core.design.LoadingState
import com.mujassir.daura.core.design.LocalArabicFont
import com.mujassir.daura.core.design.MessageState
import com.mujassir.daura.core.design.Nastaliq
import com.mujassir.daura.core.design.Routes
import com.mujassir.daura.core.share.SharePiece
import com.mujassir.daura.core.share.SharePreviews
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.NumberFormat
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The hadith books in Learn: the second tab of Hadith (LearnDuaScreens.kt), a book's chapters, and a chapter to read. The same
// as the iPhone app's `HadithBookViews.swift`.

/** The tabs of Hadith. */
internal enum class HadithTab(val title: String) { Day("Day to Day"), Books("Books") }

@Composable
internal fun HadithTabs(tab: HadithTab, onChoose: (HadithTab) -> Unit) = Box(Modifier.fillMaxWidth(), Alignment.Center) {
    Row(Modifier.widthIn(max = 520.dp).clip(CircleShape).border(1.dp, Daura.colors.muted.copy(alpha = 0.5f), CircleShape).selectableGroup()) {
        for (one in HadithTab.entries) Box(
            Modifier.weight(1f).background(if (tab == one) Daura.colors.gold.copy(alpha = 0.24f) else Color.Transparent).selectable(tab == one, role = Role.Tab) { onChoose(one) }.heightIn(min = 48.dp).padding(horizontal = 14.dp),
            Alignment.Center,
        ) { Text(one.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = Daura.colors.ink) }
    }
}

@Composable
internal fun SearchButton(onOpen: () -> Unit) = IconButton(onOpen, Modifier.size(56.dp).background(Daura.colors.muted.copy(alpha = 0.14f), CircleShape)) { Icon(Icons.Rounded.Search, "Search") }

/** The search of Hadith and Duas. It opens with the keyboard; the cross clears it and closes it. */
@Composable
internal fun LearnSearchField(query: String, prompt: String, modifier: Modifier, onChange: (String) -> Unit, onClose: () -> Unit) {
    val keyboard = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { keyboard.requestFocus() }
    val back = Daura.colors.muted.copy(alpha = 0.14f)
    TextField(
        query, onChange, modifier.fillMaxWidth().focusRequester(keyboard), placeholder = { Text(prompt) }, singleLine = true, shape = CircleShape,
        leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = { IconButton(onClose) { Icon(Icons.Rounded.Close, "Close search") } },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search), keyboardActions = KeyboardActions { focus.clearFocus() },
        colors = TextFieldDefaults.colors(focusedContainerColor = back, unfocusedContainerColor = back, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
    )
}

/** What a book and a chapter need. */
@HiltViewModel
class HadithBooksModel @Inject constructor(val library: HadithLibrary, private val settings: AppSettings, private val support: SupportLanguages) : ViewModel() {
    private fun language(key: String) = SalahLanguage.of(key.ifEmpty { support.now.key })
    val language: StateFlow<SalahLanguage> = settings.flow(Settings.hadithLanguage).map(::language).stateIn(viewModelScope, SharingStarted.Eagerly, language(settings[Settings.hadithLanguage]))
    /** The hadith last read in the books. 0: none. */
    val last: StateFlow<Int> = settings.flow(LAST).stateIn(viewModelScope, SharingStarted.Eagerly, settings[LAST])

    // The app can open again at a chapter.
    init { library.prepare() }

    fun choose(language: SalahLanguage) { settings[Settings.hadithLanguage] = language.key; support.chose(language.key) }
    fun read(hadith: Int) { settings[LAST] = hadith }
    private companion object { val LAST = setting("hadith.books.last", 0) }
}

private fun whole(number: Int) = NumberFormat.getIntegerInstance().format(number)
private fun percent(share: Float?) = "${((share ?: 0f) * 100).toInt()}%"

// The books

/** What the search of the books found for [query]. null while it looks. */
@Composable
internal fun foundHadith(library: HadithLibrary, state: HadithLibrary.State, query: String): List<HadithEntry>? {
    val wanted = query.trim()
    val found by produceState<Pair<String, List<HadithEntry>>?>(null, wanted, state.searched) {
        if (wanted.isEmpty()) return@produceState
        kotlinx.coroutines.delay(250)
        value = wanted to library.find(wanted)
    }
    return found?.takeIf { it.first == wanted }?.second
}

/** What is under the tab "Books": a loader until the books are here, then the books, or what the search found. */
internal fun LazyListScope.hadithBooks(state: HadithLibrary.State, more: List<HadithBook>, query: String, found: List<HadithEntry>?, language: SalahLanguage, columns: Int, onRetry: () -> Unit, onOpen: (Any) -> Unit) {
    val text = state.text ?: return item("loader") { Loader(state, onRetry) }
    if (query.isNotBlank()) return results(text, state, query.trim(), found, language, onOpen)
    shelves(text.books.filter { it.isSihahSitta } + more, columns, state) { onOpen(Routes.HadithBook(it.id)) }
    state.indexing?.let { share ->
        item("indexing") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Small("Getting the search ready, ${percent(share)}. You can read already.")
            }
        }
    }
    item("grades") { Small("Each hadith shows its number and its grade. The books of Nasa’i, Abu Dawud, Tirmidhi and Ibn Majah also have weak hadith, which are marked.\n\nEach of the other books is downloaded when you first open it. Many of their hadith have no grade here and are marked “Not graded”; they can be weak too.") }
}

private fun LazyListScope.results(text: HadithText, state: HadithLibrary.State, wanted: String, found: List<HadithEntry>?, language: SalahLanguage, onOpen: (Any) -> Unit) {
    if (!state.canSearch && found.isNullOrEmpty()) return item("not-yet") {
        DauraCard(padding = 20.dp) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                Bar(state.indexing ?: 0f)
                Text("Getting the search ready, ${percent(state.indexing)}", style = MaterialTheme.typography.bodyMedium)
                Small("This is done once. Until then, find a hadith by its number, such as “Bukhari 52”.", TextAlign.Center)
            }
        }
    }
    if (found == null) return item("searching") { Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { CircularProgressIndicator() } }
    if (found.isEmpty()) return item("none") { MessageState("No results for “$wanted”", "Check the spelling, or try another word.", Modifier.fillParentMaxHeight(0.6f), Icons.Rounded.Search) }
    item("count") { Small(if (found.size == 100) "The best 100 hadith" else "${found.size} hadith") }
    itemsIndexed(found, { _, entry -> "hadith-${entry.id}" }) { _, entry ->
        DauraCard(Modifier.semantics(mergeDescendants = true) {}, { text.chapterOf(entry.id)?.let { onOpen(Routes.HadithChapter(it.id, entry.id)) } }, 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Named(entry)
                val urdu = entry.hadith.ur
                if (language == SalahLanguage.Urdu && urdu != null) Nastaliq(urdu, Modifier.fillMaxWidth(), MaterialTheme.typography.bodyMedium, maxLines = 3)
                else Text(entry.hadith.en.ifEmpty { entry.hadith.ar }, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Small(text: String, align: TextAlign = TextAlign.Start) = Text(text, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted, textAlign = align)

@Composable
private fun Bar(share: Float) = LinearProgressIndicator({ share }, Modifier.fillMaxWidth(), Daura.colors.gold, Daura.colors.line, drawStopIndicator = {})

@Composable
private fun Loader(state: HadithLibrary.State, onRetry: () -> Unit) = DauraCard(padding = 20.dp) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        val error = state.error
        Icon(if (error != null) Icons.Rounded.WifiOff else Icons.AutoMirrored.Rounded.LibraryBooks, null, Modifier.size(40.dp), Daura.colors.goldDeep)
        if (error != null) {
            Text(error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Button(onRetry) { Text("Try Again") }
        } else {
            val share = state.progress ?: 0f
            val isLoading = share > 0 && share < 1
            Text(if (share < 1) "Downloading the six books" else "Opening the books", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (isLoading) Bar(share) else CircularProgressIndicator()
            Small(if (isLoading) "${percent(share)} of ${HadithLibrary.MEGABYTES} MB" else "${HadithLibrary.MEGABYTES} MB, only once")
            Small("After this they open without internet. You can go on reading Day to Day meanwhile.", TextAlign.Center)
        }
    }
}

/** Three books across, or six where there is [room], so that Sihah Sitta fills its rows. Fewer in the largest text sizes. */
internal fun bookColumns(room: Dp, fontScale: Float) = (if (room >= 680.dp) 6 else 3).let { if (fontScale >= 1.6f) it / 2 + it % 2 else it }

/** Each book as its cover, without headings: the colour tells Sihah Sitta from the others. */
internal fun LazyListScope.shelves(books: List<HadithBook>, columns: Int, state: HadithLibrary.State, onOpen: (HadithBook) -> Unit) = itemsIndexed(books.chunked(columns), { index, _ -> "books-$index" }) { _, row ->
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        for (book in row) BookTile(book, state.has(book), book.id in state.getting, if (columns > 3) 100.dp else 88.dp, Modifier.weight(1f)) { onOpen(book) }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** A book on the shelf: its cover, and under it its name and how many hadith it has. */
@Composable
private fun BookTile(book: HadithBook, isHere: Boolean, isGetting: Boolean, width: Dp, modifier: Modifier, onOpen: () -> Unit) = Box(modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onOpen).padding(vertical = 4.dp)) {
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${book.short}, ${whole(book.count)} ${book.unit}${if (isHere) "" else ", not downloaded yet"}" }, horizontalAlignment = Alignment.CenterHorizontally) {
        BookCover(book, Modifier.padding(bottom = 6.dp).width(width))
        Text(book.short, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Small(whole(book.count))
            if (isGetting) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            else if (!isHere) Icon(Icons.Rounded.DownloadForOffline, null, Modifier.size(16.dp), Daura.colors.muted)
        }
    }
}

private val CoverGreen = Color(0xFF1F6538)
private val CoverGold = Color(0xFF96691A)
private val CoverLine = Color(0xFFECD08A)
private val CoverCream = Color(0xFFFFF6DC)

/** A closed book, green for Sihah Sitta and gold for the others, with its number in an eight-pointed star and its Arabic name. */
@Composable
private fun BookCover(book: HadithBook, modifier: Modifier) {
    val font = LocalArabicFont.current
    val assets = LocalContext.current.assets
    val measurer = rememberTextMeasurer()
    val name = remember(book, font) { font.styled(book.shortArabic, 16.sp, assets) }
    Canvas(modifier.aspectRatio(84f / 106f)) {
        // Drawn in units of a cover 84 wide, whatever its size on the screen and the phone's text size.
        val unit = size.width / 84
        fun at(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, color: Color) = drawLine(color, at(x1, y1), at(x2, y2), width * unit)
        fun shape(top: Float, bottom: Float, left: Float, right: Float) = Path().apply {
            addRoundRect(RoundRect(Rect(at(5f, top), at(79f, bottom)), CornerRadius(left * unit), CornerRadius(right * unit), CornerRadius.Zero, CornerRadius(left * unit)))
        }
        val color = if (book.isSihahSitta) CoverGreen else CoverGold
        drawPath(shape(3f, 96f, 9f, 3f), color)
        // The edges of the pages, between the back cover and the front.
        val pages = shape(88f, 102f, 7f, 0f)
        drawPath(pages, CoverCream)
        drawPath(pages, color, style = Stroke(2 * unit))
        for (y in listOf(93f, 97.5f)) line(14f, y, 78f, y, 1f, CoverLine)
        line(17f, 3f, 17f, 87f, 2f, Color.Black.copy(alpha = 0.22f))

        for (angle in listOf(0f, 45f)) rotate(angle, at(48f, 33f)) { drawRect(CoverLine, at(35.5f, 20.5f), Size(25 * unit, 25 * unit), style = Stroke(1.2f * unit)) }
        val density = Density(unit, 1f)
        fun write(text: AnnotatedString, style: TextStyle, center: Offset, widest: Float, tallest: Float) {
            val laid = measurer.measure(text, style.copy(color = CoverCream), softWrap = false, density = density)
            val fit = minOf(1f, widest * unit / laid.size.width, tallest * unit / laid.size.height)
            scale(fit, center) { drawText(laid, topLeft = center - Offset(laid.size.width / 2f, laid.size.height / 2f)) }
        }
        write(AnnotatedString("${book.id}"), TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), at(48f, 33f), 24f, 24f)
        for (y in listOf(56f, 82f)) line(26f, y, 70f, y, 0.8f, CoverLine)
        // The name fits between the lines, in any of the Arabic fonts.
        write(name, TextStyle(textDirection = TextDirection.Rtl, localeList = LocaleList("ar")), at(48f, 69f), 46f, 34f)
    }
}

/** Its name and its grade. */
@Composable
private fun Named(entry: HadithEntry, more: @Composable () -> Unit = {}) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(entry.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Daura.colors.goldDeep)
    entry.hadith.strength?.let { HadithGrade(it.title, it.ordinal) }
    entry.withoutGrade?.let { Badge(it, Daura.colors.muted) }
    more()
}

/** Until the books are open: the app was started again at a book, or its file is gone. */
@Composable
private fun Opening(state: HadithLibrary.State, padding: PaddingValues, onRetry: () -> Unit) =
    if (state.error == null && state.progress == null) LoadingState("Opening the books…") else Box(Modifier.padding(padding).padding(16.dp).widthIn(max = 520.dp)) { Loader(state, onRetry) }

// A book

@Composable
fun HadithBookScreen(id: Int, onBack: () -> Unit, onOpen: (Any) -> Unit, model: HadithBooksModel = hiltViewModel()) {
    val state by model.library.state.collectAsStateWithLifecycle()
    val last by model.last.collectAsStateWithLifecycle()
    val text = state.text
    val book = text?.book(id) ?: model.library.more.firstOrNull { it.id == id }
    LaunchedEffect(book, text != null) { book?.let(model.library::get) }
    DauraScreen(book?.short.orEmpty(), onBack, widest = Dp.Infinity) { padding ->
        if (text == null || book == null) return@DauraScreen Opening(state, padding, model.library::prepare)
        val chapters = remember(text, book) { text.chapters(book) }
        val current = if (last > 0) text.chapterOf(last)?.id else null
        BoxWithConstraints(Modifier.fillMaxSize(), Alignment.TopCenter) {
            val columns = (maxWidth / 320.dp).toInt().coerceIn(1, 3)
            LazyColumn(Modifier.widthIn(max = 1180.dp), contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 4.dp, 16.dp, padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("name") {
                    HeroCard(Modifier.semantics(mergeDescendants = true) {}) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(book.en, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Nastaliq(book.ur, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1)
                        }
                        Text((if (chapters.isEmpty()) "" else "${chapters.size} chapters · ") + "${whole(book.count)} ${book.unit}", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.88f))
                    }
                }
                if (chapters.isEmpty()) item("loader") { BookLoader(book, state.failed[id]) { model.library.get(book) } }
                cards(chapters, columns) { chapter, modifier -> ChapterCard(chapter, book.unit, chapter.id == current, modifier) { onOpen(Routes.HadithChapter(chapter.id)) } }
            }
        }
    }
}

/** While a book that is a file of its own is on its way. */
@Composable
private fun BookLoader(book: HadithBook, error: String?, onRetry: () -> Unit) = DauraCard(padding = 20.dp) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        if (error != null) {
            Icon(Icons.Rounded.WifiOff, null, Modifier.size(40.dp), Daura.colors.goldDeep)
            Text(error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Button(onRetry) { Text("Try Again") }
        } else {
            CircularProgressIndicator()
            Text("Downloading this book", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Small("${Formatter.formatShortFileSize(LocalContext.current, (book.file?.bytes ?: 0).toLong())}, only once. After this it opens without internet.", TextAlign.Center)
        }
    }
}

@Composable
private fun ChapterCard(chapter: HadithChapter, unit: String, isCurrent: Boolean, modifier: Modifier, onOpen: () -> Unit) = DauraCard(modifier.semantics(mergeDescendants = true) {}, onOpen, 14.dp) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (chapter.number.toIntOrNull() != null) Number(chapter.number, isCurrent)
        else Box(Modifier.size(40.dp).background(if (isCurrent) Color(0xFF835D18) else Daura.colors.gold.copy(alpha = 0.14f), MaterialTheme.shapes.medium), Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(20.dp), if (isCurrent) Color.White else Daura.colors.goldDeep)
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Text(chapter.en, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Small("${chapter.count} ${if (chapter.count == 1) unit.removeSuffix("s") else unit} · ${chapter.span}") }
                if (chapter.ar.isNotEmpty()) ArabicLabel(chapter.ar, Modifier.weight(1.2f, fill = false), 17.sp, Daura.colors.green, maxLines = 2)
            }
        }
        Chevron()
    }
}

// A chapter

/** [hadith]: the one to begin at. 0: the first. */
@Composable
fun HadithChapterScreen(id: Int, hadith: Int, onBack: () -> Unit, model: HadithBooksModel = hiltViewModel()) {
    val state by model.library.state.collectAsStateWithLifecycle()
    val language by model.language.collectAsStateWithLifecycle()
    val text = state.text
    val chapter = text?.chapter(id)
    val entries by produceState<List<HadithEntry>?>(null, text, id) {
        if (text != null) value = if (chapter == null) emptyList() else withContext(Dispatchers.IO) { runCatching { text.entries(chapter) }.getOrDefault(emptyList()) }
    }
    DauraScreen(chapter?.en.orEmpty(), onBack, { Languages(language, model::choose) }, widest = Dp.Infinity) { padding ->
        if (text == null) return@DauraScreen Opening(state, padding, model.library::prepare)
        val all = entries ?: return@DauraScreen LoadingState("Opening the chapter…")
        if (all.isEmpty()) return@DauraScreen MessageState("This chapter could not be opened", "Please try another one.", icon = Icons.AutoMirrored.Rounded.MenuBook)
        val list = rememberLazyListState((hadith - all[0].id).coerceIn(0, all.lastIndex))
        LaunchedEffect(list, all) {
            model.read(all[list.firstVisibleItemIndex].id)
            snapshotFlow { list.firstVisibleItemIndex }.drop(1).collect { model.read(all[it].id) }
        }
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = 760.dp), list, PaddingValues(16.dp, padding.calculateTopPadding() + 8.dp, 16.dp, padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(all, { _, entry -> entry.id }) { index, entry ->
                    // The heading once, over the first hadith under it.
                    HadithCard(entry, language, index == 0 || all[index - 1].hadith.ce != entry.hadith.ce)
                }
            }
        }
    }
}

@Composable
private fun Languages(language: SalahLanguage, onChoose: (SalahLanguage) -> Unit) = Box {
    var isOpen by remember { mutableStateOf(false) }
    IconButton({ isOpen = true }) { Icon(Icons.Rounded.MoreVert, "More") }
    DropdownMenu(isOpen, { isOpen = false }) {
        Text("Meanings", Modifier.padding(horizontal = 12.dp, vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.labelMedium, color = Daura.colors.muted)
        // The books have no Roman Urdu: whoever chose it reads them in English.
        for (one in listOf(SalahLanguage.English, SalahLanguage.Urdu)) DropdownMenuItem({ Text(one.title) }, { isOpen = false; onChoose(one) }, leadingIcon = { RadioButton((language == SalahLanguage.Urdu) == (one == SalahLanguage.Urdu), null) })
    }
}

@Composable
private fun HadithCard(entry: HadithEntry, language: SalahLanguage, showsHeading: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val hadith = entry.hadith
    var showsGrades by rememberSaveable(entry.id) { mutableStateOf(false) }
    if (showsHeading) (hadith.ce ?: hadith.ca)?.let {
        Text(it, Modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(top = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Daura.colors.goldDeep)
    }
    DauraCard {
        Named(entry) { Share(entry, language) }
        if (hadith.ar.isNotEmpty()) ArabicText(hadith.ar, Modifier.padding(top = 4.dp), 23.sp)
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = Daura.colors.line)
        val urdu = hadith.ur
        if (language == SalahLanguage.Urdu && urdu != null) {
            Nastaliq(urdu, Modifier.fillMaxWidth(), MaterialTheme.typography.bodyLarge)
            hadith.us?.let { Small("Urdu: $it") }
        } else {
            if (language == SalahLanguage.Urdu) Small("No Urdu for this hadith yet.")
            Text(hadith.en.ifEmpty { "No English for this hadith." }, style = MaterialTheme.typography.bodyLarge, color = if (hadith.en.isEmpty()) Daura.colors.muted else Daura.colors.ink)
        }
        val grades = hadith.g.orEmpty()
        if (grades.isEmpty()) return@DauraCard
        val first = "${grades[0][1]}, by ${grades[0][0]}"
        if (grades.size == 1) Box(Modifier.padding(top = 10.dp)) { Small(first) }
        else {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp).clip(MaterialTheme.shapes.small).clickable(onClickLabel = if (showsGrades) "Show fewer grades" else "Show all grades") { showsGrades = !showsGrades }.heightIn(min = 48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Small(first) }
                Icon(if (showsGrades) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Daura.colors.muted)
            }
            if (showsGrades) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { for ((who, how) in grades) Small("$how: $who") }
        }
    }
}

@Composable
private fun Share(entry: HadithEntry, language: SalahLanguage) = Box {
    var isOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    IconButton({ isOpen = true }) { Icon(Icons.Rounded.MoreVert, "Copy or share ${entry.name}", tint = Daura.colors.muted) }
    DropdownMenu(isOpen, { isOpen = false }) {
        DropdownMenuItem({ Text("Copy") }, { isOpen = false; scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(entry.name, entry.shared(language)))) } })
        DropdownMenuItem({ Text("Share") }, { isOpen = false; SharePreviews.open(SharePiece.hadith(entry)) })
    }
}
