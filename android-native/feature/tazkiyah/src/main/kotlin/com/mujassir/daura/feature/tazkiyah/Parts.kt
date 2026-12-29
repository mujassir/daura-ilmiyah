package com.mujassir.daura.feature.tazkiyah

import android.app.KeyguardManager
import android.content.Context
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.content.prayer.SalahText
import com.mujassir.daura.core.design.Badge
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.LoadingState
import com.mujassir.daura.core.design.MessageState
import com.mujassir.daura.core.design.Nastaliq
import com.mujassir.daura.core.design.Tints

// What the screens of Self Tazkiyah are made of. The same as the iPhone app's `TazkiyahViews.swift`.

internal val LocalMeaning = staticCompositionLocalOf { SalahLanguage.English }

/** A text of the book in the chosen language. */
@Composable
internal fun Meaning(text: SalahText, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = Daura.colors.ink) {
    val language = LocalMeaning.current
    if (language == SalahLanguage.Urdu) Nastaliq(text.ur, modifier.fillMaxWidth(), style, color) else Text(text[language], modifier.fillMaxWidth(), color, style = style)
}

@Composable
internal fun levelTint(level: TazkiyahBook.Level) = when (level.rank) {
    5, 4 -> Daura.colors.red
    3 -> if (Daura.colors.isDark) Tints.orange else Color(0xFFA85400)
    2, 1 -> Daura.colors.goldDeep
    else -> Daura.colors.green
}

@Composable
internal fun LevelBadge(book: TazkiyahBook, entry: TazkiyahBook.Entry) = book.level(entry).let { Badge(it.name[LocalMeaning.current], levelTint(it)) }

@Composable
internal fun Small(text: String, modifier: Modifier = Modifier, color: Color = Daura.colors.muted) = Text(text, modifier, color, style = MaterialTheme.typography.bodySmall)

/** The inside of a card with text. */
@Composable
internal fun Padded(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(10.dp), content = content)

@Composable
internal fun Line() = HorizontalDivider(Modifier.padding(start = 16.dp), color = Daura.colors.line)

@Composable
internal fun Chevron() = Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Daura.colors.muted)

/** A row that opens a page. */
@Composable
internal fun OpenRow(title: String, onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = Daura.colors.green)
    Chevron()
}

@Composable
internal fun ActionRow(title: String, color: Color = Daura.colors.green, onClick: () -> Unit) = Text(
    title, Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(16.dp), color, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
)

@Composable
internal fun ChoiceRow(title: String, isChosen: Boolean, onChoose: () -> Unit) = Row(
    Modifier.fillMaxWidth().selectable(isChosen, role = Role.RadioButton, onClick = onChoose).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    RadioButton(isChosen, null)
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Daura.colors.ink)
}

@Composable
internal fun TickRow(isOn: Boolean, icon: ImageVector? = null, onTap: () -> Unit, label: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(isOn, role = Role.Checkbox) { onTap() }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Icon(icon ?: if (isOn) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, tint = if (isOn) Daura.colors.green else Daura.colors.muted)
    label()
}

@Composable
internal fun NoteLine(text: SalahText, icon: ImageVector = Icons.Rounded.Info, tint: Color = Daura.colors.green) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Icon(icon, null, Modifier.padding(top = 2.dp).size(18.dp), tint)
    Meaning(text, Modifier.weight(1f), MaterialTheme.typography.bodyMedium)
}

/** Says on every page that the texts wait for a scholar, for as long as they do. */
@Composable
internal fun DraftNote(book: TazkiyahBook) {
    if (!book.reviewed) Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { NoteLine(book.review, Icons.Rounded.WarningAmber, Tints.orange) }
}

// The lock

internal fun hasScreenLock(context: Context) = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

/** Asks for the fingerprint, the face or the screen lock. Without a screen lock there is nothing to ask for. */
internal fun ask(activity: FragmentActivity?, store: TazkiyahStore, onPassed: () -> Unit) {
    if (activity == null || store.isChecking) return
    if (!hasScreenLock(activity)) { store.unlock(); onPassed(); return }
    store.isChecking = true
    BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { store.isChecking = false; store.unlock(); onPassed() }
        override fun onAuthenticationError(code: Int, text: CharSequence) { store.isChecking = false }
    }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Your private notes").setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build())
}

/** A page, behind the lock when that is on. [content] is only made once the notes were read. */
@Composable
internal fun TazkiyahPage(
    title: String, onBack: () -> Unit, model: TazkiyahModel, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.(TazkiyahBook, TazkiyahRecord) -> Unit,
) {
    val state by model.store.state.collectAsStateWithLifecycle()
    val book by model.book.collectAsStateWithLifecycle()
    val language by model.language.collectAsStateWithLifecycle()
    val locks by model.locks.collectAsStateWithLifecycle()
    val unlocked by model.store.unlocked.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val isLocked = locks && !unlocked
    if (locks) DisposableEffect(activity) {
        // Not in the list of recent apps, and not in a screenshot.
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    LaunchedEffect(isLocked) { if (!isLocked) model.open() }
    DauraScreen(title, onBack, { if (!isLocked && state.isOpen) actions() }) { padding ->
        val texts = book
        if (isLocked) {
            LaunchedEffect(Unit) { ask(activity as? FragmentActivity, model.store) {} }
            return@DauraScreen MessageState("Your private notes", "Unlock to see them.", Modifier.padding(padding), Icons.Rounded.Lock, "Unlock") { ask(activity as? FragmentActivity, model.store) {} }
        }
        val problem = state.problem
        if (!state.isOpen && problem != null) return@DauraScreen Unreadable(problem, model, Modifier.padding(padding))
        if (texts == null || !state.isOpen) return@DauraScreen LoadingState("Opening…", Modifier.padding(padding))
        CompositionLocalProvider(LocalMeaning provides language) {
            Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(8.dp)) {
                if (problem != null) Small(problem, Modifier.padding(16.dp), Daura.colors.red)
                content(texts, state.record)
            }
        }
    }
}

@Composable
private fun Unreadable(problem: String, model: TazkiyahModel, modifier: Modifier) {
    val confirm = rememberConfirm("Delete everything you wrote in Self Tazkiyah?", "This cannot be undone.", "Delete Everything", model::deleteAll)
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        MessageState("Self Tazkiyah", problem, Modifier.weight(1f), Icons.Rounded.WarningAmber, "Try Again", model::open)
        TextButton(confirm, Modifier.padding(bottom = 24.dp)) { Text("Delete and Start Again", color = Daura.colors.red) }
    }
}
