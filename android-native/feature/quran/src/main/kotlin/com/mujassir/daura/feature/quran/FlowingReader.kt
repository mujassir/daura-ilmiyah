package com.mujassir.daura.feature.quran

import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.DisposableEffect
import com.mujassir.daura.core.content.quran.MarkedWords
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onPlaced
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.mujassir.daura.core.audio.Recitation
import com.mujassir.daura.core.content.quran.Chapter
import com.mujassir.daura.core.content.quran.MadinahFonts
import com.mujassir.daura.core.content.quran.MushafKind
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.QuranText
import com.mujassir.daura.core.content.quran.ReadingPlaces
import com.mujassir.daura.core.content.quran.Script
import com.mujassir.daura.core.content.quran.Translation
import com.mujassir.daura.core.content.quran.TranslationTexts
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.ArabicLabel
import com.mujassir.daura.core.design.AyahNumber
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.LoadingState
import com.mujassir.daura.core.design.LocalArabicFont
import com.mujassir.daura.core.design.Routes
import com.mujassir.daura.core.design.indoPakParahs
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

/** The written translation of a surah. */
sealed interface Written {
    data object Loading : Written
    data object Failed : Written
    data class Ready(val ayat: List<String>) : Written
}

@HiltViewModel
class FlowingViewModel @Inject constructor(
    private val saved: SavedStateHandle, private val quran: QuranContent, private val texts: TranslationTexts, private val fonts: MadinahFonts, private val places: ReadingPlaces,
) : ViewModel() {
    val text: StateFlow<QuranText?> = flow { emit(quran.text()) }.stateIn(viewModelScope, SharingStarted.Eagerly, quran.textNow)
    private val _madinah = MutableStateFlow<MadinahSet?>(null)
    val madinah: StateFlow<MadinahSet?> = _madinah

    /** The surah shown and the ayah it opens at: 0 is the top, with the surah's card. */
    data class Place(val surah: Int, val ayah: Int, /** The page begins at the start of this parah and runs on; 0: it is the surah. */ val parah: Int = 0)
    private val _place: MutableStateFlow<Place>
    val place: StateFlow<Place>
    /** Opened where the recitation is or was. */
    val listens: Boolean
    private val route = saved.toRoute<Routes.FlowingReader>()
    /** The first ayah of the page. */
    fun start(place: Place, text: QuranText): Int = (if (place.parah > 0) text.verse(route.surah, maxOf(1, route.ayah)) else null) ?: text.chapter(place.surah)!!.firstVerse
    /** The ayah to begin at when it opens in Reading Mode. */
    fun readingStart(text: QuranText): Int? = if (route.reading) places.start(text) else null
    fun heard(text: QuranText, verse: Int?) = places.saveHeard(verse?.let(text::key))
    fun marked(text: QuranText) = places.marked(text)
    fun mark(text: QuranText, words: MarkedWords?) = places.mark(text, words)
    fun setOpen(isOpen: Boolean) = places.setOpen(isOpen)

    init {
        val (lastSurah, lastAyah) = places.flowing()
        val surah = (saved.get<Int>(SURAH) ?: route.surah).takeIf { it in 1..114 }
        val ayah = saved.get<Int>(AYAH) ?: route.ayah
        _place = MutableStateFlow(if (surah == null) Place(lastSurah.coerceIn(1, 114), lastAyah) else Place(surah, ayah, saved.get<Int>(PARAH) ?: route.parah))
        place = _place
        listens = route.listening
        reached(_place.value.surah, _place.value.ayah, reads = !listens)
    }

    /** Another place, which is the reading place at once, also when nobody scrolls. [reads]: not when the reciter went there. */
    fun open(surah: Int, ayah: Int = 1, reads: Boolean = true) {
        if (surah !in 1..114) return
        saved[PARAH] = 0
        _place.value = Place(surah, ayah)
        reached(surah, ayah, reads)
    }

    /** An ayah came to the top. */
    fun reached(surah: Int, ayah: Int, reads: Boolean = true) {
        saved[SURAH] = surah
        saved[AYAH] = maxOf(1, ayah)
        if (reads) places.saveFlowing(surah, maxOf(1, ayah))
    }

    suspend fun loadMadinah() { if (_madinah.value == null) _madinah.value = MadinahSet(quran.madinah(), quran.layout(MushafKind.Madinah), fonts) }

    fun writtenNow(surah: Int, translation: Translation): Written = texts.now(surah, translation.id)?.let(Written::Ready) ?: Written.Loading
    suspend fun written(surah: Int, translation: Translation): Written = try { Written.Ready(texts.surah(surah, translation.id)) } catch (_: IOException) { Written.Failed }

    private companion object { const val SURAH = "shown.surah"; const val AYAH = "shown.ayah"; const val PARAH = "shown.parah" }
}

/** One surah, ayah by ayah, with its translation; or from the start of a parah on through the surahs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlowingReader(nav: NavController, model: FlowingViewModel = hiltViewModel(), listen: ListenViewModel = hiltViewModel(), tajweed: TajweedViewModel = hiltViewModel(), ear: ReadingEar = hiltViewModel(), /** Shows the Qur'an tab in place of this reader. */ onShowQuran: () -> Unit = {}) {
    val quran by model.text.collectAsStateWithLifecycle()
    val place by model.place.collectAsStateWithLifecycle()
    val text = quran
    if (text == null) { LoadingState("Opening the Qur'an…", Modifier.background(Daura.colors.canvas)); return }
    val chapter = text.chapter(place.surah)!!
    val font = LocalArabicFont.current
    if (font == ArabicFont.Madinah) LaunchedEffect(Unit) { model.loadMadinah() }

    val selected = rememberSaveable { mutableStateOf<Int?>(null) }
    // Opened to read while something plays elsewhere, it stays where it is.
    val follows = rememberSaveable { mutableStateOf(model.listens || !listen.player.state.value.forReaders.isOn) }
    /** The page is where the user reads, and not where the reciter has brought it. */
    val reads = rememberSaveable { mutableStateOf(!model.listens) }
    // Out here they stay open when the text is set in another way.
    var sizing by rememberSaveable { mutableStateOf(false) }
    /** The ayah that Reading Mode has come to, while it is open. */
    var reading by rememberSaveable { mutableStateOf(model.readingStart(text)) }
    var fromCard by rememberSaveable { mutableStateOf(reading?.let { text.ayahOf(it) == 1 } == true) }
    /** It opened in Reading Mode, which has no player, and marks the ayah it begins at. */
    var opened by rememberSaveable { mutableStateOf(reading != null) }
    LaunchedEffect(Unit) { if (opened) listen.player.pause() }
    /** Where it stopped, until the list is there. */
    var left by remember { mutableStateOf<ReadingLeft?>(null) }

    val listening by listen.listening.collectAsStateWithLifecycle()
    val madinah by model.madinah.collectAsStateWithLifecycle()
    val coloured = tajweed.isOn.collectAsStateWithLifecycle().value && TajweedLetters.covers(font)
    // Out here a pinch goes on while the text is set in another size.
    val pinches = if (reading == null) Modifier.pinchesText({ listen.listening.value.arabicSize }, ListenViewModel.SIZES, onSize = listen::setArabicSize) else Modifier
    BoxWithConstraints(Modifier.background(Daura.colors.canvas).then(pinches)) {
        val setting = rememberSetting(listening, font, madinah, coloured, min(maxWidth, WIDTH) - 32.dp)
        key(place) {
            val start = remember { model.start(place, text) }
            /** The ayah at the top, by its place in the Qur'an, which stays there when the text is set in another way. */
            val current = rememberSaveable { mutableIntStateOf(chapter.firstVerse + maxOf(1, place.ayah) - 1) }
            val verse = reading
            // It takes the whole window, which on a tablet is wider: it may not depend on the rows for this width.
            if (verse != null) {
                val letters = tajweed.rememberLetters(coloured).takeIf { coloured }
                val profile by tajweed.profile.collectAsStateWithLifecycle()
                FlowingReading(
                    text, verse, atCard = fromCard && text.ayahOf(verse) == 1, marked = opened, model, listen, ear, font, madinah, letters, remember(profile) { TajweedLook(profile) },
                    onPlace = { reading = it; model.reached(text.surahOf(it), text.ayahOf(it)) },
                    // Reading Mode stays until the lists are there. The place is kept for next time.
                    onLeave = { at -> (at?.verse ?: verse).let { model.reached(text.surahOf(it), text.ayahOf(it)) }; onShowQuran() },
                ) { at ->
                    reading = null
                    opened = false
                    reads.value = true
                    left = at
                    val end = at?.verse ?: verse
                    val ayah = text.ayahOf(end)
                    if (if (place.parah > 0) end >= start else text.surahOf(end) == chapter.id) { current.intValue = end; model.reached(text.surahOf(end), ayah) } else model.open(text.surahOf(end), ayah)
                }
            } else {
                val page = rememberPage(start, place.parah > 0, { current.intValue }, text, setting, madinah)
                if (page == null) LoadingState("Opening ${chapter.name}…")
                // A new list for each place that is opened and each setting of the text; the same one through a rotation if it can be.
                else key(page.setting?.toString()) {
                    val list = left?.takeIf { page.rowOf(it.verse) != null }.let { at ->
                        // To the very line where Reading Mode stopped, or to the start of an ayah.
                        rememberLazyListState((if (at == null) page.rowOf(current.intValue) else if (at.word == 0) page.rowOf(at.verse) else page.rowOf(at.verse, at.word)) ?: 0, at?.into ?: 0)
                    }
                    LaunchedEffect(list) { left = null }
                    Page(text, place.parah > 0, page, list, current, selected, follows, reads, onLook = { sizing = true }, onRead = { fromCard = page.at(list.firstVisibleItemIndex).second == 0; reading = it }, nav, model, listen, tajweed, font)
                }
            }
        }
    }
    if (sizing) ViewOptionsSheet(listen, listening) { sizing = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Page(
    text: QuranText, /** Through the surahs and the parahs, with no buttons for them. */ runsOn: Boolean, page: FlowingPage, list: LazyListState, current: MutableIntState, selection: MutableState<Int?>, following: MutableState<Boolean>, reading: MutableState<Boolean>, onLook: () -> Unit, onRead: (Int) -> Unit, nav: NavController, model: FlowingViewModel,
    listen: ListenViewModel, tajweed: TajweedViewModel, font: ArabicFont,
) {
    var selected by selection
    /** The list goes with the reciter, until the reader scrolls it. */
    var follows by following
    var reads by reading
    val scope = rememberCoroutineScope()
    val listening by listen.listening.collectAsStateWithLifecycle()
    val bookmarks by listen.ayahBookmarks.collectAsStateWithLifecycle()
    val madinah by model.madinah.collectAsStateWithLifecycle()
    var held by rememberSaveable { mutableStateOf<Int?>(null) }
    var ruled by rememberSaveable { mutableStateOf<Int?>(null) }
    val coloured = tajweed.isOn.collectAsStateWithLifecycle().value && TajweedLetters.covers(font)
    val profile by tajweed.profile.collectAsStateWithLifecycle()
    val letters = tajweed.rememberLetters(coloured).takeIf { coloured }
    val look = remember(profile) { TajweedLook(profile) }
    var tries by rememberSaveable { mutableIntStateOf(0) }

    val recitation = listen.player.state.collectAsStateWithLifecycle()
    val heard by remember { derivedStateOf { recitation.value.forReaders.verse } }
    val isOn by remember { derivedStateOf { recitation.value.forReaders.isOn } }
    val band = rememberBand(heard)
    val top by remember { derivedStateOf { page.verseAt(list.firstVisibleItemIndex) } }
    /** The part at the top, while its title is there. */
    val title by remember { derivedStateOf { page.at(list.firstVisibleItemIndex).let { (part, row) -> part.takeIf { row == 0 } } } }
    val chapter = text.chapter(text.surahOf(top))!!
    fun place(verse: Int, reads: Boolean = true) = model.reached(text.surahOf(verse), text.ayahOf(verse), reads)
    /** The translations of the surahs on the page. */
    val written = remember(listening.translation) { mutableStateMapOf<Int, Written>() }
    fun writtenOf(surah: Int) = written[surah] ?: model.writtenNow(surah, listening.translation)
    LaunchedEffect(listening.translation, listening.isShown, tries, page.parts.size) {
        for (surah in page.parts.map { it.chapter.id }.distinct()) if (listening.isShown && writtenOf(surah) is Written.Loading) written[surah] = model.written(surah, listening.translation)
    }
    val context = LocalContext.current
    val indoPak = indoPakParahs
    val shown = rememberUpdatedState(listening)
    // Always enough ayat below the one at the top to fill the screen. A part is added with its translation: text that came later would move the page.
    if (runsOn) LaunchedEffect(page) { snapshotFlow { top }.collect {
        while (page.parts.last().lastVerse < text.verseCount - 1 && page.parts.filter { it.firstVerse > top }.sumOf { it.last - it.first + 1 } < 25) {
            val next = partOf(page.parts.last().lastVerse + 1, text, indoPak, page.setting, madinah, context)
            if (shown.value.isShown && page.setting == null) withTimeoutOrNull(6_000) { model.written(next.chapter.id, shown.value.translation) }
            page.parts += next
        }
    } }

    LaunchedEffect(list) { snapshotFlow { top }.collectLatest { current.intValue = it; delay(300); place(it, reads) } }
    LaunchedEffect(isOn, follows) { if (isOn && follows) reads = false }
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress && !(isOn && follows) }.collect { if (it) { reads = true; place(top) } } }
    // The list follows the reciter, also into the next surah, until the reader scrolls away.
    LaunchedEffect(list) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) { follows = false; model.heard(text, null) } } }
    fun inSight(verse: Int) = list.layoutInfo.visibleItemsInfo.any { page.has(it.index, verse) }
    LaunchedEffect(heard, isOn) { if (!isOn || heard?.let(::inSight) == true) follows = true }
    // Line by line, as an ayah may be longer than the screen. The line being recited is the second one, with the line before it above.
    val heardRow by remember { derivedStateOf { recitation.value.forReaders.let { now -> now.verse?.let { page.rowOf(it, maxOf(1, text.wordAt(it, now.position, page.setting?.script ?: Script.IndoPak))) } } } }
    LaunchedEffect(heard, heardRow, follows) {
        val verse = heard ?: return@LaunchedEffect
        if (!follows) return@LaunchedEffect
        val row = heardRow
        if (page.rowOf(verse) == null) model.open(text.surahOf(verse), text.ayahOf(verse), reads = false)
        else if (page.setting == null) return@LaunchedEffect // below
        // The first row of a part is shown with its title, if it fits.
        else if (row != null && page.at(row).second == 1) {
            if (list.firstVisibleItemIndex != row - 1) list.animateScrollToItem(row - 1)
            if (!inSight(verse)) list.animateScrollToItem(row)
        } else if (row != null) list.animateScrollToItem(row - 1)
    }
    /** The texts of the ayat on the screen, and where the list is, for the lines within an ayah. */
    val texts = remember(list) { mutableMapOf<Int, ReadText>() }
    var placed by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val between = with(LocalDensity.current) { ROOM.toPx() * 2 }
    if (page.setting == null) LaunchedEffect(list) {
        var last: Pair<Int, Int>? = null
        snapshotFlow { recitation.value.forReaders.let { Triple(it.verse, it.position, follows) } }.collectLatest { (verse, position, goes) ->
            if (verse == null || !goes) { last = null; return@collectLatest }
            fun line() = placed?.takeIf { it.isAttached }?.let { texts[verse]?.line(verse, position, it, text) }
            val row = page.rowOf(verse, 1) ?: return@collectLatest
            val isFirst = page.at(row).second == 1
            if (!inSight(verse)) list.animateScrollToItem(if (isFirst) row - 1 else row)
            // A row that has just come is drawn a moment later.
            var line = line()
            for (wait in 1..10) if (line == null) { withFrameNanos {}; line = line() }
            // Only as the line changes. A scroll that the next word cut short goes on.
            val now = line?.takeIf { verse to it.number != last } ?: return@collectLatest
            if (isFirst && now.number == 0) {
                list.animateScrollToItem(row - 1)
                val shown = list.layoutInfo.let { it.viewportEndOffset - it.afterContentPadding }
                line()?.takeIf { it.top + it.height > shown }?.let { list.animateScrollBy(it.top - it.height) }
            } else list.animateScrollBy(now.top - now.height - if (now.number == 0) between else 0f)
            last = verse to now.number
        }
    }

    fun read() = onRead(top)
    val start = selected?.takeIf { page.rowOf(it) != null } ?: top
    var foot by remember { mutableIntStateOf(0) }
    Scaffold(
        topBar = {
            SurahBar(chapter, if (title != null) 0 else text.ayahOf(top), { nav.popBackStack() }, title?.parah ?: 0) {
                MoreMenu(
                    "View Options", Icons.Rounded.FormatSize, chapter.id, listen, nav,
                    colours = Colours(coloured, tajweed::turn).takeIf { TajweedLetters.covers(font) } ?: Colours(false, null),
                ) { onLook() }
             }
        },
        containerColor = Daura.colors.canvas,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            LazyColumn(Modifier.fillMaxSize().onPlaced { placed = it }, list, PaddingValues(bottom = with(LocalDensity.current) { foot.toDp() } + 12.dp)) {
                fun choose(verse: Int) { if (isOn) { follows = true; listen.player.play(verse) } else selected = verse.takeIf { it != selected } }
                for (part in page.parts) {
                    item("title ${part.firstVerse}", "title") {
                        val its = writtenOf(part.chapter.id)
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            val space = Modifier.widthIn(max = WIDTH).padding(16.dp)
                            // A parah that starts within the surah has its own title alone.
                            if (part.first == 1) SurahCard(part.chapter, space, text, part.parah) else ParahCard(text, part.parah, part.chapter, part.first, space)
                            if (listening.isShown && part.lines == null && its is Written.Failed) {
                                Text("The translation needs internet the first time.", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
                                TextButton({ written.clear(); tries++ }) { Text("Try Again") }
                            }
                        }
                    }
                    if (part.lines != null) items(part.lines, { it.words.first().id }, { "line" }) { line ->
                        LineRow(line, part.setting!!, listening.look.factor, text, selected.takeIf { !isOn }, bookmarks, recitation, letters, look, band, onTap = ::choose, onHold = { held = it })
                    } else items(part.size, { -1 - part.firstVerse - it }, { "ayah" }) { index ->
                        val verse = part.firstVerse + index
                        AyahRow(
                            verse, text, listening, writtenOf(part.chapter.id), font, madinah, verse in bookmarks, verse == selected && !isOn, recitation, letters, look, band, texts,
                            onTap = { choose(verse) },
                            onHold = { held = verse },
                        )
                    }
                }
                if (runsOn) {
                    if (page.parts.last().lastVerse < text.verseCount - 1) item(contentType = "more") { Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { CircularProgressIndicator() } }
                } else item(contentType = "foot") {
                    Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp)) {
                        text.chapter(chapter.id - 1)?.let { before ->
                            OutlinedButton({ if (isOn) follows = false; reads = true; model.open(before.id) }, Modifier.weight(1f)) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Previous surah"); Text(before.name, Modifier.padding(start = 8.dp))
                            }
                        }
                        text.chapter(chapter.id + 1)?.let { next ->
                            Button({ if (isOn) follows = false; reads = true; model.open(next.id) }, Modifier.weight(1f)) {
                                Text(next.name, Modifier.padding(end = 8.dp)); Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Next surah")
                            }
                        }
                    }
                }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).fillMaxWidth().onSizeChanged { foot = it.height }.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
            ) {
                if (isOn && !follows) Button({ follows = true }) { Icon(Icons.Rounded.GraphicEq, null); Text("  Return to recitation") }
                BesideReading(listen, ::read) { PlayerBar(listen, text, start, it) { selected = null; follows = true } }
            }
            ReadingButton(listen, with(LocalDensity.current) { foot.toDp() }, ::read)
        }
    }

    held?.let { verse -> AyahSheet(verse, text, listen, withTranslation = true, onRules = if (letters == null) null else ({ ruled = verse }), onPlay = { selected = null; follows = true }) { held = null } }
    if (letters != null) ruled?.let { TajweedAyahSheet(it, text, letters, font, profile) { ruled = null } }
}

/** The text's widest, for tablets. */
internal val WIDTH = 720.dp

/** The room above an ayah on lines of its own, and below it. */
private val ROOM = 14.dp

/** The title of a parah's page. [first]: the ayah it starts at. */
@Composable
internal fun ParahCard(text: QuranText, parah: Int, chapter: Chapter, first: Int, modifier: Modifier) = Box(modifier.titleRules(Daura.colors.green)) { ParahTitle(text, parah, chapter, first) }

/** A parah's number in a star, from where to where it goes, and its name. */
@Composable
private fun ParahTitle(text: QuranText, parah: Int, chapter: Chapter, first: Int) {
    val parahs = text.parahs(indoPakParahs)
    val name = parahs.first { it.number == parah }.name
    val last = (parahs.firstOrNull { it.number == parah + 1 }?.verse ?: text.verseCount) - 1
    val end = text.chapter(text.surahOf(last))!!
    val span = if (end.id == chapter.id) "${chapter.name} $first–${text.ayahOf(last)}" else "${chapter.name} $first – ${end.name} ${text.ayahOf(last)}"
    val count = last - (chapter.firstVerse + first - 1) + 1
    val colors = Daura.colors
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { heading(); contentDescription = "Parah $parah, $name, $span, $count ayat" },
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Medallion(parah)
        Text(span, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        ArabicLabel(name, size = 26.sp, color = colors.green, font = ArabicFont.System)
    }
}

/** Between two green lines, as the titles in a printed mushaf. */
private fun Modifier.titleRules(color: Color) = fillMaxWidth()
    .drawBehind { for (y in listOf(1.dp.toPx(), size.height - 1.dp.toPx())) drawLine(color, Offset(0f, y), Offset(size.width, y), 2.dp.toPx()) }
    .padding(vertical = 8.dp)

/** The gold of the dark colours, for on green. */
private val GoldOnGreen = Color(0xFFE4BF71)

/** A number in an eight-pointed star. [isOutline]: only its outline, in gold, for a surah. A parah's is filled. */
@Composable
private fun Medallion(number: Int, isOutline: Boolean = false) {
    val colors = Daura.colors
    val side = with(LocalDensity.current) { 46.sp.toDp() }
    Box(Modifier.size(side), Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val square = size.minDimension * 0.68f
            for (angle in listOf(0f, 45f)) rotate(angle) {
                drawRect(if (isOutline) colors.gold else colors.greenDeep, Offset((size.width - square) / 2, (size.height - square) / 2), Size(square, square), style = if (isOutline) Stroke(1.3.dp.toPx()) else Fill)
            }
            if (!isOutline) drawCircle(GoldOnGreen, size.minDimension * 0.31f, style = Stroke(1.dp.toPx()))
        }
        Text("$number", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = if (isOutline) colors.goldDeep else Color.White)
    }
}

/**
 * The title a surah opens with: its number in a star, its name and how many ayat it has, and the Bismillah.
 * [parah]: the one that starts with this surah, where the page is the parah's, with its title in the same frame; 0: none.
 */
@Composable
internal fun SurahCard(chapter: Chapter, modifier: Modifier, text: QuranText? = null, parah: Int = 0) {
    val font = LocalArabicFont.current
    val colors = Daura.colors
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.titleRules(colors.green), Arrangement.spacedBy(8.dp)) {
            if (text != null && parah > 0) {
                ParahTitle(text, parah, chapter, 1)
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.gold.copy(alpha = 0.45f)))
            }
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics { heading(); contentDescription = "Surah ${chapter.id}, ${chapter.name}, ${chapter.meaning}, ${if (chapter.inMadinah) "Madani" else "Makki"}, ${chapter.ayat} ayat" },
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                Medallion(chapter.id, isOutline = true)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    ArabicLabel("سورة ${chapter.arabic}", size = 26.sp, color = colors.green, font = ArabicFont.System)
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(chapter.name, Modifier.weight(1f, fill = false), color = colors.muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                        // The lines of the Qur'an fonts are too tall for a label. The language keeps it from Nastaliq letters where the phone knows Urdu.
                        Text(
                            if (chapter.inMadinah) "مدنية" else "مكية", Modifier.background(colors.gold.copy(alpha = 0.2f), CircleShape).padding(horizontal = 9.dp, vertical = 1.dp),
                            color = colors.goldDeep, style = MaterialTheme.typography.labelMedium.copy(localeList = LocaleList("ar")),
                        )
                    }
                }
                Column(Modifier.widthIn(min = with(LocalDensity.current) { 46.sp.toDp() }), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${chapter.ayat}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Text("ayat", color = colors.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        // Al-Fatihah has it as its first ayah, and At-Tawbah has none.
        if (chapter.id != 1 && chapter.id != 9) ArabicLabel(font.bismillah, Modifier.padding(top = 12.dp), size = 26.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AyahRow(
    verse: Int, text: QuranText, listening: Listening, written: Written, font: ArabicFont, madinah: MadinahSet?, marked: Boolean, selected: Boolean, recitation: State<Recitation>,
    /** null: not coloured. */ letters: TajweedLetters?, look: TajweedLook,
    /** From [rememberBand]. null: the ayah heard has no band. */ band: State<Float>?, /** Where its text is, for a page that follows the reciter. */ texts: MutableMap<Int, ReadText>? = null,
    /** Both null where a tap is for the page. */ onTap: (() -> Unit)?, onHold: (() -> Unit)?,
) {
    val colors = Daura.colors
    val ayah = text.ayahOf(verse)
    // Each row looks only for itself, so that a new word touches one row.
    val heard by remember(verse) { derivedStateOf { recitation.value.forReaders.verse == verse } }
    val translating by remember(verse) { derivedStateOf { recitation.value.forReaders.let { it.verse == verse && it.translating } } }
    val position = remember(verse) { derivedStateOf { recitation.value.forReaders.let { if (it.verse == verse) it.position else 0 } } }
    val mark = LocalReadingMark.current
    Box(
        Modifier.fillMaxWidth().background(if (ayah % 2 == 0) colors.stripe else Color.Transparent)
            .drawBehind {
                val shade = if (heard && band != null) BAND_ALPHA * band.value else if (selected) 0.14f else 0f
                val side = 6.dp.toPx()
                if (shade > 0) drawRoundRect(colors.gold.copy(alpha = shade), Offset(side, 0f), Size(size.width - 2 * side, size.height), CornerRadius(14.dp.toPx()))
            }
            .then(if (onTap == null) Modifier else Modifier.combinedClickable(onLongClickLabel = "More for this ayah", onLongClick = onHold, onClickLabel = "Choose", onClick = onTap))
            .semantics { if (selected) stateDescription = "Chosen" },
        Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = WIDTH).fillMaxWidth().padding(horizontal = 16.dp, vertical = ROOM), Arrangement.spacedBy(8.dp)) {
            val size = listening.arabicSize.sp
            // The number and the bookmark stand in the corner, beside the Arabic.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (listening.look.numbers || marked) Column(Modifier.padding(top = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                    if (listening.look.numbers) AyahNumber(ayah)
                    if (marked) Icon(Icons.Rounded.Bookmark, "Bookmarked", tint = colors.gold)
                }
                Box(Modifier.weight(1f).then(if (mark != null && heard) Modifier.onPlaced { mark.arabic = it.size.height } else Modifier)) {
            /** For a finger held on a word in Reading Mode, and to follow the reciter. */
            val kept = mark?.texts ?: texts
            val read = if (kept == null) null else remember(verse, font, letters != null, madinah != null) { ReadText(if (font == ArabicFont.IndoPak) Script.IndoPak else if (font == ArabicFont.Madinah && (letters != null || madinah != null)) Script.Madinah else Script.Uthmani) }
            if (read != null) DisposableEffect(read) { kept!![verse] = read; onDispose { if (kept[verse] === read) kept.remove(verse) } }
            val said = Modifier.semantics { contentDescription = text.plain(verse); text.rukuEndingAt(verse)?.let { stateDescription = it.label } }.then(if (read == null) Modifier else Modifier.onPlaced { read.at = it })
            if (letters != null) {
                val words = remember(verse, letters, font) { (text.firstWord(verse)..text.lastWord(verse)).mapNotNull { letters.word(it, font) }.let { if (text.rukuEndingAt(verse) == null) it else it.dropLast(1) + it.last().withoutRuku() } }
                val script = if (font == ArabicFont.IndoPak) Script.IndoPak else Script.Madinah
                InkText(words, letters, look, size, said, factor = listening.look.factor, read = read, ruku = text.rukuEndingAt(verse)) { position.value.takeIf { it > 0 }?.let { text.wordAt(verse, it, script) - 1 } }
            } else {
                val family = bundledFamily(font)
                val faces = rememberFaces(verse, text, madinah.takeIf { font == ArabicFont.Madinah })
                val set = remember(verse, font, size, madinah, faces, listening.look.factor, colors) { setAyah(verse, text, font, size, family, madinah, faces, listening.look.factor, colors.goldDeep) }
                AyahText(set, size, text, position, said, read)
            }
                }
            }
            if (listening.isShown) when (written) {
                is Written.Ready -> written.ayat.getOrNull(ayah - 1)?.let { TranslationText(it, listening.translation, if (translating) colors.green else colors.muted) }
                Written.Loading -> Placeholder(text.words(verse).size)
                Written.Failed -> {}
            }
        }
    }
}

/** Grey lines about as long as the translation will be. */
@Composable
private fun Placeholder(words: Int) {
    val lines = (words / 4).coerceIn(1, 12)
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "Loading the translation" }, Arrangement.spacedBy(8.dp)) {
        repeat(lines) { Box(Modifier.fillMaxWidth(if (it == lines - 1) 0.6f else 1f).height(12.dp).background(Daura.colors.line, RoundedCornerShape(6.dp))) }
    }
}
