package com.mujassir.daura.feature.ask

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.BlurCircular
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.ImportContacts
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Mosque
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.mujassir.daura.core.content.arabic.hasArabicCourse
import com.mujassir.daura.core.content.quran.MushafKind
import com.mujassir.daura.core.data.people.Stage
import com.mujassir.daura.core.data.people.Who
import com.mujassir.daura.core.design.Routes
import com.mujassir.daura.core.design.Tints

/** White on it is readable in light and dark. */
internal val GREEN = Color(0xFF1F6438)
internal val GOLD = Color(0xFF835D18)

/**
 * A screen of Daura that search can open, found by its name on the phone. Nothing of it is asked of the AI. The same names as the
 * iPhone app's `AskScreens.swift`.
 */
enum class NamedScreen(
    val title: String,
    /** Where it is found without searching. */
    val place: String,
    val icon: ImageVector, val tint: Color, val route: Any,
    /** What else people call it, in English, Roman Urdu, Urdu and Arabic. */
    vararg val others: String,
) {
    Prayer(
        "Prayer Times", "Today", Icons.Rounded.Schedule, GREEN, Routes.Prayer,
        "prayer times", "salah times", "namaz times", "namaz ke auqat", "fajr", "dhuhr", "zuhr", "asr", "maghrib", "isha", "نماز کے اوقات", "اوقات نماز", "أوقات الصلاة", "مواقيت الصلاة",
    ),
    Tracker(
        "Prayer Tracker", "Today", Icons.Rounded.CheckCircle, Tints.teal, Routes.Tracker,
        "prayer tracker", "salah tracker", "namaz tracker", "prayer log", "نماز کا ریکارڈ",
    ),
    Salah(
        "Learn Salah", "Learn", Icons.Rounded.Mosque, Tints.orange, Routes.LearnSalah,
        "learn salah", "learn prayer", "prayer", "how to pray", "namaz", "salat", "learn namaz", "نماز سیکھیں", "نماز", "تعلم الصلاة", "الصلاة",
    ),
    Alert(
        "Salah Alert", "Settings", Icons.Rounded.Notifications, Tints.red, Routes.SalahAlert,
        "prayer alerts", "salah alert", "adhan", "azan", "iqamah times", "notifications", "reminders", "اذان", "اقامت", "الأذان",
    ),
    Qibla(
        "Qibla", "Today", Icons.Rounded.Explore, GREEN, Routes.Qibla,
        "qibla", "kaaba", "direction", "compass", "kiblah", "قبلہ", "القبلة",
    ),
    Tasbeeh(
        "Tasbeeh", "Today", Icons.Rounded.BlurCircular, Tints.brown, Routes.Tasbeeh,
        "tasbeeh", "tasbih", "dhikr", "zikr", "azkar", "تسبیح", "ذکر", "اذکار", "تسبيح", "الأذكار",
    ),
    Reading(
        "Read the Qur’an", "Qur’an", Icons.AutoMirrored.Rounded.MenuBook, GREEN, Routes.FlowingReader(),
        "read the quran", "quran", "flowing text", "tilawat", "قرآن", "قرآن پڑھیں", "القرآن",
    ),
    Mushaf15(
        MushafKind.Fifteen.title, "Qur’an", Icons.Rounded.Book, GREEN, Routes.Mushaf(MushafKind.Fifteen.key),
        "15 line mushaf", "fifteen line", "mushaf", "مصحف",
    ),
    Mushaf16(
        MushafKind.Sixteen.title, "Qur’an", Icons.AutoMirrored.Rounded.LibraryBooks, Tints.brown, Routes.Mushaf(MushafKind.Sixteen.key),
        "16 line mushaf", "sixteen line", "mushaf", "مصحف",
    ),
    MushafMadinah(
        MushafKind.Madinah.title, "Qur’an", Icons.Rounded.ImportContacts, Tints.sea, Routes.Mushaf(MushafKind.Madinah.key),
        "madinah mushaf", "medina mushaf", "mushaf", "مصحف المدينة", "مصحف",
    ),
    Qaida(
        Stage.Qaida.title, "Learn", Icons.Rounded.AutoStories, Tints.brown, Routes.Qaida(),
        "noorani qaida", "nurani qaida", "alphabet", "letters", "نورانی قاعدہ", "القاعدة النورانية",
    ),
    Nazra(
        Stage.Nazra.title, "Learn", Icons.Rounded.Mic, Tints.red, Routes.Nazra(),
        "nazra", "practice tilawat", "recite", "ناظرہ قرآن", "ناظرہ",
    ),
    Hifz(
        Stage.Hifz.title, "Learn", Icons.Rounded.Psychology, Tints.purple, Routes.Hifz(),
        "hifz", "memorize", "memorise", "حفظ", "حفظ قرآن",
    ),
    Arabic(
        "Learn Arabic", "Learn", Icons.Rounded.Translate, Tints.indigo, Routes.LearnArabic,
        "learn arabic", "arabic language", "عربی سیکھیں", "تعلم العربية",
    ),
    Duas(
        "Duas", "Learn", Icons.Rounded.VolunteerActivism, Tints.teal, Routes.LearnDuas,
        "duas", "supplications", "دعائیں", "أدعية",
    ),
    Hadith(
        "Hadith", "Hadith", Icons.Rounded.FormatQuote, Tints.sea, Routes.LearnHadith,
        "hadith", "hadees", "hadith books", "bukhari", "muslim", "احادیث", "حدیث", "الحديث",
    ),
    Tazkiyah(
        "Self Tazkiyah", "Learn", Icons.Rounded.Spa, Tints.pink, Routes.Tazkiyah,
        "self tazkiyah", "tazkia", "self review", "تزکیہ نفس", "تزكية النفس",
    ),
    Recitations(
        "Offline Recitations", "Settings", Icons.Rounded.DownloadForOffline, Tints.blue, Routes.OfflineRecitations,
        "offline recitations", "download reciters", "reciters", "qari", "قاری",
    ),
    Tajweed(
        "Tajweed Colours", "Settings", Icons.Rounded.Palette, Tints.purple, Routes.TajweedColours,
        "tajweed colours", "tajweed colors", "tajwid", "تجوید", "التجويد",
    ),
    WhatsNew(
        "What’s New", "Settings", Icons.Rounded.AutoAwesome, Tints.orange, Routes.WhatsNew,
        "whats new", "new features", "updates",
    ),
    Settings(
        "Settings", "Daura", Icons.Rounded.Settings, Tints.gray, Routes.Settings,
        "settings", "options", "preferences", "location", "dark mode", "language", "ترتیبات", "الإعدادات",
    );

    /** A child's profile opens what is on their own Today and Learn, and nothing else. */
    fun isFor(who: Who) = when (this) {
        Qaida -> Stage.Qaida in who.places
        Nazra -> Stage.Nazra in who.places
        Hifz -> Stage.Hifz in who.places
        Arabic -> who.hasArabicCourse && !who.isChildView
        Prayer, Tracker, Qibla, Tasbeeh, Reading -> true
        else -> !who.isChildView
    }

    data class Match(
        val screen: NamedScreen,
        /** What matched, when it was not the title: "Learn · also called namaz". */
        val other: String? = null,
        /** The whole question is its name, so there is nothing else to look for. */
        val isWhole: Boolean = false,
    )

    companion object {
        fun of(who: Who) = entries.filter { it.isFor(who) }

        /** The screens a question names. While someone types ([typing]), the last word may be only begun. */
        fun find(question: String, typing: Boolean, among: List<NamedScreen>, limit: Int = 4): List<Match> {
            val all = AskLibrary.words(question)
            val wanted = all.filter { it !in asking }
            if (wanted.isEmpty() || typing && wanted.last().length < 2) return emptyList()

            /** 3 for the whole name, 2 when it starts with the words, 1 when it has them; null when it does not. */
            fun fit(name: String): Int? {
                val words = AskLibrary.words(name)
                if (words == wanted || words == all) return 3
                // Not typed but said or sent: a longer question that only mentions a screen is about something else.
                if (!typing) return null
                val left = words.toMutableList()
                wanted.forEachIndexed { at, word ->
                    val found = left.indexOfFirst { it == word || at == wanted.lastIndex && it.startsWith(word) }
                    if (found < 0) return null
                    left.removeAt(found)
                }
                return if (words.first().startsWith(wanted[0])) 2 else 1
            }

            return among.mapNotNull { screen ->
                val title = fit(screen.title)
                val other = screen.others.mapNotNull { name -> fit(name)?.let { name to it } }.maxByOrNull { it.second }
                val best = maxOf(title ?: 0, other?.second ?: 0)
                if (best == 0) null else Match(screen, if (title == null) other?.first else null, best == 3) to best * 2 + if (title == null) 0 else 1
            }.sortedByDescending { it.second }.take(limit).map { it.first }
        }

        /** What is said around a screen's name: "open the qibla", "نماز کے اوقات دکھائیں". */
        internal val asking = AskLibrary.words("open show go take me to the my screen page please kholo kholein dikhao dikhaein کھولو کھولیں دکھاؤ دکھائیں دکھاو افتح اعرض").toSet()
    }
}

/** Questions to finish what someone is typing: "pray" becomes "Ayat about prayer". */
object AskTopic {
    val topics = listOf(
        "patience", "prayer", "parents", "paradise", "gratitude", "good character", "charity", "forgiveness", "fasting", "friendship", "kindness",
        "knowledge", "marriage", "death", "honesty", "hope", "hardship", "anger", "backbiting", "trust in Allah", "repentance", "neighbours",
        "orphans", "the Day of Judgement", "zakat", "hajj", "sabr", "shukr", "tawakkul",
    )

    /** The subject of a short question in Latin letters; null for anything longer or in other letters, which is asked as it is. */
    fun subject(typed: String): String? {
        val words = AskLibrary.subject(typed).lowercase().split(' ').filter { word -> word.isNotEmpty() && !AskLibrary.words(word).all { it in NamedScreen.asking } }
        val subject = words.joinToString(" ")
        if (subject.length < 3 || words.size > 2 || !subject.all { it in 'a'..'z' || it == ' ' }) return null
        if (listOf("hadith", "hadees", "surah").any { it in subject }) return null
        return topics.firstOrNull { it.lowercase().startsWith(subject) } ?: subject
    }
}

/** Something searched for or opened before, as it is shown under Recent. */
data class AskRecent(
    /** As it is kept, to take it away again: "open tasbeeh" and "Tasbeeh" are one, the screen. */
    val kept: List<String>, val kind: Kind,
    val screen: NamedScreen? = null,
) {
    enum class Kind { Screen, Ayat, Hadith, Other }
    val text get() = kept.first()

    /** What is kept without this one. */
    fun removedFrom(all: List<String>) = all.filter { it !in kept }

    companion object {
        /** Newest first. What only names a screen of Daura is that screen, once. */
        fun list(kept: List<String>, screens: List<NamedScreen>): List<AskRecent> =
            kept.map { of(it, screens) }.groupBy { it.screen ?: it.text }.values.map { same -> same.first().copy(kept = same.map { it.text }) }

        private fun of(text: String, screens: List<NamedScreen>): AskRecent {
            // "Mushaf" is the name of three: that is a search, not one of them.
            val named = NamedScreen.find(text, typing = false, screens).filter { it.isWhole }.map { it.screen }
            val screen = named.firstOrNull { it.title.equals(text, ignoreCase = true) } ?: named.singleOrNull()
            val words = AskLibrary.words(text)
            val kind = when {
                screen != null -> Kind.Screen
                words.any { it in hadith } -> Kind.Hadith
                words.any { it in ayat } || reference.matches(text) -> Kind.Ayat
                else -> Kind.Other
            }
            return AskRecent(listOf(text), kind, screen)
        }
        private val hadith = AskLibrary.words("hadith hadees hadis ahadith حديث حدیث احادیث أحاديث").toSet()
        private val ayat = AskLibrary.words("ayah ayat verse verses surah quran آیت آیات آية آيات سورہ سورة قرآن القرآن").toSet()
        private val reference = Regex("\\s*\\p{Nd}+\\s*:\\s*\\p{Nd}+\\s*")
    }
}

/** What script a question is in. */
object AskText {
    /** Letters Urdu has and Arabic does not. */
    private const val URDU = "ٹڈڑںھہےۓیکگچپژ"
    fun isUrdu(text: String) = text == "اردو" || text.any { it in URDU }
    fun isRightToLeft(text: String) = text.firstOrNull(Char::isLetter)?.code?.let { it in 0x0590..0x08FF || it in 0xFB50..0xFEFC } == true
}
