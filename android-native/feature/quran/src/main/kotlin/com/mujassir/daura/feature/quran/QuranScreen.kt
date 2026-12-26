package com.mujassir.daura.feature.quran

import kotlinx.coroutines.flow.combine
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.audio.ListenSettings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ImportContacts
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mujassir.daura.core.content.quran.Chapter
import com.mujassir.daura.core.content.quran.Juz
import com.mujassir.daura.core.content.quran.MushafKind
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.QuranText
import com.mujassir.daura.core.content.quran.ReadingPlaces
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.ArabicLabel
import com.mujassir.daura.core.design.CardGrid
import com.mujassir.daura.core.design.CardsWidth
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.FeatureRow
import com.mujassir.daura.core.design.IconTile
import com.mujassir.daura.core.design.LoadingState
import com.mujassir.daura.core.design.MessageState
import com.mujassir.daura.core.design.Routes
import com.mujassir.daura.core.design.SettingsGroup
import com.mujassir.daura.core.design.Tints
import com.mujassir.daura.core.design.indoPakParahs
import com.mujassir.daura.core.design.isWide
import com.mujassir.daura.core.design.screenEdge
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

/** The two ways the Qur'an screen lists where to start reading. */
enum class QuranList(val title: String, val prompt: String) {
    Surah("Surah", "Surah name or number"), Parah("Parah (Juz)", "Parah number or surah name")
}

/** A parah, and the surah it starts in. */
data class Parah(val juz: Juz, val surah: Chapter)

/** What there is to choose from, or what a search found, the best first. The parahs start in two ways. */
data class QuranLists(val surahs: List<Chapter>, private val madinah: List<Parah>, private val indoPak: List<Parah>) {
    fun parahs(indoPak: Boolean) = if (indoPak) this.indoPak else madinah

    companion object {
        fun of(text: QuranText, surahs: List<Chapter> = text.chapters, fitting: (List<Juz>) -> List<Juz> = { it }): QuranLists {
            fun parahs(indoPak: Boolean) = fitting(text.parahs(indoPak)).map { Parah(it, text.chapter(it.surah)!!) }
            return QuranLists(surahs, parahs(indoPak = false), parahs(indoPak = true))
        }
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class QuranViewModel @Inject constructor(private val saved: SavedStateHandle, private val quran: QuranContent, places: ReadingPlaces, private val settings: AppSettings) : ViewModel() {
    val query = saved.getStateFlow("query", "")
    private fun chosen(name: String) = QuranList.entries.find { it.name == name }
    /** The one that a search goes through until another is chosen, or else the one last chosen. null: the first tab. */
    val list = combine(saved.getStateFlow<QuranList?>("searched", null), settings.flow(ListenSettings.quranList)) { searched, name -> searched ?: chosen(name) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, saved.get<QuranList>("searched") ?: chosen(settings[ListenSettings.quranList]))
    /** The search field is open. In a wide window it always is. */
    val isSearching = saved.getStateFlow("searching", false)

    fun show(list: QuranList) { saved["searched"] = null; settings[ListenSettings.quranList] = list.name }
    /** [startsAtSurahs]: a search that begins goes through the surahs, what is mostly looked for. */
    fun search(text: String, startsAtSurahs: Boolean) {
        if (startsAtSurahs && query.value.isEmpty() && text.isNotEmpty()) saved["searched"] = QuranList.Surah
        if (startsAtSurahs && text.isEmpty()) saved["searched"] = null
        saved["query"] = text
    }
    fun openSearch() { saved["searched"] = QuranList.Surah; saved["searching"] = true }
    fun closeSearch() { saved["query"] = ""; saved["searching"] = false; saved["searched"] = null }

    /** null while the text files open. */
    val lists = query.mapLatest { typed ->
        val text = quran.text()
        val search = quran.surahSearch()
        QuranLists.of(text, search.find(typed)) { search.parahs(typed, it) }
    }.flowOn(Dispatchers.Default).stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000),
        quran.textNow?.takeIf { query.value.isBlank() }?.let { QuranLists.of(it) },
    )
    val pages = places.pages.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
}

/** The Qur'an tab: the three mushafs, and every surah and parah. All of it is in the app, so it opens at once and offline. */
@Composable
fun QuranScreen(nav: NavController, model: QuranViewModel = hiltViewModel()) {
    val query by model.query.collectAsStateWithLifecycle()
    val chosen by model.list.collectAsStateWithLifecycle()
    val tab = chosen ?: quranLists()[0]
    val isSearching by model.isSearching.collectAsStateWithLifecycle()
    val lists by model.lists.collectAsStateWithLifecycle()
    val pages by model.pages.collectAsStateWithLifecycle()
    val wide = isWide
    // A window that was made narrow in the middle of a search keeps its field.
    val hasField = wide || isSearching || query.isNotEmpty()
    val picker: @Composable (Modifier) -> Unit = { ListPicker(tab, it, model::show) }
    BackHandler(hasField && !wide) { model.closeSearch() }
    DauraScreen("Qur'an", actions = { if (!hasField) IconButton(model::openSearch) { Icon(Icons.Rounded.Search, "Search") } }, widest = CardsWidth) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (hasField) SearchField(
                query, { model.search(it, startsAtSurahs = wide) }, tab.prompt, Modifier.padding(horizontal = screenEdge, vertical = 4.dp),
                onClose = if (wide) null else model::closeSearch,
            )
            val found = lists
            when {
                found == null -> LoadingState("Opening the Qur'an…")
                wide -> Cards(found, tab, pages, query.isBlank(), nav, picker)
                else -> Rows(found, tab, pages, query.isBlank(), nav, picker)
            }
        }
    }
}

@Composable
private fun Rows(found: QuranLists, tab: QuranList, pages: Map<MushafKind, Int>, isAll: Boolean, nav: NavController, picker: @Composable (Modifier) -> Unit) {
    val parahs = found.parahs(indoPakParahs)
    val list = rememberLazyListState()
    FromTop(found) { list.requestScrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
        if (isAll) item("mushafs", "mushafs") {
            SettingsGroup {
                MushafKind.entries.forEachIndexed { index, kind ->
                    if (index > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = Daura.colors.line)
                    FeatureRow(
                        kind.title, Icons.AutoMirrored.Rounded.MenuBook, kind.tint,
                        subtitle = kind.subtitle(pages[kind] ?: 0), onClick = { nav.navigate(Routes.Mushaf(kind.key)) },
                    ) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Daura.colors.muted) }
                }
            }
        }
        item("tabs", "tabs") { picker(Modifier.padding(top = if (isAll) 16.dp else 4.dp, bottom = 8.dp)) }
        // Both lists count from 1: the keys tell their rows apart.
        when (tab) {
            QuranList.Surah -> items(found.surahs, { "surah ${it.id}" }, { "row" }) { SurahRow(it) { nav.navigate(it.route) } }
            QuranList.Parah -> items(parahs, { "parah ${it.juz.number}" }, { "row" }) { ParahRow(it) { nav.navigate(it.route) } }
        }
        if (if (tab == QuranList.Surah) found.surahs.isEmpty() else parahs.isEmpty()) item("none", "none") { NoResults(tab) }
    }
}

/** What a new search found is shown from its first, the best, and not from the row that was at the top before. So is all, after it. */
@Composable
private fun FromTop(found: QuranLists, toTop: () -> Unit) {
    var shown by remember { mutableStateOf(found) }
    LaunchedEffect(found) { if (found != shown) { shown = found; toTop() } }
}

@Composable
private fun NoResults(tab: QuranList) = Box(Modifier.fillMaxWidth().height(260.dp)) {
    MessageState("No Results", if (tab == QuranList.Surah) "Check the spelling, or type a surah's number." else "Type a parah's number, or the surah it starts in.", icon = Icons.Rounded.Search)
}

/** In the order of their tabs. Readers of Indo-Pak mushafs go by parah first. */
@Composable
private fun quranLists() = if (indoPakParahs) QuranList.entries.reversed() else QuranList.entries

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListPicker(chosen: QuranList, modifier: Modifier, onChoose: (QuranList) -> Unit) = SingleChoiceSegmentedButtonRow(modifier.widthIn(max = 420.dp).fillMaxWidth()) {
    val lists = quranLists()
    lists.forEachIndexed { index, one ->
        SegmentedButton(one == chosen, { onChoose(one) }, SegmentedButtonDefaults.itemShape(index, lists.size), Modifier.heightIn(min = 48.dp), icon = {}) { Text(one.title) }
    }
}

private val Chapter.route get() = Routes.FlowingReader(id, 1)
private val Parah.route get() = Routes.FlowingReader(juz.surah, juz.ayah, parah = juz.number)

private val MushafKind.tint @Composable get() = listOf(Daura.colors.green, Tints.teal, Tints.orange)[ordinal]
private fun MushafKind.subtitle(page: Int) = if (page > 1) "Continue from page $page" else detail

/** The icons and colours of a wide window are those of its sidebar. */
private val MushafIcons = listOf(Icons.Rounded.Book, Icons.AutoMirrored.Rounded.LibraryBooks, Icons.Rounded.ImportContacts)

/** The same in a wide window: the mushafs beside each other, and the surahs or parahs as cards in a grid. */
@Composable
private fun Cards(found: QuranLists, tab: QuranList, pages: Map<MushafKind, Int>, isAll: Boolean, nav: NavController, picker: @Composable (Modifier) -> Unit) {
    val parahs = found.parahs(indoPakParahs)
    val grid = rememberLazyGridState()
    FromTop(found) { grid.requestScrollToItem(0) }
    LazyVerticalGrid(
        GridCells.Adaptive(300.dp), Modifier.fillMaxSize(), grid, PaddingValues(start = screenEdge, end = screenEdge, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val line: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        if (isAll) item("mushafs", line) {
            CardGrid(MushafKind.entries, 240.dp) { kind ->
                DauraCard(onClick = { nav.navigate(Routes.Mushaf(kind.key)) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconTile(MushafIcons[kind.ordinal], listOf(Daura.colors.green, Tints.brown, Tints.sea)[kind.ordinal], size = 46.dp)
                        Column(Modifier.weight(1f)) {
                            Text(kind.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(kind.subtitle(pages[kind] ?: 0), style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted, maxLines = 2)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Daura.colors.muted)
                    }
                }
            }
        }
        item("tabs", line) { Box { picker(Modifier.padding(vertical = 4.dp)) } }
        when (tab) {
            QuranList.Surah -> items(found.surahs, { "surah ${it.id}" }, contentType = { "row" }) { DauraCard(padding = 0.dp) { SurahRow(it, 12.dp) { nav.navigate(it.route) } } }
            QuranList.Parah -> items(parahs, { "parah ${it.juz.number}" }, contentType = { "row" }) { DauraCard(padding = 0.dp) { ParahRow(it, 12.dp) { nav.navigate(it.route) } } }
        }
        if (if (tab == QuranList.Surah) found.surahs.isEmpty() else parahs.isEmpty()) item("none", line) { NoResults(tab) }
    }
}

/** [onClose]: the field was opened by a button. It takes the keyboard then, and its cross closes it. */
@Composable
internal fun SearchField(query: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, onSearch: (() -> Unit)? = null, onClose: (() -> Unit)? = null) {
    val focus = LocalFocusManager.current
    val keyboard = remember { FocusRequester() }
    // Once: not again when a reader that was opened from the results is closed.
    var wasOpened by rememberSaveable { mutableStateOf(false) }
    if (onClose != null) LaunchedEffect(Unit) { if (!wasOpened) { wasOpened = true; keyboard.requestFocus() } }
    OutlinedTextField(
        query, onChange, modifier.fillMaxWidth().focusRequester(keyboard), placeholder = { Text(hint) }, singleLine = true, shape = CircleShape,
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = {
            if (onClose != null) IconButton(onClose) { Icon(Icons.Rounded.Close, "Close search") }
            else if (query.isNotEmpty()) IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, "Clear") }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { focus.clearFocus(); onSearch?.invoke() },
    )
}

@Composable
private fun SurahRow(surah: Chapter, edge: Dp = 4.dp, onClick: () -> Unit) = NumberedRow(surah.id, "Surah ${surah.id}", surah.name, "${surah.place} · ${surah.ayat} ayat", surah.arabic, surah.meaning, edge, onClick)

@Composable
private fun ParahRow(parah: Parah, edge: Dp = 4.dp, onClick: () -> Unit) = NumberedRow(parah.juz.number, null, "Parah ${parah.juz.number}", "${parah.surah.name} · Ayah ${parah.juz.ayah}", parah.surah.arabic, null, edge, onClick)

/** [said]: the number for a screen reader. null: the title has it. */
@Composable
private fun NumberedRow(number: Int, said: String?, title: String, detail: String, arabic: String, meaning: String?, edge: Dp, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = edge, vertical = 8.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        NumberStar(number, said)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            ArabicLabel(arabic, size = 20.sp, color = Daura.colors.green, font = ArabicFont.System)
            if (meaning != null) Text(meaning, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
        }
    }
}

/** A row's number in an eight-pointed star. */
@Composable
private fun NumberStar(number: Int, said: String?) {
    val gold = Daura.colors.gold
    Box(Modifier.size(42.dp).clearAndSetSemantics { if (said != null) contentDescription = said }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val side = size.minDimension * 0.68f
            for (angle in listOf(0f, 45f)) rotate(angle) {
                drawRect(gold.copy(alpha = 0.7f), Offset((size.width - side) / 2, (size.height - side) / 2), Size(side, side), style = Stroke(1.2.dp.toPx()))
            }
        }
        Text("$number", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Daura.colors.goldDeep)
    }
}
