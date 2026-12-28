package com.mujassir.daura.feature.quiz

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.Nastaliq

/** The languages an admin allows, as the server names them, in its order. Never empty. */
internal fun allowed(names: List<String>): List<SalahLanguage> =
    names.mapNotNull { when (it) { "en" -> SalahLanguage.English; "ur" -> SalahLanguage.Urdu; "roman" -> SalahLanguage.Roman; else -> null } }.distinct().ifEmpty { listOf(SalahLanguage.English) }

/** What speaks for one language or another. [chosen]: for an earlier quiz. [book]: in Learn Salah. null: never chosen. */
data class LanguageWish(val chosen: SalahLanguage? = null, val book: SalahLanguage? = null, val isPhoneUrdu: Boolean = false) {
    fun of(allowed: List<SalahLanguage>): SalahLanguage =
        listOfNotNull(chosen, book, SalahLanguage.Urdu.takeIf { isPhoneUrdu }, SalahLanguage.English).firstOrNull { it in allowed } ?: allowed.first()
    /** The player's own choice is not to be had this time. */
    fun misses(allowed: List<SalahLanguage>) = chosen != null && chosen !in allowed
}

@Composable
internal fun LanguageCard(allowed: List<SalahLanguage>, wish: LanguageWish, onChoose: (SalahLanguage) -> Unit) =
    DauraCard { LanguageChoice(allowed, wish.of(allowed), Daura.colors.ink, Daura.colors.muted, Daura.colors.green, onChoose) }

/** With one language there is nothing to choose: it is only said. */
@Composable
internal fun LanguageChoice(allowed: List<SalahLanguage>, now: SalahLanguage, ink: Color, muted: Color, tint: Color, onChoose: (SalahLanguage) -> Unit) {
    if (allowed.size == 1) return Text("Quiz language: ${allowed[0].title}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = ink)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Quiz language", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = ink)
        FlowRow(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            for (one in allowed) Row(
                Modifier.clip(CircleShape).background(if (one == now) tint.copy(alpha = 0.16f) else Color.Transparent).border(if (one == now) 2.dp else 1.dp, if (one == now) tint else muted.copy(alpha = 0.5f), CircleShape)
                    .selectable(one == now, role = Role.RadioButton) { onChoose(one) }.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 4.dp),
                Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
            ) {
                if (one == now) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = tint)
                // TalkBack may have no Urdu voice.
                if (one == SalahLanguage.Urdu) Nastaliq("اردو", Modifier.clearAndSetSemantics { contentDescription = "Urdu" }, MaterialTheme.typography.titleSmall, ink)
                else Text(one.title, style = MaterialTheme.typography.titleMedium, color = ink)
            }
        }
        Text("Questions and answers will be in this language.", style = MaterialTheme.typography.bodyMedium, color = muted)
    }
}
