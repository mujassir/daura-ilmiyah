package com.mujassir.daura.core.share

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mujassir.daura.core.audio.ListenSettings
import com.mujassir.daura.core.audio.Passage
import com.mujassir.daura.core.audio.PassagePlayer
import com.mujassir.daura.core.audio.Reciter
import com.mujassir.daura.core.audio.RecitationSource
import com.mujassir.daura.core.audio.ReciterPhotos
import com.mujassir.daura.core.audio.SurahAudio
import com.mujassir.daura.core.audio.TranslationClips
import com.mujassir.daura.core.audio.Voice
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.content.prayer.SalahText
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.QuranText
import com.mujassir.daura.core.content.quran.Script
import com.mujassir.daura.core.content.quran.Translation
import com.mujassir.daura.core.content.quran.TranslationTexts
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.data.settings.SupportLanguage
import com.mujassir.daura.core.data.settings.SupportLanguages
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.media.SharedFiles
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalTime
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Opens the preview over whatever shows. The app has one [SharePreviewHost] for all its screens. */
object SharePreviews {
    private val _piece = MutableStateFlow<SharePiece?>(null)
    val piece: StateFlow<SharePiece?> = _piece.asStateFlow()
    fun open(piece: SharePiece) { _piece.value = piece }
    fun close() { _piece.value = null }
}

/** Which backgrounds are open to choose from. */
internal enum class ShareGroup { All, /** For a video only. */ Moving, Sky, Nature, Plain }

internal enum class ShareProblem(val title: String, val text: String) {
    Picture("Could Not Make the Picture", "Please try again."),
    Save("Could Not Save the Picture", "Check that there is room on this device, then try again."),
    Own("Could Not Open That Photo", "Please try another one."),
    Video("Could Not Make the Video", "Check your connection and that there is room on this device, or choose another reciter, then try again."),
    Sound("Could Not Play It", "Check your connection, or choose another reciter, then try again."),
    SaveVideo("Could Not Save the Video", "Check that there is room on this device, then try again."),
}

/** The card of an ayah, or of a dua from the Qur'an, as a video. */
internal data class ShareFilm(
    /** The surah as the reciter says it, once it is here. */
    val audio: SurahAudio? = null,
    /** How many ayat there is time for, with the translation where that is read aloud; and for the recitation alone. */
    val most: Int = 1, val longest: Int = most,
    val isFailed: Boolean = false,
    /** It failed as the recording is here, but its times do not tell where the words are. */
    val isMissing: Boolean = false,
    /** How many ayat were asked for. */
    val wanted: Int = 1,
    /** How much of it is made, 0 to 1; null when none is being made. */
    val progress: Float? = null,
    /** While its sound is heard: which card, and what of it is said. */
    val place: Passage.Place? = null,
    /** Waits for the sound to come. */
    val isLoading: Boolean = false,
    /** How many seconds the video will take; null until it is known. */
    val length: Double? = null,
) {
    val ayat get() = wanted.coerceAtMost(most)
}

internal data class ShareState(
    val piece: SharePiece, val look: ShareLook, val font: ArabicFont, val support: SupportLanguage, val translation: Translation, val reciter: Reciter = Reciter.find(0),
    val library: List<SharePhoto> = emptyList(), val loops: List<SharePhoto> = emptyList(), val own: SharePhoto? = null, val group: ShareGroup = ShareGroup.All,
    /** An ayah and those after it, by their verse index: their references, and their words in the letters of the font and in the Madinah Mushaf's own spelling. */
    val ayat: Map<Int, SalahText> = emptyMap(), val arabic: Map<Int, Map<ArabicFont, SpelledAyah>> = emptyMap(),
    /** Their translations that are here, by the translation's id and then the verse index. */
    val translated: Map<Int, Map<Int, String>> = emptyMap(), val isFailed: Boolean = false,
    /** A video is made of it, and not a picture. */
    val film: ShareFilm? = null,
    /** The picture as it is now was saved. */ val isSaved: Boolean = false, val problem: ShareProblem? = null,
) {
    val design = ShareDesign(look, font)
    /** The clip of a video, or the photo. */
    val photo get() = moving ?: own?.takeIf { it.id == look.photo } ?: library.firstOrNull { it.id == look.photo } ?: library.firstOrNull()
    val language get() = look.language(support).takeIf { it in piece.languages } ?: piece.languages.firstOrNull() ?: SalahLanguage.English
    val moving get() = loops.firstOrNull { film != null && it.id == look.moving }
    val groups get() = ShareGroup.entries.filter { it != ShareGroup.Moving || film != null }
    val photos get() = (if (film != null) library + loops else library).filter { group == ShareGroup.All || it.group == group.name.lowercase() }

    /** The ayat on the cards: one, or those of the video. */
    val verses: List<Int> get() = piece.verse?.let { first -> List(film?.ayat ?: 1) { first + it } }.orEmpty()

    /** Who reads the translation aloud in the video; null for nobody. */
    val voice: Voice? get() = if (film != null && piece.verse != null && look.showsMeaning && look.readsMeaning) Voice.of(translation.id) else null

    /** Nothing is sent before all that was asked for is on it. */
    val isReady get() = photo != null && verses.all { arabic[it]?.get(font) != null && (!look.showsMeaning || translated[translation.id]?.get(it) != null) }
    val canFilm get() = isReady && film?.audio != null

    val content get() = content(piece.verse)
    /** What is drawn: a card for each ayah, or one for a dua, with the reciter's name on those of a video. */
    val cards: List<ShareContent> get() = if (film == null) listOf(content) else verses.ifEmpty { listOf(null) }.map { verse ->
        content(verse).let { it.copy(credits = it.credits + if (it.isUrdu) "تلاوت: ${reciter.arabic}" else "Recited by ${reciter.name}") }
    }
    /** To share without a picture. */
    val plain get() = if (film == null || verses.isEmpty()) content.plain else verses.joinToString("\n\n") { content(it).plain }

    private fun content(verse: Int?): ShareContent {
        val isAyah = verse != null
        val isUrdu = look.showsMeaning && if (isAyah) translation.code == "ur" else language == SalahLanguage.Urdu
        val labels = if (isUrdu) SalahLanguage.Urdu else if (language == SalahLanguage.Urdu) SalahLanguage.English else language
        fun SalahText.label() = this[labels].ifEmpty { en }
        val parts = piece.parts.map { part ->
            fun spelled(font: ArabicFont) = arabic[verse]?.get(font)?.text
            val words = if (isAyah) spelled(font).orEmpty() else part.arabic
            ShareContent.Part(
                listOfNotNull(part.who?.label(), part.times).joinToString(" · ").ifEmpty { null },
                // The Mushaf's spelling is only for its font: as text the ayah goes as the others write it.
                if (isAyah && font == ArabicFont.Madinah) spelled(ArabicFont.System) ?: words else words, words.takeIf { isAyah && font == ArabicFont.Madinah },
                part.pronunciation?.takeIf { look.showsPronunciation && it.isNotEmpty() },
                (if (!look.showsMeaning) null else if (isAyah) translated[translation.id]?.get(verse) else part.meaning[language]).takeIf { !it.isNullOrEmpty() },
            )
        }
        return ShareContent(piece.title?.label(), parts, (ayat[verse] ?: piece.source).label(), piece.grade, piece.strength, listOfNotNull(piece.gradeBy?.label()), if (isAyah) translation.code else if (language == SalahLanguage.Urdu) "ur" else if (language == SalahLanguage.Roman) "ur-Latn" else "en", isUrdu)
    }
}

internal val Translation.code get() = when (language) { "Urdu" -> "ur"; "Tamil" -> "ta"; else -> "en" }

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SharePreviewModel @Inject constructor(
    @ApplicationContext private val context: Context, private val settings: AppSettings, private val support: SupportLanguages, private val quran: QuranContent, private val texts: TranslationTexts,
    private val photos: SharePhotos, private val cards: ShareCards, private val recitations: RecitationSource, private val videos: ShareVideos,
    private val spoken: TranslationClips, internal val clips: ShareClips, private val player: PassagePlayer,
    internal val reciterPhotos: ReciterPhotos,
) : ViewModel() {
    private val _state = MutableStateFlow<ShareState?>(null)
    internal val state: StateFlow<ShareState?> = _state.asStateFlow()
    /** The card as it is now; the last one stays until the next is drawn. */
    private val _picture = MutableStateFlow<SharePicture?>(null)
    internal val picture: StateFlow<SharePicture?> = _picture.asStateFlow()
    private val drawing = Dispatchers.Default.limitedParallelism(1)

    private data class Drawn(val contents: List<ShareContent>, val look: ShareLook, val font: ArabicFont, val photo: SharePhoto)
    /** Which of the cards shows, and what is marked on it: the first, and nothing, while no sound is heard. */
    private data class Shown(val of: Drawn, val page: Int, val marked: IntRange?, val marksMeaning: Boolean)

    private suspend fun shown(state: ShareState): Shown? {
        val of = Drawn(state.cards, state.look, state.font, state.photo ?: return null)
        val place = state.film?.place?.takeIf { it.page in of.contents.indices } ?: return Shown(of, 0, null, false)
        val marks = state.look.marksWords
        return Shown(of, place.page, if (marks && place.word > 0) letters(state, place.page, place.word, quran.text()) else null, marks && place.word == Passage.MEANING)
    }

    init {
        viewModelScope.launch { SharePreviews.piece.collectLatest(::open) }
        viewModelScope.launch {
            // The words keep their size while they are marked.
            var fitted: Pair<Drawn, List<Float?>>? = null
            _state.map { state -> state?.let { shown(it) } }.distinctUntilChanged().conflate().collect { shown ->
                _picture.value = if (shown == null) null else try {
                    withContext(drawing) {
                        val drawn = shown.of
                        val design = ShareDesign(drawn.look, drawn.font)
                        val scales = fitted?.takeIf { it.first == drawn }?.second ?: drawn.contents.map { cards.fit(it, design)?.scale }.also { fitted = drawn to it }
                        val picture = cards.draw(drawn.contents[shown.page], design, drawn.photo, scale = scales[shown.page], marked = shown.marked, marksMeaning = shown.marksMeaning, clear = drawn.photo.isMoving)
                        // Those that follow must have room too.
                        SharePicture(picture.bitmap, scales.all { it != null }, picture.space)
                    }
                } catch (reason: CancellationException) { throw reason } catch (error: Exception) { failed(ShareProblem.Picture, error); null }
            }
        }
    }

    private suspend fun open(piece: SharePiece?) {
        stopFilm()
        fetching?.cancel()
        made?.let(::forget)
        made = null
        if (piece == null) { _state.value = null; return }
        val look = try { json.decodeFromString<ShareLook>(settings[ShareLook.setting]) } catch (_: SerializationException) { ShareLook() }.openedAt(LocalTime.now().hour)
        settings[ShareLook.setting] = json.encodeToString(look)
        _state.value = ShareState(
            piece, look, font(look), support.now, translation(look), reciter(look), photos.library(), photos.loops(), photos.own(), if (look.style == ShareStyle.Plain) ShareGroup.Plain else ShareGroup.All,
        )
        if (piece.quran != null) return coroutineScope {
            launch { listen(piece) }
            launch { measure(piece) }
        }
        val verse = piece.verse ?: return
        val text = quran.text()
        val madinah = quran.madinah()
        val verses = verse until minOf(verse + ShareVideoPlan.MOST_AYAT, text.chapterOf(verse).let { it.firstVerse + it.ayat })
        val words = verses.associateWith { one ->
            val ids = text.firstWord(one) until text.lastWord(one) // without the sign that ends it
            mapOf(
                // The signs only the Indo-Pak font has are the page's, not the ayah's; and so is the star of a new quarter.
                ArabicFont.IndoPak to SpelledAyah(text.words(one).dropLast(1).map { word -> word.filter { it !in '\uE000'..'\uF8FF' }.trim() }),
                ArabicFont.Madinah to SpelledAyah(ids.map { madinah.hafs(it).replace("\u06DE", "").trim { letter -> letter.isWhitespace() || letter == '\u00A0' } }),
                ArabicFont.System to SpelledAyah(text.uthmani(one)),
            )
        }
        _state.update { it?.copy(arabic = words, ayat = verses.associateWith { one -> SharePiece.ayah(one, text).source }) }
        coroutineScope {
            launch { _state.filterNotNull().map { it.look.showsMeaning to it.translation }.distinctUntilChanged().collectLatest { (shows, translation) -> if (shows) translate(verses, translation) } }
            launch { listen(piece) }
            launch { measure(piece) }
        }
    }

    /** While a video is made of it, with whichever reciter is chosen. */
    private suspend fun listen(piece: SharePiece): Unit =
        _state.filterNotNull().map { it.reciter.takeIf { _ -> it.film != null } }.distinctUntilChanged().collectLatest { reciter -> if (reciter != null) listen(piece, reciter) }

    private fun passage(piece: SharePiece, ayat: Int, audio: SurahAudio, text: QuranText): Passage? =
        piece.quran?.let { Passage.of(audio.timings, it, text) } ?: piece.verse?.let { Passage.of(audio.timings, it, ayat, audio.reciter, text) }

    private suspend fun translate(verses: IntRange, translation: Translation) {
        if (_state.value?.translated?.containsKey(translation.id) != false) return
        _state.update { it?.copy(isFailed = false) }
        val text = quran.text()
        val words = try { texts.surah(text.surahOf(verses.first), translation.id) } catch (_: IOException) { null }
        _state.update { state ->
            if (words == null) state?.copy(isFailed = true)
            else state?.copy(translated = state.translated + (translation.id to verses.mapNotNull { one -> words.getOrNull(text.ayahOf(one) - 1)?.let { one to it } }.toMap()))
        }
    }

    /** Finds when the reciter says it, and how many ayat after it there is time for. */
    private suspend fun listen(piece: SharePiece, reciter: Reciter) {
        film { it.copy(audio = null, isFailed = false, isMissing = false, length = null) }
        val text = quran.text()
        val surah = piece.quran?.s ?: text.surahOf(piece.verse ?: return)
        val audio = try { recitations.surah(reciter.id, surah) } catch (_: IOException) { null }
        // A reciter's recording may not have the ayah, or not say when its words are said.
        val has = audio != null && passage(piece, 1, audio, text) != null
        val most = if (has && piece.verse != null) Passage.most(audio.timings, piece.verse, ShareVideoPlan.MOST_AYAT, ShareVideoPlan.MOST_SECONDS, reciter.id, text) else 1
        film { if (has) it.copy(audio = audio, most = most, longest = most) else it.copy(isFailed = true, isMissing = audio != null) }
    }

    /** What the length of the video follows from. */
    private data class Measured(val audio: SurahAudio, val longest: Int, val ayat: Int, val voice: Voice?)

    /** Finds how long the video will be, before it is made, and how many ayat there is time for. */
    private suspend fun measure(piece: SharePiece) = _state.filterNotNull().map { state -> state.film?.let { film -> film.audio?.let { Measured(it, film.longest, film.ayat, state.voice) } } }
        .distinctUntilChanged().collectLatest { it ?: return@collectLatest
            val (audio, longest, _, voice) = it
            val text = quran.text()
            val passages = (1..longest).mapNotNull { count -> passage(piece, count, audio, text) }
            val verses = (passages.lastOrNull() ?: return@collectLatest).verses.map { one -> one.verse }
            val found = mutableListOf<Double>()
            if (voice != null) {
                if (verses.take(it.ayat).any { one -> spoken.known(voice, text.surahOf(one), text.ayahOf(one)) == null }) film { film -> film.copy(length = null) }
                // A few at a time: only as many are fetched as there is time for. And up to the first that could not be reached: from there on the length is not known.
                for (some in verses.chunked(3)) {
                    val lengths = coroutineScope { some.map { one -> async { try { spoken.seconds(voice, text.surahOf(one), text.ayahOf(one)) } catch (_: IOException) { null } } }.awaitAll() }
                    found += lengths.takeWhile { one -> one != null }.filterNotNull()
                    if (null in lengths || ShareVideoPlan.most(passages, found) < found.size) break
                }
            }
            val most = ShareVideoPlan.most(passages, found.takeIf { voice != null })
            film { film ->
                val count = film.wanted.coerceAtMost(most)
                film.copy(most = most, length = if (voice != null && found.size < count) null else passages.getOrNull(count - 1)?.let { passage -> ShareVideoPlan(passage, found.take(count)).seconds })
            }
        }

    private var trying: Job? = null
    internal fun tryAgain() {
        val state = _state.value ?: return
        trying?.cancel()
        trying = viewModelScope.launch {
            if (state.film?.isFailed == true) listen(state.piece, state.reciter)
            if (state.piece.verse == null) return@launch
            if (state.look.showsMeaning) state.arabic.keys.let { if (it.isNotEmpty()) translate(it.min()..it.max(), state.translation) }
        }
    }

    private fun font(look: ShareLook) = ArabicFont.of(look.arabicFont ?: settings[Settings.arabicFont])
    private fun reciter(look: ShareLook) = Reciter.find(look.reciter ?: settings[ListenSettings.reciter])
    private fun translation(look: ShareLook) = look.translation(support.now, settings[ListenSettings.translation])

    internal fun change(edit: (ShareLook) -> ShareLook) {
        stopFilm()
        val state = _state.updateAndGetOrNull { it.copy(look = edit(it.look), isSaved = false).let { new -> new.copy(font = font(new.look), translation = translation(new.look), reciter = reciter(new.look)) } } ?: return
        settings[ShareLook.setting] = json.encodeToString(state.look)
    }

    /** With the translation read aloud, one that has a recording is chosen, in the language of the last if there is one. */
    internal fun read(isOn: Boolean) {
        val state = _state.value ?: return
        val voiced = voiced
        val other = if (isOn && Voice.of(state.translation.id) == null) voiced.firstOrNull { it.language == state.translation.language } ?: voiced.first() else null
        change { look -> (other?.let { look.choose(it, state.support) } ?: look).copy(readsMeaning = isOn, showsMeaning = isOn || look.showsMeaning) }
    }

    /** One that has no recording is not read aloud. */
    internal fun choose(translation: Translation) {
        val support = _state.value?.support ?: return
        change { look -> look.choose(translation, support).let { if (Voice.of(translation.id) == null) it.copy(readsMeaning = false) else it } }
    }

    private inline fun MutableStateFlow<ShareState?>.updateAndGetOrNull(edit: (ShareState) -> ShareState): ShareState? { update { it?.let(edit) }; return value }

    // Backgrounds

    internal fun open(group: ShareGroup) = _state.update { it?.copy(group = group) }

    internal fun use(style: ShareStyle) {
        val state = _state.value ?: return
        change { it.copy(style = style) }
        open(if (style == ShareStyle.Plain) ShareGroup.Plain else if (state.group == ShareGroup.Plain) ShareGroup.All else state.group)
    }

    internal fun use(ground: ShareGround) = change { it.copy(ground = ground, style = ShareStyle.Plain) }

    /** The photo stays chosen under a clip, for a picture. */
    internal fun use(photo: SharePhoto) = change { it.copy(photo = if (photo.isMoving) it.photo else photo.id, moving = photo.id.takeIf { photo.isMoving }, style = if (it.style == ShareStyle.Plain) ShareStyle.Photo else it.style) }

    internal fun keep(uri: Uri) = viewModelScope.launch {
        val photo = try { photos.keep(uri) } catch (error: IOException) { return@launch failed(ShareProblem.Own, error) } catch (error: SecurityException) { return@launch failed(ShareProblem.Own, error) }
        _state.update { it?.copy(own = photo) }
        use(photo)
    }

    internal fun removeOwn() = viewModelScope.launch {
        val own = _state.value?.own ?: return@launch
        _state.update { it?.copy(own = null) }
        change { if (it.photo == own.id) it.copy(photo = ShareLook().photo) else it }
        photos.removeOwn()
    }

    internal suspend fun thumbnail(photo: SharePhoto): Bitmap? = withContext(Dispatchers.IO) { try { photos.thumbnail(photo) } catch (_: IOException) { null } }

    /** The first picture of a clip, in the cut that suits its space. */
    internal suspend fun still(space: ShareSpace): Bitmap? = withContext(Dispatchers.IO) { try { photos.still(space) } catch (_: IOException) { null } }

    private var fetching: Job? = null
    /** The clip behind the card; null where it comes with the app. One that was chosen before it is not waited for any more. */
    internal fun fetch(clip: ShareClip?) {
        fetching?.cancel()
        fetching = if (clip == null) null else viewModelScope.launch { try { clips.get(clip) } catch (error: IOException) { Log.w("Daura", "Share preview: ${clip.name}", error) } }
    }

    // The video

    /** What the last one was made of, and where it is. [isSent]: another app may still be reading it. */
    private class Made(val of: List<Any?>, val file: File, var isSent: Boolean = false)
    private var made: Made? = null
    private var filming: Job? = null

    private fun film(edit: (ShareFilm) -> ShareFilm) = _state.update { state -> state?.film?.let { state.copy(film = edit(it)) } ?: state }

    /** A picture, or a video. */
    internal fun show(isVideo: Boolean) {
        stopFilm()
        _state.update { it?.copy(film = if (isVideo) it.film ?: ShareFilm() else null, group = if (!isVideo && it.group == ShareGroup.Moving) ShareGroup.All else it.group, isSaved = false) }
    }

    /** How many ayat, from the one that is shared on. */
    internal fun recite(ayat: Int) {
        stopFilm()
        film { it.copy(wanted = ayat) }
        _state.update { it?.copy(isSaved = false) }
    }

    /** Stops making it, or playing it. What is half made is gone. */
    internal fun stopFilm() {
        filming?.cancel()
        filming = null
        film { it.copy(progress = null, place = null, isLoading = false) }
    }

    /** Its sound is only heard over its card. A video goes on being made. */
    internal fun leave() { if (_state.value?.film?.place != null) stopFilm() }

    /** Only the sound: the reciter and, where that is chosen, the translation after each ayah. No video is made for it. */
    internal fun play() {
        stopFilm()
        val state = _state.value ?: return
        val audio = state.film?.audio ?: return
        film { it.copy(place = Passage.Place(0, 0), isLoading = true) }
        filming = viewModelScope.launch {
            try {
                val text = quran.text()
                val passage = passage(state.piece, state.film.ayat, audio, text) ?: throw IOException("The recording does not have these words")
                val meanings = state.voice?.let { voice -> passage.verses.map { spoken.uri(voice, text.surahOf(it.verse), text.ayahOf(it.verse)) } }.orEmpty()
                player.play(audio, passage, meanings, ShareVideoPlan.PAUSE, { waits -> film { it.copy(isLoading = waits) } }) { place -> film { it.copy(place = place) } }
            } catch (reason: CancellationException) { throw reason } catch (error: IOException) { failed(ShareProblem.Sound, error) }
            film { it.copy(place = null, isLoading = false) }
        }
    }

    /** The letters of a word on one of the cards, as the reciter's times call it by a number. */
    private fun letters(state: ShareState, page: Int, said: Int, text: QuranText): IntRange? {
        // A dua is written as in the Indo-Pak mushaf, whichever font it has.
        if (state.piece.quran != null) return SpelledAyah(state.piece.parts.single().arabic.split(' ')).words.getOrNull(said - 1)
        val script = when (state.font) { ArabicFont.IndoPak -> Script.IndoPak; ArabicFont.Madinah -> Script.Madinah; ArabicFont.System -> Script.Uthmani }
        val verse = state.verses.getOrNull(page) ?: return null
        return state.arabic[verse]?.get(state.font)?.words?.getOrNull(text.wordAt(verse, said, script) - 1)
    }

    /** Makes the video of exactly what is chosen now, unless it is there already. */
    private fun film(problem: ShareProblem, then: suspend (File) -> Unit) {
        stopFilm()
        filming = viewModelScope.launch {
            try {
                then(filmed() ?: return@launch)
            } catch (reason: CancellationException) { throw reason } catch (error: Exception) { failed(problem, error) }
        }
    }

    private suspend fun filmed(): File? {
        val state = _state.value?.takeIf { it.canFilm } ?: return null
        val audio = state.film?.audio ?: return null
        val of = listOf(state.cards, state.look, state.font, state.photo, state.reciter, state.voice)
        made?.takeIf { it.of == of && it.file.exists() }?.let { return it.file }
        made?.let(::forget)
        made = null
        val text = quran.text()
        val passage = passage(state.piece, state.verses.size, audio, text) ?: throw IOException("The recording does not have these words")
        val all = state.cards.mapIndexed { page, content -> ShareVideoCard(content) { said -> letters(state, page, said, text) } }
        // Once it was stopped it has nothing more to say.
        val job = currentCoroutineContext().job
        fun tell(done: Float?) = film { if (job.isActive) it.copy(progress = done) else it }
        tell(0f)
        try {
            val meanings = state.voice?.let { voice -> passage.verses.map { spoken.file(voice, text.surahOf(it.verse), text.ayahOf(it.verse)) } }.orEmpty()
            return videos.make(all, state.design, state.photo!!, audio, passage, meanings, ::tell).also { made = Made(of, it) }
        } finally { tell(null) }
    }

    /** Another app may be reading it from now on. */
    private fun sent(file: File) { made?.takeIf { it.file == file }?.isSent = true }

    /** One that was not sent is of no more use. */
    private fun forget(old: Made) { if (!old.isSent) viewModelScope.launch(Dispatchers.IO) { old.file.parentFile?.deleteRecursively() } }

    // Doing it

    /** The picture of exactly what is chosen now, also where the one on the screen is still being drawn. */
    private suspend fun made(): Bitmap? {
        val state = _state.value?.takeIf { it.isReady } ?: return null
        return withContext(drawing) { cards.draw(state.content, state.design, state.photo!!) }.takeIf { it.fits }?.bitmap
    }

    private fun act(problem: ShareProblem, work: suspend (Bitmap) -> Unit) = viewModelScope.launch {
        try {
            work(made() ?: return@launch)
        } catch (reason: CancellationException) { throw reason } catch (error: Exception) { failed(problem, error) }
    }

    private suspend fun file(picture: Bitmap): File = withContext(Dispatchers.IO) {
        File(SharedFiles.folder(context), "Daura.png").apply { outputStream().use { if (!picture.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("The picture could not be written") } }
    }

    /** [from]: the screen the phone's list of apps opens over. */
    internal fun share(from: Context) {
        if (_state.value?.film != null) film(ShareProblem.Video) { sent(it); SharedFiles.share(from, it, "video/mp4") }
        else act(ShareProblem.Picture) { SharedFiles.share(from, file(it), "image/png") }
    }

    /** To Pictures/Daura or Movies/Daura, which an app may add to without asking. */
    internal fun save() {
        if (_state.value?.film != null) film(ShareProblem.Video) { video ->
            try {
                keep(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), "mp4", "video/mp4", Environment.DIRECTORY_MOVIES) { out -> video.inputStream().use { it.copyTo(out) } }
            } catch (error: IOException) { failed(ShareProblem.SaveVideo, error) }
        } else act(ShareProblem.Save) { picture ->
            keep(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), "png", "image/png", Environment.DIRECTORY_PICTURES) { out ->
                if (!picture.compress(Bitmap.CompressFormat.PNG, 100, out)) throw IOException("The picture could not be written")
            }
        }
    }

    private suspend fun keep(collection: Uri, ending: String, type: String, folder: String, write: (OutputStream) -> Unit) {
        withContext(Dispatchers.IO) {
            val all = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "Daura ${System.currentTimeMillis()}.$ending")
                put(MediaStore.MediaColumns.MIME_TYPE, type)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Daura")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = all.insert(collection, values) ?: throw IOException("The gallery took nothing")
            try {
                all.openOutputStream(uri).use { write(it ?: throw IOException("The gallery took nothing")) }
                all.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (error: Exception) { all.delete(uri, null, null); throw error }
        }
        _state.update { it?.copy(isSaved = true) }
    }

    internal fun shareText(from: Context) {
        stopFilm()
        val text = _state.value?.takeIf { it.isReady }?.plain ?: return
        from.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    private fun failed(problem: ShareProblem, error: Exception) {
        Log.w("Daura", "Share preview: ${problem.name}", error)
        _state.update { it?.copy(problem = problem) }
    }
    internal fun seen() = _state.update { it?.copy(problem = null) }

    private companion object { val json = Json { ignoreUnknownKeys = true; coerceInputValues = true } }
}
