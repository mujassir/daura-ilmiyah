package com.mujassir.daura.feature.quiz

import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.mujassir.daura.core.content.prayer.SalahBook
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.Nastaliq

/** The gold of the quiz on the green card, the same in light and dark. */
internal val Gold = Color(0xFFE3BC6B)
/** Words on the gold, and on the white of a button on the green card. */
internal val OnGold = Color(0xFF133C29)

/** No wider than reads well. */
internal val QuizWidth = 600.dp

/** A page in one column. [end] stands at the bottom of the window while there is room, and scrolls with the rest when there is not. */
@Composable
internal fun Page(padding: PaddingValues, end: @Composable ColumnScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) = BoxWithConstraints(
    Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(), Alignment.TopCenter,
) {
    val height = maxHeight
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = QuizWidth).fillMaxWidth().heightIn(min = height).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), Arrangement.SpaceBetween) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), content = content)
            Column(Modifier.fillMaxWidth().padding(top = 20.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally, end)
        }
    }
}

@Composable
internal fun BigTitle(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Daura.colors.ink)

@Composable
internal fun CardTitle(text: String, modifier: Modifier = Modifier) = Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)

@Composable
internal fun Note(text: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) = Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted, textAlign = align)

/** The one thing to do on a page. */
@Composable
internal fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, colors: ButtonColors = ButtonDefaults.buttonColors(), onClick: () -> Unit) =
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled, colors = colors) { Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }

@Composable
internal fun SecondButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    MainButton(text, modifier, enabled, ButtonDefaults.buttonColors(containerColor = Daura.colors.green.copy(alpha = 0.12f), contentColor = Daura.colors.green), onClick)

/** What a way to play gives, and what it does not. */
@Composable
internal fun Point(text: String, isGiven: Boolean = true) = Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
    Icon(if (isGiven) Icons.Rounded.Check else Icons.Rounded.Close, if (isGiven) null else "No:", Modifier.size(22.dp), tint = if (isGiven) Daura.colors.green else Daura.colors.muted)
    Text(text, style = MaterialTheme.typography.bodyLarge, color = Daura.colors.ink)
}

/** Why something did not work. TalkBack says it by itself. */
@Composable
internal fun Problem(text: String?, modifier: Modifier = Modifier) {
    if (text != null) Text(text, modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = Daura.colors.red)
}

/** Shown wherever a prize is spoken of: Google Play asks for it. */
internal const val ORGANISER = "The organiser of Daura runs this quiz and approves the prize players. Google does not run it, sponsor it or take part in it."

@Composable
internal fun OrganiserNote(hasRules: Boolean = false, onRules: () -> Unit = {}) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(ORGANISER, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted, textAlign = TextAlign.Center)
    if (hasRules) TextButton(onRules) { Text("Prize rules") }
}

/** Words of the quiz in the player's language, or in one that they have. */
@Composable
internal fun QuizWords(text: QuizText, language: SalahLanguage, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) = when (text.shownIn(language)) {
    SalahLanguage.Urdu -> Nastaliq(text[language], modifier, style, color)
    else -> Text(
        text[language], modifier, color, textAlign = TextAlign.Left,
        // Urdu in Latin letters, so that TalkBack does not read it as English.
        style = style.copy(localeList = LocaleList(if (text.shownIn(language) == SalahLanguage.Roman) "ur-Latn" else "en"), textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
    )
}

/** From the right in Urdu. */
@Composable
internal fun InDirection(language: SalahLanguage, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides if (language == SalahLanguage.Urdu) LayoutDirection.Rtl else LayoutDirection.Ltr, content)

/** The animations are turned off in the phone's settings. */
@Composable
internal fun rememberStill(): Boolean {
    val context = LocalContext.current
    return remember(context) { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Such as "Chapter 4: Humility, and looking at the place of sajdah". null while neither is known. */
internal fun SalahBook.placeName(chapter: Int?, lesson: String?): String? {
    val topic = lesson?.let(::topic)
    val name = topic?.name ?: chapter?.let(::chapter)?.name ?: return null
    return "Chapter ${topic?.chapter ?: chapter}: ${name.en.replace(Regex("<[^>]+>"), "")}"
}

internal fun count(number: Int, name: String) = "$number $name${if (number == 1) "" else "s"}"
internal fun ordinal(number: Int) = "$number" + when { number % 100 in 11..13 -> "th"; number % 10 == 1 -> "st"; number % 10 == 2 -> "nd"; number % 10 == 3 -> "rd"; else -> "th" }
