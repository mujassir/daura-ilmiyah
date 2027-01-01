package com.mujassir.daura.core.share

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mujassir.daura.core.audio.Reciter
import com.mujassir.daura.core.audio.ReciterPhotos
import com.mujassir.daura.core.audio.Voice
import com.mujassir.daura.core.content.quran.Translation
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.ArabicLabel
import com.mujassir.daura.core.design.Badge
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.UrduText

// The lists of reciters and translations, the same in the readers and in the share preview.

/** The reciter's photo, or initials until it is there. */
@Composable
fun ReciterAvatar(reciter: Reciter, photos: ReciterPhotos, size: Dp, modifier: Modifier = Modifier) {
    val photo by key(reciter.photo) { produceState(photos.now(reciter)) { if (value == null) value = photos.load(reciter) } }
    val shape = modifier.size(size).clip(CircleShape)
    photo?.let { Image(it.asImageBitmap(), null, shape, contentScale = ContentScale.Crop) } ?: Initials(reciter.name, shape, size)
}

@Composable
fun Initials(name: String, modifier: Modifier, size: Dp) {
    Box(modifier.background(Daura.colors.gold.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        val letters = name.split(' ').filter { it.isNotEmpty() && it[0].isLetter() }.take(2).joinToString("") { it.take(1) }
        Text(letters, color = Daura.colors.goldDeep, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.34f).sp, modifier = Modifier.semantics { contentDescription = "" })
    }
}

/** Every reciter with photo, Arabic name and style. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReciterSheet(chosen: Reciter, photos: ReciterPhotos, onChoose: (Reciter) -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onClose, containerColor = Daura.colors.canvas) {
        SheetTitle("Reciter")
        LazyColumn {
            items(Reciter.all, { it.id }) { reciter ->
                Row(
                    Modifier.fillMaxWidth().selectable(reciter == chosen, role = Role.RadioButton) { onChoose(reciter); onClose() }.heightIn(min = 64.dp).padding(horizontal = 20.dp, vertical = 8.dp),
                    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    ReciterAvatar(reciter, photos, 46.dp)
                    ReciterNames(reciter, Modifier.weight(1f))
                    if (reciter == chosen) Icon(Icons.Rounded.Check, null, tint = Daura.colors.green)
                }
            }
            item { Note(Reciter.SOURCES) }
        }
    }
}

@Composable
private fun ReciterNames(reciter: Reciter, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(reciter.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = Daura.colors.ink)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ArabicLabel(reciter.arabic, size = 14.sp, color = Daura.colors.muted, font = ArabicFont.System)
            Badge(reciter.style, if (reciter.isMurattal) Daura.colors.muted else Daura.colors.goldDeep)
        }
    }
}

@Composable
fun SheetTitle(title: String) = Text(
    title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Daura.colors.ink,
)

@Composable
fun Note(text: String) = Text(text, Modifier.padding(horizontal = 20.dp, vertical = 16.dp), style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)

/** The translations that can be read aloud. */
internal val voiced get() = Translation.offered.filter { Voice.of(it.id) != null }

/** The translations by language, and where they are from. [hasVoices]: says which can be read aloud; [onlyVoices]: has no others. */
fun LazyListScope.translations(chosen: Translation?, hasVoices: Boolean = true, onlyVoices: Boolean = false, onChoose: (Translation) -> Unit) {
    for ((language, all) in (if (onlyVoices) voiced else Translation.offered).groupBy { it.language }) {
        item {
            val native = all.first().nativeLanguage
            Text(
                if (native == language) language else "$language · $native", Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.titleSmall, color = Daura.colors.green,
            )
        }
        items(all, { it.id }) { one -> TranslationRow(one.translator, if (hasVoices) Voice.of(one.id)?.credit else null, one, one == chosen, hasVoices) { onChoose(one) } }
    }
    item { Note("Translations from Quran.com and QuranEnc.com." + if (hasVoices) " Recordings from EveryAyah.com and QuranEnc.com." else "") }
}

/** Chooses a translator for the shared card only. The one of the readers stays as it is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TranslatorSheet(chosen: Translation, hasVoices: Boolean, onlyVoices: Boolean, onChoose: (Translation) -> Unit, onClose: () -> Unit) = ModalBottomSheet(onClose, containerColor = Daura.colors.canvas) {
    SheetTitle("Translation")
    LazyColumn { translations(chosen, hasVoices, onlyVoices) { onChoose(it); onClose() } }
}

@Composable
fun TranslationRow(title: String, detail: String?, translation: Translation?, selected: Boolean, hasVoices: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 6.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Initials(if (translation == null) "ع" else title, Modifier.size(40.dp).clip(CircleShape), 40.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Daura.colors.ink)
            translation?.nativeTranslator?.let {
                if (translation.rightToLeft) UrduText(it, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
                else Text(it, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
            }
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
        }
        if (hasVoices && translation != null && Voice.of(translation.id) != null) Badge("Audio")
        if (selected) Icon(Icons.Rounded.Check, null, tint = Daura.colors.green)
    }
}
