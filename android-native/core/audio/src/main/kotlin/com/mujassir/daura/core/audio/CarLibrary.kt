package com.mujassir.daura.core.audio

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.QuranText
import com.mujassir.daura.core.content.quran.ReadingPlaces
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.data.settings.SupportLanguage

/** What Android Auto lists: three tabs, with Hifz and the recitation, the surahs and the parahs. The car can start the app by itself, with nothing on the phone's screen. */
internal class CarLibrary(private val context: Context, private val quran: QuranContent, private val places: ReadingPlaces, private val settings: AppSettings) {
    /** What a row or a spoken wish starts. */
    sealed interface Wish {
        data class Hifz(val surah: Int? = null) : Wish
        data object Continue : Wish
        /** From a verse, and on through what follows. */
        data class From(val verse: Int) : Wish
    }

    val root = folder(ROOT, "Daura", null)
    private val tabs get() = listOf(folder(HOME, "Daura", R.drawable.ic_car_home), folder(SURAHS, "Surahs", R.drawable.ic_car_surahs), folder(PARAHS, "Parahs", R.drawable.ic_car_parahs))

    /** null: there is no such list. */
    suspend fun children(id: String): List<MediaItem>? {
        val text = quran.text()
        return when (id) {
            ROOT -> tabs
            HOME -> {
                val plan = HifzDrills.plan(text, settings)
                val surah = text.chapter(plan.surah)!!
                val ayat = if (plan.ayat.size == surah.ayat) "All ${surah.ayat} ayat" else if (plan.ayat.size == 1) "Ayah ${plan.ayah}" else "${plan.ayat.size} ayat"
                listOf(
                    row(HIFZ, "Hifz", "${surah.name} · $ayat", R.drawable.ic_car_hifz),
                    row(CONTINUE, "Continue Recite", (places.listening()?.verse ?: 0).let { "${text.chapterOf(it).name} · Ayah ${text.ayahOf(it)}" }, R.drawable.ic_car_play),
                )
            }
            SURAHS -> text.chapters.map { row("$SURAH${it.id}", "${it.id}. ${it.name}", "${it.meaning} · ${it.ayat} ayat") }
            PARAHS -> parahs(text).map { row("$PARAH${it.number}", "Parah ${it.number}", "From ${text.chapter(it.surah)!!.name} · Ayah ${it.ayah}") }
            else -> null
        }
    }

    suspend fun item(id: String): MediaItem? = if (id == ROOT) root else tabs.firstOrNull { it.mediaId == id } ?: listOf(HOME, SURAHS, PARAHS).firstNotNullOfOrNull { list -> children(list)?.firstOrNull { it.mediaId == id } }

    /** What a row's id stands for. */
    suspend fun wish(id: String): Wish? {
        val text = quran.text()
        return when {
            id == HIFZ -> Wish.Hifz()
            id == CONTINUE -> Wish.Continue
            id.startsWith(SURAH) -> id.removePrefix(SURAH).toIntOrNull()?.let { text.verse(it, 1) }?.let(Wish::From)
            id.startsWith(PARAH) -> id.removePrefix(PARAH).toIntOrNull()?.let { number -> parahs(text).firstOrNull { it.number == number } }?.let { Wish.From(it.verse) }
            else -> null
        }
    }

    /** What was said to the phone: "Hifz", "Hifz Al-Mulk", "Surah Yaseen", "Parah 30". Only "play Daura" goes on with the recitation. */
    suspend fun said(words: String): Wish? {
        val text = quran.text()
        val all = words.lowercase().split(Regex("[^\\p{L}\\p{N}'-]+")).filter { it.isNotEmpty() }
        val isHifz = all.any { it in hifz }
        val rest = all.filter { it !in hifz && it !in small }
        val number = rest.lastOrNull()?.toIntOrNull()
        if (!isHifz && number != null && rest.any { it in parah }) return parahs(text).firstOrNull { it.number == number }?.let { Wish.From(it.verse) }
        val name = rest.filter { it !in parah && it !in surah }.joinToString(" ")
        val found = if (name.isEmpty()) null else quran.surahSearch().find(name).firstOrNull()?.id ?: return null
        return when { isHifz -> Wish.Hifz(found); found == null -> Wish.Continue; else -> Wish.From(text.verse(found, 1)!!) }
    }

    /** They start where the app's own list starts them. */
    private fun parahs(text: QuranText) = text.parahs(settings[Settings.arabicFont] == "indopak" || settings[SupportLanguage.setting] == SupportLanguage.Urdu.key)

    private fun folder(id: String, title: String, @DrawableRes icon: Int?) = item(id, title, null, icon, MediaMetadata.Builder().setIsBrowsable(true).setIsPlayable(false).setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED))
    private fun row(id: String, title: String, about: String, @DrawableRes icon: Int? = null) =
        item(id, title, about, icon, MediaMetadata.Builder().setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC))

    private fun item(id: String, title: String, about: String?, @DrawableRes icon: Int?, metadata: MediaMetadata.Builder) = MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(metadata.setTitle(title).setDisplayTitle(title).setSubtitle(about).setArtworkUri(icon?.let(::uri)).build()).build()

    /** The car loads pictures by themselves, and takes only this kind of address. */
    private fun uri(@DrawableRes icon: Int): Uri = Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE).authority(context.packageName)
        .appendPath(context.resources.getResourceTypeName(icon)).appendPath(context.resources.getResourceEntryName(icon)).build()

    companion object {
        const val ROOT = "root"
        const val HOME = "home"
        const val SURAHS = "surahs"
        const val PARAHS = "parahs"
        const val HIFZ = "hifz"
        const val CONTINUE = "continue"
        const val SURAH = "surah/"
        const val PARAH = "parah/"

        private val hifz = setOf("hifz", "hifdh", "hifs", "practice", "practise", "memorise", "memorize", "حفظ")
        private val parah = setOf("parah", "para", "juz", "siparah", "sipara", "پارہ")
        private val surah = setOf("surah", "surat", "sura", "سورہ", "سورۃ")
        private val small = setOf("play", "start", "recite", "continue", "listen", "to", "the", "in", "on", "from", "with", "my", "daura", "quran", "qur'an", "please")
    }
}
