package com.mujassir.daura.core.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mujassir.daura.core.audio.ListenSettings
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.Translation
import com.mujassir.daura.core.content.quran.TranslationTexts
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.media.SharedFiles
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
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

/** Which backgrounds are open to choose from, and Shuffle keeps to. */
internal enum class ShareGroup { All, Sky, Nature, Plain }

/** What was done with the picture last, to say so on its button. */
internal enum class ShareDone { Save, Copy }

internal enum class ShareProblem(val title: String, val text: String) {
    Picture("Could Not Make the Picture", "Please try again."),
    Save("Could Not Save the Picture", "Check that there is room on this device, then try again."),
    Own("Could Not Open That Photo", "Please try another one."),
}

internal data class ShareState(
    val piece: SharePiece, val look: ShareLook, val font: ArabicFont, /** The app's own, until one is chosen here. */ val translation: Translation,
    val library: List<SharePhoto> = emptyList(), val own: SharePhoto? = null, val group: ShareGroup = ShareGroup.All,
    /** An ayah's words in the letters of the font, and in the Madinah Mushaf's own spelling. */
    val arabic: Map<ArabicFont, String> = emptyMap(),
    /** An ayah's translations that are here, by their ids. */
    val translated: Map<Int, String> = emptyMap(), val isFailed: Boolean = false,
    /** The look before Shuffle. */
    val before: ShareLook? = null, val done: ShareDone? = null, val problem: ShareProblem? = null,
) {
    val design = ShareDesign(look, piece.kind, font)
    val photo get() = own?.takeIf { it.id == look.photo } ?: library.firstOrNull { it.id == look.photo } ?: library.firstOrNull()
    val language get() = (look.language?.let(SalahLanguage::of) ?: piece.language).takeIf { it in piece.languages } ?: piece.languages.firstOrNull() ?: SalahLanguage.English
    val photos get() = library.filter { group == ShareGroup.All || it.group == group.name.lowercase() }

    /** Nothing is sent before all that was asked for is on it. */
    val isReady get() = photo != null && (piece.verse == null || arabic[font] != null && (!look.showsMeaning || translated[translation.id] != null))

    val content: ShareContent get() {
        val isAyah = piece.verse != null
        val isUrdu = look.showsMeaning && if (isAyah) translation.code == "ur" else language == SalahLanguage.Urdu
        val labels = if (isUrdu) SalahLanguage.Urdu else if (language == SalahLanguage.Urdu) SalahLanguage.English else language
        fun com.mujassir.daura.core.content.prayer.SalahText.label() = this[labels].ifEmpty { en }
        val credits = listOfNotNull(
            piece.gradeBy?.label(),
            if (!look.showsMeaning || piece.kind != SharePiece.Kind.Ayah) null
            else if (isAyah) "Translation: ${translation.translator}"
            // The Urdu of the verse of the day is his; its English is the app's own.
            else if (language == SalahLanguage.Urdu) "Translation: Muhammad Junagarhi" else null,
        )
        val parts = piece.parts.map { part ->
            val words = if (isAyah) arabic[font].orEmpty() else part.arabic
            ShareContent.Part(
                listOfNotNull(part.who?.label(), part.times).joinToString(" · ").ifEmpty { null },
                // The Mushaf's spelling is only for its font: as text the ayah goes as the others write it.
                if (isAyah && font == ArabicFont.Madinah) arabic[ArabicFont.System] ?: words else words, words.takeIf { isAyah && font == ArabicFont.Madinah },
                part.pronunciation?.takeIf { look.showsPronunciation && it.isNotEmpty() },
                (if (!look.showsMeaning) null else if (isAyah) translated[translation.id] else part.meaning[language]).takeIf { !it.isNullOrEmpty() },
            )
        }
        return ShareContent(piece.title?.label(), parts, piece.source.label(), piece.grade, piece.strength, credits, if (isAyah) translation.code else if (language == SalahLanguage.Urdu) "ur" else if (language == SalahLanguage.Roman) "ur-Latn" else "en", isUrdu)
    }
}

internal val Translation.code get() = when (language) { "Urdu" -> "ur"; "Tamil" -> "ta"; else -> "en" }

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SharePreviewModel @Inject constructor(
    @ApplicationContext private val context: Context, private val settings: AppSettings, private val quran: QuranContent, private val texts: TranslationTexts,
    private val photos: SharePhotos, private val cards: ShareCards,
) : ViewModel() {
    private val _state = MutableStateFlow<ShareState?>(null)
    internal val state: StateFlow<ShareState?> = _state.asStateFlow()
    /** The card as it is now; the last one stays until the next is drawn. */
    private val _picture = MutableStateFlow<SharePicture?>(null)
    internal val picture: StateFlow<SharePicture?> = _picture.asStateFlow()
    /** The photos Shuffle has not shown yet, for each group. */
    private val waiting = mutableMapOf<ShareGroup, List<String>>()
    private val drawing = Dispatchers.Default.limitedParallelism(1)

    private data class Drawn(val content: ShareContent, val look: ShareLook, val kind: SharePiece.Kind, val font: ArabicFont, val photo: SharePhoto)

    init {
        viewModelScope.launch { SharePreviews.piece.collectLatest(::open) }
        viewModelScope.launch {
            _state.map { state -> state?.photo?.let { Drawn(state.content, state.look, state.piece.kind, state.font, it) } }.distinctUntilChanged().conflate().collect { drawn ->
                _picture.value = if (drawn == null) null else try {
                    withContext(drawing) { cards.draw(drawn.content, ShareDesign(drawn.look, drawn.kind, drawn.font), drawn.photo) }
                } catch (reason: CancellationException) { throw reason } catch (error: Exception) { failed(ShareProblem.Picture, error); null }
            }
        }
    }

    private suspend fun open(piece: SharePiece?) {
        if (piece == null) { _state.value = null; return }
        val look = try { json.decodeFromString<ShareLook>(settings[ShareLook.setting]) } catch (_: SerializationException) { ShareLook() }
        _state.value = ShareState(
            piece, look, font(look), translation(look), photos.library(), photos.own(), if (look.style(piece.kind) == ShareStyle.Plain) ShareGroup.Plain else ShareGroup.All,
        )
        val verse = piece.verse ?: return
        val text = quran.text()
        val madinah = quran.madinah()
        val ids = text.firstWord(verse) until text.lastWord(verse) // without the sign that ends it
        // The star of a new quarter is the page's, not the ayah's; and so are the signs only the Indo-Pak font has.
        val hafs = ids.map(madinah::hafs).filter(String::isNotEmpty).joinToString(" ").replace("\u06DE", "").trim { it.isWhitespace() || it == '\u00A0' }
        val indoPak = text.words(verse).dropLast(1).joinToString(" ").filter { it !in '\uE000'..'\uF8FF' }.trim()
        val words = mapOf(ArabicFont.IndoPak to indoPak, ArabicFont.Madinah to hafs, ArabicFont.System to text.uthmani(verse).joinToString(" "))
        _state.update { it?.copy(arabic = words) }
        _state.filterNotNull().map { it.look.showsMeaning to it.translation }.distinctUntilChanged().collectLatest { (shows, translation) -> if (shows) translate(verse, translation) }
    }

    private suspend fun translate(verse: Int, translation: Translation) {
        if (_state.value?.translated?.containsKey(translation.id) != false) return
        _state.update { it?.copy(isFailed = false) }
        val text = quran.text()
        val words = try { texts.surah(text.surahOf(verse), translation.id).getOrNull(text.ayahOf(verse) - 1) } catch (_: IOException) { null }
        _state.update { if (words == null) it?.copy(isFailed = true) else it?.copy(translated = it.translated + (translation.id to words)) }
    }

    private var trying: Job? = null
    internal fun tryAgain() {
        val state = _state.value ?: return
        trying?.cancel()
        trying = viewModelScope.launch { state.piece.verse?.let { translate(it, state.translation) } }
    }

    private fun font(look: ShareLook) = ArabicFont.of(look.arabicFont ?: settings[Settings.arabicFont])
    private fun translation(look: ShareLook) = Translation.find(look.translation ?: settings[ListenSettings.translation]) ?: Translation.offered.first()

    internal fun change(edit: (ShareLook) -> ShareLook) {
        val state = _state.updateAndGetOrNull { it.copy(look = edit(it.look), done = null).let { new -> new.copy(font = font(new.look), translation = translation(new.look)) } } ?: return
        settings[ShareLook.setting] = json.encodeToString(state.look)
    }

    private inline fun MutableStateFlow<ShareState?>.updateAndGetOrNull(edit: (ShareState) -> ShareState): ShareState? { update { it?.let(edit) }; return value }

    // Backgrounds

    internal fun open(group: ShareGroup) = _state.update { it?.copy(group = group) }

    internal fun use(style: ShareStyle) {
        val state = _state.value ?: return
        change { it.with(state.piece.kind, style) }
        open(if (style == ShareStyle.Plain) ShareGroup.Plain else if (state.group == ShareGroup.Plain) ShareGroup.All else state.group)
    }

    internal fun use(ground: ShareGround) = _state.value?.let { state -> change { it.copy(ground = ground).with(state.piece.kind, ShareStyle.Plain) } }

    internal fun use(photo: SharePhoto) = _state.value?.let { state ->
        val kind = state.piece.kind
        change { it.copy(photo = photo.id).run { if (style(kind) == ShareStyle.Plain) with(kind, ShareStyle.first(kind).takeIf { first -> first != ShareStyle.Plain } ?: ShareStyle.Photo) else this } }
    }

    /** Another photo of the open group, and none twice before all were shown. */
    internal fun shuffle() {
        if (_state.value?.group == ShareGroup.Plain) open(ShareGroup.All)
        val state = _state.value ?: return
        val now = state.look.photo.takeIf { state.design.style != ShareStyle.Plain }
        val left = waiting[state.group].orEmpty().filter { it != now }.ifEmpty { state.photos.map { it.id }.filter { it != now }.shuffled() }
        val next = state.photos.firstOrNull { it.id == left.lastOrNull() } ?: return
        waiting[state.group] = left.dropLast(1)
        change { it.copy(shade = 0f, blur = 0f, ink = 0) }
        use(next)
        _state.update { it?.copy(before = state.look) }
    }

    /** Brings back the background from before Shuffle, and nothing else that was changed since. */
    internal fun undo() {
        val state = _state.value ?: return
        val before = state.before ?: return
        change { it.copy(photo = before.photo, shade = before.shade, blur = before.blur, ink = before.ink).with(state.piece.kind, before.style(state.piece.kind)) }
        _state.update { it?.copy(before = null, group = if (it.design.style == ShareStyle.Plain) ShareGroup.Plain else it.group) }
    }

    internal fun keep(uri: Uri) = viewModelScope.launch {
        val photo = try { photos.keep(uri) } catch (error: IOException) { return@launch failed(ShareProblem.Own, error) } catch (error: SecurityException) { return@launch failed(ShareProblem.Own, error) }
        _state.update { it?.copy(own = photo, before = null) }
        use(photo)
    }

    internal fun removeOwn() = viewModelScope.launch {
        val own = _state.value?.own ?: return@launch
        _state.update { it?.copy(own = null, before = null) }
        change { if (it.photo == own.id) it.copy(photo = ShareLook().photo) else it }
        photos.removeOwn()
    }

    internal suspend fun thumbnail(photo: SharePhoto): Bitmap? = withContext(Dispatchers.IO) { try { photos.thumbnail(photo) } catch (_: IOException) { null } }

    // Doing it

    /** The picture of exactly what is chosen now, also where the one on the screen is still being drawn. */
    private suspend fun made(): Bitmap? {
        val state = _state.value?.takeIf { it.isReady } ?: return null
        return withContext(drawing) { cards.draw(state.content, state.design, state.photo!!) }.takeIf { it.fits }?.bitmap
    }

    private fun act(problem: ShareProblem, done: ShareDone? = null, work: suspend (Bitmap) -> Unit) = viewModelScope.launch {
        try {
            work(made() ?: return@launch)
            _state.update { it?.copy(done = done) }
        } catch (reason: CancellationException) { throw reason } catch (error: Exception) { failed(problem, error) }
    }

    private suspend fun file(picture: Bitmap): File = withContext(Dispatchers.IO) {
        File(SharedFiles.folder(context), "Daura.png").apply { outputStream().use { if (!picture.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("The picture could not be written") } }
    }

    /** [from]: the screen the phone's list of apps opens over. */
    internal fun share(from: Context) = act(ShareProblem.Picture) { SharedFiles.share(from, file(it), "image/png") }

    internal fun copy() = act(ShareProblem.Picture, ShareDone.Copy) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file(it))
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newUri(context.contentResolver, "Daura", uri))
    }

    /** To Pictures/Daura, which an app may add to without asking. */
    internal fun save() = act(ShareProblem.Save, ShareDone.Save) { picture ->
        withContext(Dispatchers.IO) {
            val all = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "Daura ${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Daura")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = all.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: throw IOException("The gallery took no picture")
            try {
                all.openOutputStream(uri).use { if (it == null || !picture.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("The picture could not be written") }
                all.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            } catch (error: Exception) { all.delete(uri, null, null); throw error }
        }
    }

    internal fun shareText(from: Context) {
        val text = _state.value?.takeIf { it.isReady }?.content?.plain ?: return
        from.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    private fun failed(problem: ShareProblem, error: Exception) {
        Log.w("Daura", "Share preview: ${problem.name}", error)
        _state.update { it?.copy(problem = problem) }
    }
    internal fun seen() = _state.update { it?.copy(problem = null) }

    private companion object { val json = Json { ignoreUnknownKeys = true; coerceInputValues = true } }
}
