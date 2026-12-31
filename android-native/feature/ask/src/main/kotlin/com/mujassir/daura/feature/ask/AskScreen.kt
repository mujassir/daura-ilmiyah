package com.mujassir.daura.feature.ask

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Mosque
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.mujassir.daura.core.content.arabic.ArabicPlace
import com.mujassir.daura.core.content.hadith.HadithEntry
import com.mujassir.daura.core.content.hadith.HadithLibrary
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.content.qaida.QaidaBook
import com.mujassir.daura.core.content.quran.Translation
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.ArabicLabel
import com.mujassir.daura.core.design.ArabicText
import com.mujassir.daura.core.design.Badge
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.HadithGrade
import com.mujassir.daura.core.design.Routes
import com.mujassir.daura.core.design.Tints
import com.mujassir.daura.core.design.nastaliq
import com.mujassir.daura.core.design.rememberHaptics
import com.mujassir.daura.core.media.rememberMicrophoneAccess
import com.mujassir.daura.feature.ask.AskModel.Note
import com.mujassir.daura.feature.ask.AskVoice.Phase
import kotlinx.coroutines.delay

/** [isFirst]: it is the first screen of its section. Opened from Today, it has a way back and the keyboard up. */
fun NavGraphBuilder.askGraph(nav: NavController, isFirst: Boolean) {
    composable<Routes.Ask> { AskScreen({ nav.navigate(it) { launchSingleTop = true } }, onBack = if (isFirst) null else ({ nav.popBackStack() })) }
}

/** For a question that names nothing to look for. */
private val TOPICS = listOf("patience", "gratitude", "kindness to parents", "prayer", "charity", "forgiveness").map { "Ayat about $it" }

/** Where a result leads: the app's own screens, opened at the exact place. */
internal fun route(place: AskPlace, library: AskLibrary): Any = when (place) {
    is AskPlace.Ayah -> Routes.FlowingReader(place.surah, place.ayah)
    is AskPlace.OneDua -> Routes.Duas(library.duas[place.slug]?.title.orEmpty())
    is AskPlace.Salah -> library.topic(place)?.let { Routes.SalahLesson(it.id) } ?: Routes.SalahChapter(place.chapter)
    is AskPlace.Arabic -> place.lesson?.let { Routes.ArabicLesson(place.unit, it) } ?: Routes.ArabicUnit(place.unit)
    is AskPlace.Qaida -> Routes.QaidaPage(QaidaBook.lessons.first { it.number == place.lesson }.page)
}

@Composable
fun AskScreen(onOpen: (Any) -> Unit, model: AskModel = hiltViewModel(), onBack: (() -> Unit)? = null) {
    val state by model.state.collectAsStateWithLifecycle()
    val isChild by model.isChild.collectAsStateWithLifecycle()
    val permission by model.permission.collectAsStateWithLifecycle()
    val voice by model.voice.state.collectAsStateWithLifecycle()
    val books by model.hadith.state.collectAsStateWithLifecycle()
    val recent by model.recent.collectAsStateWithLifecycle()
    val screens by model.screens.collectAsStateWithLifecycle()
    val spoken by model.spoken.collectAsStateWithLifecycle()
    val toAsk by model.toAsk.collectAsStateWithLifecycle()
    val wantsUrdu by model.wantsUrdu.collectAsStateWithLifecycle()
    /** What is in the field: what is being typed, or the question of the results. */
    var question by rememberSaveable { mutableStateOf("") }
    var asksPermission by rememberSaveable { mutableStateOf(false) }
    var isTyping by remember { mutableStateOf(false) }
    /** The finger has slid away from the mic: letting go sends nothing. */
    var cancels by remember { mutableStateOf(false) }
    /** A finger is on the mic. Not so when TalkBack started it. */
    var isHolding by remember { mutableStateOf(false) }
    /** A few words over the mic, for a moment. */
    var hint by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    val haptics = rememberHaptics()
    val hasAi = !isChild && model.hasService
    val usesAi = hasAi && permission != AskPermission.Declined
    val list = rememberLazyListState()

    val clean = question.trim().take(AskService.LONGEST)
    val isWriting = isTyping || clean.isNotEmpty() && clean != state.asked
    val canFollowUp = usesAi && state.canFollowUp && state.screens.isEmpty()

    fun ask(text: String) {
        val wanted = text.trim().take(AskService.LONGEST)
        focus.clearFocus()
        question = wanted
        if (wanted.isEmpty()) return
        // A screen's name is not sent to anyone.
        val isScreen = NamedScreen.find(wanted, typing = false, screens).any { it.isWhole }
        if (hasAi && permission == AskPermission.NotAsked && !isScreen) asksPermission = true else model.search(wanted, usesAi && permission == AskPermission.Allowed)
    }
    fun open(screen: NamedScreen) { model.keep(screen.title); focus.clearFocus(); onOpen(screen.route) }
    fun startOver() { question = ""; model.clear() }

    val microphone = rememberMicrophoneAccess { allowed -> if (allowed) hint = true else model.voice.refused() }
    fun press() {
        // The words of the last hold are still coming.
        if (voice.phase == Phase.Heard) return
        hint = false
        // Android asks over the screen, so the finger has to come off the mic.
        if (!microphone.granted) return microphone.ask()
        isHolding = true
        haptics.grab()
        model.listen()
    }
    fun letGo(held: Long, isKept: Boolean) {
        cancels = false
        if (!isHolding) return
        isHolding = false
        if (isKept && held >= HOLD) return model.voice.finish()
        model.voice.stop()
        // A tap, not a hold.
        if (isKept) hint = true
    }
    /** For TalkBack and others that cannot hold: once to start, and again to send. */
    fun toggle() = when {
        voice.phase == Phase.Listening -> model.voice.finish()
        voice.phase == Phase.Heard -> Unit
        !microphone.granted -> microphone.ask()
        else -> model.listen()
    }

    // Once: not again on the way back from a result.
    var hasOpened by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        if (onBack == null || hasOpened) return@LaunchedEffect
        hasOpened = true
        field.requestFocus()
        keyboard?.show()
    }
    LaunchedEffect(toAsk) { toAsk?.let { model.asking(); ask(it) } }
    LaunchedEffect(hint) { if (hint) { delay(2500); hint = false } }
    LaunchedEffect(cancels) { if (cancels) haptics.tick() }
    LaunchedEffect(state.asked) { list.scrollToItem(0) }
    LifecycleStartEffect(model) { onStopOrDispose { model.voice.stop() } }

    DauraScreen("Search", onBack, actions = { if (hasAi) AiSwitch(usesAi) { question = if (state.asked.isEmpty()) question else ""; model.turnAi(it) } }, widest = Dp.Infinity) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            QuestionField(
                question, { question = it.take(AskService.LONGEST) }, voice, cancels, field, { isTyping = it }, { ask(question) },
                // While writing it empties the field; over results it goes back to the start.
                { if (isTyping) question = "" else startOver() },
                if (isChild) "Name of a surah" else if (canFollowUp) "Ask a follow-up, or something new" else if (usesAi) "Search or type a question" else "Search Daura",
            )
            LazyColumn(Modifier.weight(1f).widthIn(max = 760.dp).fillMaxWidth(), list, PaddingValues(16.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (voice.isOn) return@LazyColumn item("listening") { ListeningNow(voice, cancels, isHolding, usesAi) }
                if (voice.heardNothing || voice.wasTooSoon) item("nothing-heard") {
                    Remark(if (voice.wasTooSoon) "The mic was not ready yet. Keep holding, and speak when you see “Speak now”." else "Nothing was heard. Hold the mic and try again, or choose your language first.", Icons.Rounded.MicOff)
                }
                if (isWriting && clean.isNotEmpty()) {
                    val found = NamedScreen.find(clean, typing = true, screens)
                    if (found.isNotEmpty()) inDaura(found, ::open)
                    item("ask-heading") { Heading(if (usesAi) "Ask AI" else "Search", if (usesAi) Icons.Rounded.AutoAwesome else Icons.Rounded.Search) }
                    val subject = if (isChild) null else AskTopic.subject(clean)
                    if (subject != null) about(subject, ::ask) else item("typed") { AskRows { AskRow(clean, Icons.Rounded.Search, GREEN) { ask(clean) } } }
                } else if (state.asked.isNotEmpty() && !isTyping) {
                    spoken?.takeIf { it.wasFound && it.text.trim().take(AskService.LONGEST) == state.asked }?.let { said -> item("heard-as") { HeardAs(said, model::meant) } }
                    state.urdu?.takeIf { wantsUrdu }?.let { urdu -> item("urdu") { Words(urdu, MaterialTheme.typography.titleLarge, Modifier.fillMaxWidth().semantics { contentDescription = "Your question in Urdu: $urdu" }) } }
                    if (state.screens.isEmpty()) return@LazyColumn results(state, books, isChild, model, onOpen, { onOpen(route(it, state.library ?: return@results)) }, ::ask)
                    inDaura(state.screens, ::open)
                    AskTopic.subject(state.asked)?.takeIf { !isChild }?.let { subject ->
                        item("ask-heading") { Heading(if (usesAi) "Or ask AI" else "Or search") }
                        about(subject, ::ask)
                    }
                } else if (!isChild) {
                    if (recent.isEmpty()) youCouldAsk(::ask) else item("recent") { Recent(recent, model::clearRecent, model::remove) { item -> item.screen?.let(::open) ?: ask(item.text) } }
                    if (!usesAi) item("without-ai") { Small("Finds screens, surahs and matching words. Nothing is sent to the AI.") }
                }
            }
            val again: @Composable (Modifier) -> Unit = { modifier -> AskAgain(if (canFollowUp) "Ask a follow-up" else "Search again", modifier) { question = ""; field.requestFocus(); keyboard?.show() } }
            val isDone = state.asked.isNotEmpty() && !isWriting
            if (isChild) { if (isDone) again(Modifier.padding(16.dp, 8.dp)) } else MicBar(voice, cancels, isHolding, hint, model.voice::stop, { cancels = it }, ::press, ::letGo, ::toggle) { modifier ->
                val speaks by model.speaks.collectAsStateWithLifecycle()
                if (isDone) again(modifier) else Languages(speaks, model.voice.hasAuto, modifier, model::choose)
            }
        }
    }
    if (asksPermission) PermissionSheet { allowed ->
        asksPermission = false
        if (allowed != null) { model.allow(allowed); model.search(clean, allowed) }
    }
    voice.problem?.let { AlertDialog(model.voice::seen, title = { Text("Ask by Voice") }, text = { Text(it) }, confirmButton = { TextButton(model.voice::seen) { Text("OK") } }) }
}
/** Shorter than this is a tap. */
private const val HOLD = 350L

@Composable
private fun AiSwitch(on: Boolean, onChange: (Boolean) -> Unit) = Row(Modifier.padding(end = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp), tint = if (on) Daura.colors.green else Daura.colors.muted)
    Text("AI", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Switch(on, onChange, Modifier.semantics { contentDescription = "Use AI" })
}

// Before a question, and while it is typed

private fun LazyListScope.youCouldAsk(onAsk: (String) -> Unit) = item("could") {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Heading("You could ask")
        AskRows {
            AskRow("Ayat about patience", Icons.AutoMirrored.Rounded.MenuBook, GREEN) { onAsk("Ayat about patience") }
            Line()
            AskRow("Hadith about good character", Icons.Rounded.FormatQuote, GOLD) { onAsk("Hadith about good character") }
        }
    }
}

private fun LazyListScope.about(subject: String, onAsk: (String) -> Unit) = item("about") {
    AskRows {
        AskRow("Ayat about $subject", Icons.AutoMirrored.Rounded.MenuBook, GREEN, "Qur’an") { onAsk("Ayat about $subject") }
        Line()
        AskRow("Hadith about $subject", Icons.Rounded.FormatQuote, GOLD, "The six books") { onAsk("Hadith about $subject") }
    }
}

private fun LazyListScope.inDaura(found: List<NamedScreen.Match>, onOpen: (NamedScreen) -> Unit) = item("in-daura") {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Heading("In Daura")
        AskRows {
            found.forEachIndexed { at, match ->
                if (at > 0) Line()
                val screen = match.screen
                AskRow(screen.title, screen.icon, screen.tint, screen.place + match.other?.let { " · also called $it" }.orEmpty()) { onOpen(screen) }
            }
        }
    }
}

// Results

private fun LazyListScope.results(state: AskModel.State, books: HadithLibrary.State, isChild: Boolean, model: AskModel, onRoute: (Any) -> Unit, onOpen: (AskPlace) -> Unit, onAsk: (String) -> Unit) {
    if (state.isSearching) return item("searching-${state.asked}") { Searching(isChild) }
    message(state, isChild)?.let { item("message") { Remark(it) } }
    val library = state.library ?: return
    if (state.wantsHadith) hadith(state, books, model, onRoute)
    items(state.places, { it.id }) { place -> ResultCard(place, library, model) { onOpen(place) } }
    if (!state.wantsHadith) hadith(state, books, model, onRoute)
    if (!isChild) hadithBooks(books, model.hadith::prepare)
    if (state.isEmpty) return if (state.isFindingHadith) Unit else guidance(state.note, isChild, onAsk)
    if (isChild || state.note != null && state.note != Note.Count) return
    if (state.hasMore && !state.isFindingHadith) item("more") {
        DauraCard(onClick = model::addMore, padding = 14.dp) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                if (state.isAdding) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(if (state.isAdding) "Finding more places…" else "Show More", fontWeight = FontWeight.SemiBold, color = Daura.colors.green)
            }
        }
    }
    state.trouble?.let { item("trouble") { Remark(it) } }
    item("careful") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state.hasMore || state.places.size > 5) Small("These are some of the places about this, not all of them.")
            Small("Check that the result fits your question. For a religious ruling, please ask a scholar.")
        }
    }
}

private fun LazyListScope.hadith(state: AskModel.State, books: HadithLibrary.State, model: AskModel, onOpen: (Any) -> Unit) {
    items(state.hadith, { it.place }) { entry -> HadithResult(entry, model) { books.text?.chapterOf(entry.id)?.let { onOpen(Routes.HadithChapter(it.id, entry.id)) } } }
    if (state.isFindingHadith) item("finding-hadith") { Waiting("Looking in the hadith books…") }
}

/** While the six books cannot be searched yet: a way to get them, or how far they are. */
private fun LazyListScope.hadithBooks(books: HadithLibrary.State, onGet: () -> Unit) {
    fun percent(share: Float?) = "${((share ?: 0f) * 100).toInt()}%"
    if (books.canSearch) return
    if (books.indexing != null) return item("hadith-books") { Waiting("Getting the hadith books ready to search, ${percent(books.indexing)}") }
    if (books.progress != null) return item("hadith-books") { Waiting("Downloading the hadith books, ${percent(books.progress)}") }
    item("hadith-books") {
        DauraCard(onClick = onGet, padding = 14.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Download, null, tint = Daura.colors.green)
                Text(books.error ?: "Search hadith too: download the six books (${HadithLibrary.MEGABYTES} MB)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.green)
            }
        }
    }
}

@Composable
private fun Waiting(text: String) = Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
}

/** A hadith among the results, with its number and grade. */
@Composable
private fun HadithResult(entry: HadithEntry, model: AskModel, onOpen: () -> Unit) = DauraCard(Modifier.semantics(mergeDescendants = true) {}, onOpen) {
    val language by model.hadithLanguage.collectAsStateWithLifecycle()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.FormatQuote, null, Modifier.size(18.dp), tint = Daura.colors.goldDeep)
        Text("Hadith", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Daura.colors.goldDeep)
        entry.hadith.strength?.let { HadithGrade(it.title, it.ordinal) }
        entry.withoutGrade?.let { Badge(it, Daura.colors.muted) }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Daura.colors.muted)
    }
    Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(6.dp)) {
        Title(entry.name)
        if (entry.hadith.ar.isNotEmpty()) ArabicText(remember(entry) { entry.hadith.ar.split(' ').let { if (it.size > LONG) it.take(LONG).joinToString(" ") + " …" else entry.hadith.ar } }, size = 20.sp)
        val urdu = entry.hadith.ur
        if (language == SalahLanguage.Urdu && urdu != null) Urdu(urdu, MaterialTheme.typography.bodyMedium, Daura.colors.ink, 4)
        else Text(entry.hadith.en, style = MaterialTheme.typography.bodyMedium, maxLines = 5, overflow = TextOverflow.Ellipsis)
    }
}

internal fun message(state: AskModel.State, isChild: Boolean): String? {
    val found = !state.isEmpty
    return when (state.note) {
        Note.Limit -> "You have reached today's limit for Ask AI. " + if (found) "These match your words." else "Please try again tomorrow."
        Note.Unreachable -> "Ask AI could not be reached. " + if (found) "These match your words." else "Please try again in a little while."
        Note.Count -> if (found) "Sorry, Ask AI can't count or give statistics. These are places about your subject." else null
        Note.ByWords -> if (isChild || !found) null else "These match your words."
        else -> null
    }
}

@Composable
private fun Small(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)

@Composable
private fun Remark(text: String, icon: ImageVector = Icons.Rounded.Info) = Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
    Icon(icon, null, Modifier.size(20.dp), tint = Daura.colors.muted)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
}

/** While a question is looked up. The words change when it takes longer, so the app does not look stuck. */
@Composable
private fun Searching(isChild: Boolean) {
    var isSlow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(2000); isSlow = true }
    Row(Modifier.fillMaxWidth().padding(vertical = 40.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
        Text(if (isChild) "Finding your surah…" else if (isSlow) "Finding the right place…" else "Searching the Qur'an and hadith…", color = Daura.colors.muted)
    }
}

/** Nothing was found: what Daura can help with, and questions to start from. */
private fun LazyListScope.guidance(note: Note?, isChild: Boolean, onAsk: (String) -> Unit) {
    val (title, text) = when {
        isChild -> "Nothing found" to "Try the name of a surah."
        note == Note.Broad -> "That's a big topic" to "Ask AI finds places about one subject at a time. Try one of these, or name your own."
        note == Note.Count -> "Sorry, I can't count or give statistics" to "Ask AI can only find places in Daura. Name a subject, and it will show you places about it."
        note == Note.NotFound -> "Sorry, I can't help with that yet" to
            "Search finds ayat of the Qur'an, hadith, and the screens of Daura. For a religious ruling, please ask a scholar."
        else -> return
    }
    item("guidance") {
        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            Icon(if (isChild) Icons.Rounded.Search else if (note == Note.Count) Icons.Rounded.Numbers else Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(44.dp), tint = Daura.colors.muted)
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted, textAlign = TextAlign.Center)
        }
    }
    if (isChild) return
    if (note != Note.Broad) return youCouldAsk(onAsk)
    item("topics") {
        AskRows { TOPICS.forEachIndexed { at, topic -> if (at > 0) Line(); AskRow(topic, Icons.AutoMirrored.Rounded.MenuBook, GREEN) { onAsk(topic) } } }
    }
}

private class Look(val title: String, val icon: ImageVector, val tint: Color)

@Composable
private fun look(place: AskPlace) = when (place) {
    is AskPlace.Ayah -> Look("Qur'an", Icons.AutoMirrored.Rounded.MenuBook, Daura.colors.green)
    is AskPlace.OneDua -> Look("Dua", Icons.Rounded.VolunteerActivism, if (Daura.colors.isDark) Tints.teal else Color(0xFF1D7484))
    is AskPlace.Salah -> Look("Learn Salah", Icons.Rounded.Mosque, if (Daura.colors.isDark) Tints.orange else Color(0xFFA85400))
    is AskPlace.Arabic -> Look("Learn Arabic", Icons.Rounded.Translate, if (Daura.colors.isDark) Color(0xFF9A98F0) else Tints.indigo)
    is AskPlace.Qaida -> Look("Noorani Qaida", Icons.Rounded.Translate, Daura.colors.goldDeep)
}

@Composable
private fun ResultCard(place: AskPlace, library: AskLibrary, model: AskModel, onOpen: () -> Unit) = DauraCard(Modifier.semantics(mergeDescendants = true) {}, onOpen) {
    val look = look(place)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(look.icon, null, Modifier.size(18.dp), tint = look.tint)
        Text(look.title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = look.tint)
        if (place is AskPlace.Ayah) Badge("${place.surah}:${place.ayah}", Daura.colors.goldDeep)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Daura.colors.muted)
    }
    Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(6.dp)) {
        when (place) {
            is AskPlace.Ayah -> Ayah(place, library, model)
            is AskPlace.OneDua -> library.duas[place.slug]?.let { dua ->
                Title(dua.title)
                ArabicText(dua.arabic, size = 22.sp)
                Text(dua.meaning, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Small(dua.source)
            }
            is AskPlace.Salah -> {
                val language = SalahLanguage.of(model.salahLanguage.collectAsStateWithLifecycle().value)
                val topic = library.topic(place)
                (topic?.name ?: library.salah.chapter(place.chapter)?.name)?.let { name ->
                    if (language == SalahLanguage.Urdu) Urdu(name.ur, MaterialTheme.typography.titleMedium, Daura.colors.ink) else Title(name[language])
                }
                Text(if (topic == null) "Chapter ${place.chapter}" else "Chapter ${topic.chapter}, Lesson ${topic.number}", style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
            }
            is AskPlace.Arabic -> library.course.unit(place.unit)?.let { unit ->
                val title = place.lesson?.let { library.course.lesson(ArabicPlace(place.unit, it)) }?.title ?: unit.title
                title.ar?.let { ArabicLabel(it, size = 20.sp, color = Daura.colors.goldDeep) }
                Title(title.en)
                title.urdu?.let { Urdu(it, MaterialTheme.typography.bodyMedium, Daura.colors.muted) }
                Text("Book ${unit.book}, Unit ${unit.unit}" + if (place.lesson == null) "" else ", Lesson ${place.lesson}", style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
            }
            is AskPlace.Qaida -> QaidaBook.lessons.first { it.number == place.lesson }.let { lesson ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Title("Lesson ${lesson.number}: ${lesson.english}", Modifier.weight(1f))
                    ArabicLabel(lesson.arabic, size = 20.sp, color = Daura.colors.goldDeep)
                }
            }
        }
    }
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

/** Urdu in Nastaliq, without the marks around its Arabic words. */
@Composable
private fun Urdu(text: String, style: TextStyle, color: Color, lines: Int = Int.MAX_VALUE) = Text(
    remember(text) { text.filter { it != '{' && it != '}' } }, Modifier.fillMaxWidth(), color, textAlign = TextAlign.Right, maxLines = lines, overflow = TextOverflow.Ellipsis,
    style = style.copy(fontSize = style.fontSize * 1.12f, fontFamily = nastaliq(LocalContext.current.assets), lineHeight = TextUnit.Unspecified, letterSpacing = TextUnit.Unspecified, textDirection = TextDirection.Rtl, localeList = LocaleList("ur")),
)

@Composable
private fun Ayah(place: AskPlace.Ayah, library: AskLibrary, model: AskModel) {
    val verse = library.text.verse(place.surah, place.ayah) ?: return
    val translation by model.translation.collectAsStateWithLifecycle()
    val meaning by produceState<Pair<Translation, String?>?>(null, place, translation) { value = translation to model.meaning(place, translation) }
    Title(library.text.chapterOf(verse).name)
    // The words are in the Indo-Pak spelling, which its own font draws.
    val words = library.text.words(verse)
    ArabicText(remember(verse) { if (words.size > LONG) words.take(LONG).joinToString(" ") + " …" else words.joinToString(" ") }, size = 22.sp, font = ArabicFont.IndoPak)
    val (chosen, text) = meaning ?: return
    if (text == null) return
    if (chosen.rightToLeft) Urdu(text, MaterialTheme.typography.bodyMedium, Daura.colors.ink, 5) else Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 5, overflow = TextOverflow.Ellipsis)
    Small(chosen.translator)
}
private const val LONG = 40
