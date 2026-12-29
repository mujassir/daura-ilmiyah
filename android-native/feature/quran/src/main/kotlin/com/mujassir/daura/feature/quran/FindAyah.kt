package com.mujassir.daura.feature.quran

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.mujassir.daura.core.content.quran.AyahFinder
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.QuranText
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.ArabicText
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.LoadingState
import com.mujassir.daura.core.design.MessageState
import com.mujassir.daura.core.design.Routes
import com.mujassir.daura.core.design.screenEdge
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where shared words are from. */
sealed interface FoundAyat {
    data object Looking : FoundAyat
    /** The Qur'an's text could not be read, so nothing can be found. */
    data object Failed : FoundAyat
    /** [places] is empty when the words are not the Qur'an's, or too few. */
    data class Places(val text: QuranText, val places: List<AyahFinder.Match>) : FoundAyat {
        /** One place and no other: there is nothing to choose. */
        val only get() = places.firstOrNull()?.takeIf { AyahFinder.isClear(places) }
    }
}

@HiltViewModel
class FindAyahViewModel @Inject constructor(private val saved: SavedStateHandle, quran: QuranContent) : ViewModel() {
    private val _found = MutableStateFlow<FoundAyat>(FoundAyat.Looking)
    val found: StateFlow<FoundAyat> = _found
    /** The one place was opened: coming back from it shows where it was found, and does not open it again. */
    var wasOpened = saved.get<Boolean>("opened") ?: false
        private set(value) { field = value; saved["opened"] = value }
    fun opened() { wasOpened = true }

    init {
        val words = saved.toRoute<Routes.FindAyah>().words
        viewModelScope.launch {
            _found.value = try {
                val text = quran.text()
                val finder = quran.ayahFinder()
                FoundAyat.Places(text, withContext(Dispatchers.Default) { finder.find(words) })
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (_: Exception) {
                FoundAyat.Failed
            }
        }
    }
}

/**
 * "Find Ayah": words that were shared with the app, or chosen in another app's text, and the ayah they are from. With
 * one place the Qur'an opens there at once; with several, such as a repeated ayah, they are listed to choose from.
 */
@Composable
fun FindAyahScreen(nav: NavController, model: FindAyahViewModel = hiltViewModel()) {
    val found by model.found.collectAsStateWithLifecycle()
    fun open(text: QuranText, verse: Int) = nav.navigate(Routes.FlowingReader(text.surahOf(verse), text.ayahOf(verse)))
    LaunchedEffect(found) {
        val now = found as? FoundAyat.Places ?: return@LaunchedEffect
        val only = now.only ?: return@LaunchedEffect
        if (!model.wasOpened) { model.opened(); open(now.text, only.verse) }
    }
    DauraScreen("Find Ayah", onBack = { nav.popBackStack() }) { padding ->
        when (val now = found) {
            FoundAyat.Looking -> LoadingState("Looking for the ayah…", Modifier.padding(padding))
            FoundAyat.Failed -> MessageState("The Qur'an could not be opened", "Close the app and open it again.", Modifier.padding(padding), icon = Icons.Rounded.Warning)
            is FoundAyat.Places -> if (now.places.isEmpty()) {
                MessageState("No ayah found", "Share at least three words of the Qur'an in Arabic, as they are written on the page.", Modifier.padding(padding), icon = Icons.Rounded.Search)
            } else LazyColumn(
                Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = screenEdge, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (now.only == null) item("several") {
                    Text("These words are in more than one place", style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
                }
                items(now.places, { it.verse }) { place -> PlaceCard(now.text, place.verse) { open(now.text, place.verse) } }
            }
        }
    }
}

@Composable
private fun PlaceCard(text: QuranText, verse: Int, onOpen: () -> Unit) = DauraCard(Modifier.semantics { onClick("Open the Qur'an at this ayah") { onOpen(); true } }, onOpen) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text.reference(verse), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Daura.colors.ink)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Daura.colors.muted)
    }
    ArabicText(beginning(text.words(verse)), Modifier.padding(top = 6.dp), size = 22.sp, font = ArabicFont.IndoPak)
}

/** A long ayah is shown by how it begins. */
internal fun beginning(words: List<String>, most: Int = 16) = if (words.size <= most) words.joinToString(" ") else words.take(most).joinToString(" ") + " …"
