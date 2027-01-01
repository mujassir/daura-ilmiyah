package com.mujassir.daura.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.FormatLineSpacing
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FamilyRestroom
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Mosque
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TabletAndroid
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurCircular
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mujassir.daura.core.data.BuildConfig
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.FeatureRow
import com.mujassir.daura.core.design.SettingsGroup
import com.mujassir.daura.core.design.Tints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** This build has a family service, so a parent can sign in. */
private val hasFamily = BuildConfig.FAMILY_API_URL.isNotEmpty()

private class News(val title: String, val text: String, val icon: ImageVector, val tint: Color)

@Composable
fun WhatsNewScreen(onBack: () -> Unit) = Page("What’s New", onBack) {
    val green = Daura.colors.green
    val gold = Daura.colors.goldDeep
    News(
        "Version 1.1.12",
        News("Android Auto", "Play any surah or parah on your car’s screen, or go on where you stopped.", Icons.Rounded.DirectionsCar, gold),
        News("A new Search", "Tap the search button on Today and type, or hold the mic, ask in Urdu, English or Arabic, and let go to search. It also opens the app’s screens by name.", Icons.Rounded.Mic, green),
        News("Share an ayah as a video", "Choose Video in the share preview for a short video with the reciter’s voice. The translation can be heard too, and the background can move. Duas from the Qur’an can be shared this way as well.", Icons.Rounded.Videocam, gold),
        News("A new Qibla", "The dial is a map of the world that turns with your device, and a prayer mat points to the Kaaba. The screen turns green when you face it.", Icons.Rounded.Explore, green),
        News("Morning and evening azkar", "Tick off the duas of the morning and the evening each day, in Tasbeeh and in Duas, and add or remove duas in the lists. The shortest come first.", Icons.Rounded.WbTwilight, gold),
        News("Quiz certificates", "My quizzes keeps your earlier results and your certificates, ready to share. In the live quiz you can change your answer until the time is up.", Icons.Rounded.WorkspacePremium, green),
    )
    News(
        "Version 1.1.11",
        News("Join the quiz late", "Daura Live Quiz has started without you? Join until the last question opens. You start at the next question, and your score is out of the questions you play.", Icons.Rounded.EmojiEvents, gold),
        News("See how far the quiz is", "While a quiz is on, its card in Learn Salah shows which question is on and how many are left.", Icons.Rounded.HourglassTop, green),
    )
    News(
        "Version 1.1.10",
        News("Tick off your tasbeeh", "The Tasbeeh screen has ticks in place of the counter: one after each salah, for the 33, 33 and 34, and one for each dhikr said 100 times a day.", Icons.Rounded.BlurCircular, Tints.brown),
        News("Day and Week", "See one day, or seven days at a glance, and go back two weeks. On Today and on the Prayer screen.", Icons.Rounded.CalendarMonth, green),
        News("Your earlier counts", "A day on which you reached 100 of a once-a-day dhikr is ticked for you. The other counts are not carried over.", Icons.Rounded.CheckCircle, Tints.teal),
    )
    News(
        "Version 1.1.9",
        News("Tasbeeh", "Count your dhikr with a tap: the tasbeeh after salah with its 33, 33 and 34, three more with a target of 100, or a free counter with no target. Earlier Days shows the last two weeks. On Today and on the Prayer screen.", Icons.Rounded.BlurCircular, Tints.brown),
        News("Self Tazkiyah", "A private self-review, in Learn: 40 practices with their ayat and hadith, questions to ask yourself, your own plans and a daily review. You can lock it, and what you write stays on this device.", Icons.Rounded.Spa, Tints.pink),
        News("Try a Quiz demo", "Three practice questions, 15 seconds each, on your phone alone. Nothing is saved, and these questions are never in the real quiz. Find it on the Daura Live Quiz page.", Icons.Rounded.EmojiEvents, gold),
        News("Your quiz report", "After the quiz, see every answer with a link to its lesson, and share your report as a PDF.", Icons.Rounded.PictureAsPdf, Tints.red),
        News("Find Ayah", "Select words of the Qur’an in another app, or read them off a page with Google Lens, then choose Share and Find Ayah. Daura opens the ayah, or lists the places when the words are in more than one.", Icons.Rounded.TravelExplore, Tints.blue),
        News("Shortcuts on the app icon", "Press and hold Daura’s icon for Continue Reading, Prayer Times and Prayer Tracker.", Icons.Rounded.GridView, Tints.teal),
        News("Enroll with name only", "Give just your name and the quiz language, and set reminders. You can delete the enrollment at any time.", Icons.Rounded.PersonAdd, Tints.blue),
        News("Practise as any speaker", "In Learn Arabic, a dialogue between men only or women only can now be practised as one of its speakers by name, or with a partner, Side by Side or Face to Face.", Icons.Rounded.Group, Tints.indigo),
        News("Bug fixes and improvements", "Between questions the quiz now tells you that your answer is in, or that you missed it, and that the next one is loading. A quiz still to come says Today or Tomorrow.", Icons.Rounded.AutoAwesome, Tints.teal),
    )
    News(
        "Version 1.1.8",
        News("Daura Live Quiz", "A live quiz on Learn Salah, in Learn. Everyone gets the same question at the same time, in English, Urdu or Roman Urdu. Enroll with your email to be considered for the prize round, or just play.", Icons.Rounded.EmojiEvents, gold),
        News("Voice feedback", "A few kind words when you finish a Nazra or Hifz practice, a lesson or a quiz. Choose the voice and language, or turn it off, in Settings.", Icons.Rounded.RecordVoiceOver, Tints.teal),
        News("Repeat up to 50 times", "Turn the dial in Nazra and in the lesson setup. In Hifz practice the reciter can repeat your ayat too.", Icons.Rounded.Repeat, Tints.indigo),
        News("Where each ruku ends", "The ruku sign stands at its last ayah, with its number in the surah, its ayat and its number in the parah. In the mushafs it is in the margin.", Icons.Rounded.Flag, green),
    )
    News(
        "Version 1.1.7",
        News("Salah alert with iqamah", "Set the iqamah time of each salah, and get an alert at the salah time, at iqamah or at both. In your notifications a bar can fill until iqamah.", Icons.Rounded.NotificationsActive, green),
        News("New widgets", "Prayer Times shows the prayer now, the time left until the next and the other prayers, with their names and the Hijri date in your supporting language, and Hadith of the Day has a widget too. The Learning widget is gone.", Icons.Rounded.GridView, Tints.teal),
        News("Pinch to zoom", "Use two fingers to make the ayat larger or smaller, or to zoom a mushaf page. In Reading Mode too.", Icons.Rounded.FormatSize, Tints.indigo),
        News("Hadith of the Day", "A new hadith each day, on Today.", Icons.Rounded.FormatQuote, gold),
        News("Find your place", "Reading Mode opens again where you were, and the words blink so you can find them.", Icons.Rounded.Restore, green),
        News("More duas", "Six more, for the funeral prayer and Qunoot in Witr. 109 in all.", Icons.Rounded.VolunteerActivism, Tints.orange),
        News("Pronunciation on or off", "Show or hide it from the menu of Duas.", Icons.Rounded.Translate, Tints.indigo),
        News("Updates inside the app", "Daura tells you of a new version and downloads it while you read.", Icons.Rounded.SystemUpdate, Tints.gray),
        News("Better Arabic practice", "Say a line with red words again until they turn green.", Icons.Rounded.RecordVoiceOver, Tints.red),
    )
    News(
        "Version 1.1.6",
        News("Hadith tab, 14 books", "The books of hadith have a tab of their own, and eight more join the first six, such as Riyad as-Salihin and Mishkat. Each downloads when you first open it.", Icons.Rounded.AutoStories, gold),
        News("Share as a picture", "Share an ayah, hadith or dua as a picture, with your choice of photo, style and translation.", Icons.Rounded.Share, Tints.purple),
        News("Surahs and parahs", "The Qur’an tab lists surahs and parahs, and a parah opens as a page of its own that runs on through its surahs.", Icons.AutoMirrored.Rounded.MenuBook, gold),
        News("Search from Today", "Tap the search button on Today to look in the Qur’an and hadith. One button turns the AI on or off, and your recent searches are kept on this device.", Icons.Rounded.TravelExplore, Tints.blue),
        News("More duas", "23 new ones from the hadith, 103 in all.", Icons.Rounded.VolunteerActivism, Tints.orange),
    )
    News(
        "Version 1.1.5",
        News("Six hadith books", "Bukhari, Muslim, Abu Dawud, Tirmidhi, Nasa’i and Ibn Majah, in Arabic, English and Urdu. They download once and then open without internet. In Learn, under Hadith.", Icons.Rounded.AutoStories, gold),
        News("Hadith in Ask AI", "Ask in your own words, and Ask AI also suggests sahih and hasan hadith from the six books.", Icons.Rounded.TravelExplore, Tints.purple),
        News("Two new reciters", "Muhammad Ayyub and Ali Al-Hudhaify.", Icons.Rounded.GraphicEq, Tints.teal),
        News("Tamil translations", "The Qur’an in Tamil, by Abdul Hameed Baqavi and by Omar Sharif.", Icons.Rounded.Translate, Tints.blue),
        News("New Duas screen", "Easier to find and learn a dua.", Icons.Rounded.VolunteerActivism, Tints.orange),
    )
    News(
        "Version 1.1.4",
        News("Reading Mode", "The Qur’an over the whole screen, moving up by itself at your speed. Its button is next to the play button.", Icons.Rounded.FormatLineSpacing, gold),
        News("Highlight with mic", "In Reading Mode, read aloud: the words light up as you say them and the page keeps your pace. Nothing is judged or recorded.", Icons.Rounded.Mic, Tints.red),
        News("Mark where you stopped", "In Reading Mode, with the mic off, press and hold a word. Its place is kept, and a green tick shows it. Hold it again to take the mark away.", Icons.Rounded.CheckCircle, green),
        News("Back to your ayah", "Close Daura while in Reading Mode and it opens there again: at your mark, or with the mic on at the ayah you last read. The words blink twice.", Icons.Rounded.Restore, Tints.indigo),
        News("Reading and listening", "Each keeps its own place in the Qur’an, with a card of its own on Today. Continue Reading opens straight in Reading Mode.", Icons.AutoMirrored.Rounded.MenuBook, green),
        News("View Options", "Ayat running on or each on a new line, the text size, the line height, ayah numbers and translation. In the menu of a surah.", Icons.Rounded.FormatSize, Tints.teal),
        News("Hadith", "Short sahih and hasan hadith in Learn, each with its sound, meaning, book and grade.", Icons.Rounded.FormatQuote, Tints.sea),
        News("Tajweed colours", "See the rules in colour while you read a surah ayah by ayah. Choose the Tarteel, Mushaf or Qamar colours in Settings, under Tajweed Colours.", Icons.Rounded.Palette, Tints.orange),
        News("Tajweed in Urdu", "With Urdu as your supporting language, tajweed is explained in Urdu.", Icons.Rounded.Translate, Tints.blue),
        News("Verse of the day in Urdu", "On Today and in its widget, in your supporting language.", Icons.Rounded.FormatQuote, green),
        News("A simpler surah screen", "The surah’s name in your Arabic font, and one menu with View Options and practice.", Icons.AutoMirrored.Rounded.MenuBook, gold),
        News("The next prayer at a glance", "Prayer Times opens with a ring that fills up to the next prayer.", Icons.Rounded.Schedule, Tints.indigo),
        News("Clearer location updates", "Update Location now tells you what it found, or what to turn on.", Icons.Rounded.MyLocation, Tints.teal),
        News("Made for tablets", "A list of sections at the side, two columns, and the mushaf as an open book when the tablet is on its side.", Icons.Rounded.TabletAndroid, Tints.gray),
    )
    News(
        "Version 1.1.0",
        News("Ask AI", "Ask in your own words, typed or spoken, and Daura opens the ayah, dua or lesson. It finds places in the app and does not write answers. It has its own tab; prayer times now open from Today.", Icons.Rounded.TravelExplore, green),
        News("Learn Salah", "The prayer in 64 short lessons, in English, Urdu or Roman Urdu. Daura remembers which ones you have read.", Icons.Rounded.Mosque, Tints.orange),
        News("Duas", "80 duas in short sets, each with its sound, meaning and source. Search them, and go on where you stopped.", Icons.Rounded.VolunteerActivism, Tints.teal),
        News("Supporting Language", "Choose Urdu in Settings to see Urdu names in Learn, and Urdu in Learn Salah and Duas.", Icons.Rounded.Language, Tints.blue),
        News("Arabic practice, word by word", "Follow each word as you say a dialogue, then get a report to share as sound, video or paper. Tap a word to hear it said correctly, then as you said it.", Icons.Rounded.RecordVoiceOver, Tints.indigo),
    )
    News(
        "Version 1.0.0",
        News("Daura for Android", "The Qur’an, the prayer, and lessons for you and your children, in one app without ads.", Icons.AutoMirrored.Rounded.MenuBook, green),
        News("Nazra Quran and Practice Hifz", "Recite and have each word checked, right on your phone.", Icons.Rounded.Mic, Tints.red),
        News("Noorani Qaida", "Tap a letter to hear it, or let the page play from the top.", Icons.Rounded.Translate, gold),
        News("Learn Arabic", "Four books of dialogues, words and quizzes, with meanings in English and Urdu. Practise a dialogue out loud, alone or with a partner. In Learn.", Icons.Rounded.RecordVoiceOver, Tints.indigo),
        News("Lessons day by day", "Plan lessons for each child, choose the days off, and follow their scores and progress.", Icons.Rounded.EventNote, green),
        News("Quizzes", "Choose what a quiz covers, how much it asks and the passing marks. The app picks at random, and your child answers without the reciter’s help.", Icons.Rounded.Checklist, Tints.orange),
        News("Profiles on one device", "Share one phone with your children. Each opens their own lessons with a tap; you plan in Myself, which you can lock. In Settings, under Account Setup.", Icons.Rounded.Group, Tints.blue),
        if (hasFamily) News("Family", "Plan a lesson on your phone and it appears on your child’s own device. See who practised today, their scores and what they missed. In Settings, under Account Setup.", Icons.Rounded.FamilyRestroom, green) else null,
        News("Prayer times and tracker", "Times for where you are, reminders, and a streak for the five prayers.", Icons.Rounded.Schedule, Tints.teal),
        News("Qibla compass", "A compass card with the Kaaba marked, and a tap when you face it.", Icons.Rounded.Explore, green),
        News("Widgets", "Prayer times, the prayer tracker, the Qur’an and lessons on your Home Screen.", Icons.Rounded.GridView, Tints.indigo),
        News("Appearance", "Choose System, Light or Dark in Settings.", Icons.Rounded.Contrast, Tints.gray),
    )
}

@Composable
private fun News(version: String, vararg all: News?) = SettingsGroup(version) {
    all.filterNotNull().forEachIndexed { index, one ->
        if (index > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = Daura.colors.line)
        FeatureRow(one.title, one.icon, one.tint, Modifier.padding(vertical = 4.dp), subtitle = one.text)
    }
}

/**
 * What really happens to a person's data. It must agree with the Data safety form on Google Play.
 * [family]: the build has a family service. Without one, nothing is said about signing in, syncing or connecting a device.
 */
internal fun privacyTexts(family: Boolean = hasFamily): List<String> = listOf(
    "Daura has no ads and no analytics, and does not sell your information. " +
        if (family) "It works fully without an account; nothing below about families applies unless a parent signs in." else "There are no accounts.",
    "Your approximate location is used on this phone to work out prayer times and the Qibla, only after you ask for it, and is not sent to Daura. Finding it, and the name of the place, is done by the phone’s own location services, which Google runs on most phones. Without it, prayer times come from your time zone.",
    "In the Noorani Qaida, Nazra Quran and Practice Hifz, your recitation is checked on this phone and is not sent anywhere for that. In practice on your own, and in Learn Arabic, a recording is held in memory for your report, and saved as a temporary file only when you share it. Recordings of lessons are kept on this phone so you can review them, until you delete them, and leave it only when you share" + (if (family) ", or if a parent turns on syncing them under Account Setup." else "."),
    "The camera is used only if you turn on Record video for a Noorani Qaida lesson, or Require camera for a quiz" + (if (family) ", or to scan the code that connects a child’s device" else "") + ". The clips of your child are kept on this phone with the lesson’s recordings, are left out of backups, and leave it only inside a lesson video that you choose to share" + (if (family) ", or if a parent turns on Sync Video Recording under Account Setup" else "") + ". Deleting an attempt or its recordings deletes them." +
        if (family) " The code is read on this phone by Google’s scanner, which may send Google technical figures about how it runs, but not the picture." else "",
    "Ask AI works only after you allow it. Your question is then sent through Daura’s service on Cloudflare to Claude, an AI made by Anthropic, which names the matching places in the app. Your last two questions and the places found for them go with it, so you can ask a follow-up, and so do short pieces of the hadith found on this phone; the app forgets them when you clear the question or close it. A random number for this phone goes with it to Daura’s service, to limit how much is asked in a day; your name, voice and children’s details do not. Daura’s service does not keep the questions. Anthropic normally deletes them within 30 days. A child’s profile never uses the AI. You can turn it off with the AI switch on Search. Your last six searches are kept only on this phone, so you can search again, until you take them away.",
    "When you ask by voice, the phone’s own speech recognition turns it into text. In Auto it is given the same sound for each language, and Daura keeps the sound only until the words are found. On most phones that is Google’s, which may send the sound to Google under its own privacy policy. A child’s profile has no asking by voice.",
    "Without the AI, search looks for your words in the app, and sends them to Daura’s server to find matching ayat. A child’s search stays on the phone.",
    "Qur’an text, translations, recitations, lesson audio and the speech checker are downloaded from Quran.com, MP3Quran.net, QuranEnc.com, EveryAyah.com and Daura’s own servers. Like any website, those servers see your internet address when you download.",
    "Your settings, reading place, prayer log, lessons and results are kept on this phone. If you have turned on Android’s backup, they are part of it, encrypted, in your own Google account. Recordings, clips and downloads are not. You can turn off location, microphone, camera and notifications for Daura in the phone’s settings.",
    "If you share this phone with your children, you can lock your part with your fingerprint, face or screen lock. Android checks it; Daura only learns whether it was you.",
)

internal fun familyPrivacyTexts(): List<String> = listOf(
    "A parent can sign in, with Google or an email address, to share lessons with a child’s device. Daura then keeps on its server: the parent’s email address and name; each child’s name and age as the parent entered them; the lessons planned; and each result, which is when the child practised, for how long, the score, and which letters, words or ayat were missed. A parent agrees to this before anything about a child is sent.",
    "With Google, Google tells Daura the parent’s email address and name, and learns that they signed in to Daura.",
    "A child does not sign in and gives no email address. Their device is connected with a one-time code from the parent’s device, and a parent can disconnect it at any time.",
    "Voice recordings stay on the child’s device unless a parent turns on Sync Voice Recording. They are then kept on Daura’s server so the parent can listen, until the attempt or the family’s data is deleted.",
    "Camera clips stay on the child’s device unless a parent turns on Sync Video Recording. Small copies of the clips of Noorani Qaida lessons and quizzes are then sent over Wi-Fi so the parent can watch, and are deleted from Daura’s server after 30 days, or sooner with the attempt or the family’s data.",
    "Only the parents of a family and each child’s own device can see this. It is not used for advertising or tracking. To alert a parent when a lesson is finished, the device’s notification address is kept on Daura’s server, and Google’s Firebase Cloud Messaging delivers the alert. In a family that also uses other kinds of phone, the maker of that phone delivers it there.",
    "A parent can delete the family’s data, or their account, in Settings under Account Setup, Account and Data. It is removed from the server at once and from backups within 30 days.",
)

/** The policy on the web, the same address as in the Play Console. Google Play asks for a link to it in the app. */
private const val PRIVACY_POLICY = "https://mujassir.com/daura-ilmiyah/privacy/"
private const val TERMS = "https://mujassir.com/daura-ilmiyah/terms/"

@Composable
fun PrivacyScreen(onBack: () -> Unit) = Page("Privacy", onBack) {
    WebLink("Read the Full Privacy Policy", PRIVACY_POLICY)
    privacyTexts().forEach { Paragraph(it) }
    if (hasFamily) {
        Heading("Family")
        familyPrivacyTexts().forEach { Paragraph(it) }
    }
}

/** Opens in the browser. A phone without one keeps the text on the screen. */
@Composable
private fun WebLink(title: String, address: String) {
    val context = LocalContext.current
    OutlinedButton({
        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address))) } catch (_: ActivityNotFoundException) { }
    }, Modifier.heightIn(min = 48.dp)) { Text(title) }
}

@Composable
fun TermsScreen(onBack: () -> Unit) = Page("Terms of Service", onBack) {
    WebLink("Read the Full Terms", TERMS)
    Paragraph("Daura is for learning to read the Qur’an and for the prayer. Use it for your own study.")
    Paragraph("Recitations, translations and lesson material belong to their owners. Use them for your own study.")
    Paragraph("Prayer times, the Qibla, and translations are aids. Check them against a reliable local source when the result matters.")
    Paragraph("The app is provided as it is. Features can change as Daura is updated.")
    HorizontalDivider(color = Daura.colors.line)
    Heading("Sources and credits")
    credits.forEach { Small(it) }
    HorizontalDivider(color = Daura.colors.line)
    Heading("Licences")
    val context = LocalContext.current
    val licences by produceState(emptyList<String>()) { value = licences(context) }
    // In pieces, as one text of this length is slow to lay out.
    SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { licences.forEach { Small(it) } } }
    Small(LIBRARIES)
}

private val credits = listOf(
    "Qur’an text and the 15-line and 16-line Indo-Pak page layouts: Quranic Universal Library (qul.tarteel.ai).",
    "Madinah Mushaf: King Fahd Glorious Quran Printing Complex, with its page layout and lettering from Quran.com.",
    "Recitations, word timings and reciters’ photos: Quran.com. Recitations of Muhammad Ayyub and Ali Al-Hudhaify: MP3Quran.net. Photo of Ali Al-Hudhaify: from a video by the YouTube channel آيات (youtube.com/watch?v=RNuE0D6Bb-M), cropped, licensed under CC BY 3.0 (creativecommons.org/licenses/by/3.0). Ayah recordings: EveryAyah.com.",
    "Translations: Quran.com and QuranEnc.com. Recorded translations: EveryAyah.com and QuranEnc.com. Tamil translation by Omar Sharif, abridged, and its recording: QuranEnc.com, version 1.0.2.",
    "The six hadith books: Arabic, English and numbers from Sunnah.com; grades by the scholars named with each hadith. Urdu translations: Maulana Dawud Raz (Bukhari), Sultan Mahmood Jalalpuri (Muslim) and Dr. Abdur Rahman Farywai (Nasa’i, Abu Dawud, Tirmidhi and Ibn Majah), by way of the Hadith API of fawazahmed0 and IslamicUrduBooks.com.",
    "The other hadith books: Arabic, English, numbers and grades from Sunnah.com. Urdu translations from IslamicUrduBooks.com: Maulana Abdul Aziz Alavi (Bulugh al-Maram), Maulana Usman Muneeb (Al-Adab al-Mufrad), Shaykh Abdus Sattar al-Hammad (Mishkat), Allama Waheed uz-Zaman (Muwatta Malik) and Maulana Abdus Samad Rialvi (Shama’il). Where a hadith says so, its Urdu is from HadeethEnc.com.",
    "Noorani Qaida pages: original by Qamar Apps (qamarapps.com), cover redesigned and some pages removed, licensed under CC BY-SA 4.0 (creativecommons.org/licenses/by-sa/4.0).",
    "Prayer times: Umm al-Qura method, calculated on this phone.",
    // The names in share-photos/photos.json.
    "Photos of the share cards: Sunrise by Harsh Kumar, Sunset by afjapa, Night by Leticia Signorin, Clouds by Andre Moura, Waterfall by Vadimsadovski, Mountains by Nandu Vasudevan, Sea by Matheus Bertelli, Desert by El habib El aabbassi, Forest by Peter Steiner, all from Pexels (pexels.com).",
)

/** The licences of the speech model, the Qur'an font and the Urdu font, which ask to be shown with them. */
private suspend fun licences(context: Context): List<String> = withContext(Dispatchers.IO) {
    listOf("recite-license.txt", "uthmanic-hafs-license.txt", "noto-nastaliq-urdu-license.txt").flatMap { name ->
        context.assets.open(name).bufferedReader().use { it.readText() }.trim().split(Regex("\\n\\s*\\n"))
    }
}

private const val LIBRARIES = "Daura is built with Kotlin, AndroidX, Jetpack Compose, Media3, Hilt, OkHttp and ZXing, under the Apache License 2.0 " +
    "(apache.org/licenses/LICENSE-2.0), and with ONNX Runtime, copyright Microsoft Corporation, under the MIT License (opensource.org/license/mit). " +
    "The hadith books are read with XZ for Java, under the 0BSD License, and SQLite, which is in the public domain."

@Composable
private fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) = DauraScreen(title, onBack) { padding ->
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(14.dp), content = content)
}

@Composable
private fun Paragraph(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge, color = Daura.colors.ink)

@Composable
private fun Small(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = Daura.colors.ink)

@Composable
private fun Heading(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
