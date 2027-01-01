package com.mujassir.daura.core.share

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.ArabicLabel
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.UrduText
import com.mujassir.daura.core.design.rememberHaptics
import java.util.Locale
import kotlin.math.roundToInt

/** Shows the preview over the app while there is something to share. */
@Composable
fun SharePreviewHost(model: SharePreviewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    AnimatedContent(state != null, transitionSpec = { (slideInVertically { it / 6 } + fadeIn()) togetherWith (slideOutVertically { it / 6 } + fadeOut()) }, label = "share") { isOpen ->
        // While it fades out it is as it was last.
        var last by remember { mutableStateOf(state) }
        state?.let { last = it }
        if (isOpen) last?.let { SharePreviewScreen(it, model) }
    }
}

/** For a name in a narrow place: smaller where the device's text is large, so that none of it is cut off. */
private fun shrinks(style: TextStyle) = TextAutoSize.StepBased(8.sp, style.fontSize, 0.5.sp)

private enum class Options { Background, Audio, Text, Layout }

/** Beside the card. */
private val RAIL = 54.dp

@Composable
private fun SharePreviewScreen(state: ShareState, model: SharePreviewModel) {
    val picture by model.picture.collectAsStateWithLifecycle()
    // Here, so that it stays when the device is turned.
    var tab by rememberSaveable { mutableStateOf(Options.Background) }
    val film = state.film
    val canSend = (if (film != null) state.canFilm else state.isReady) && picture?.fits == true
    if (film?.progress != null) {
        // A phone that goes to sleep stops the video being made.
        val view = LocalView.current
        DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.leave() }
    BackHandler(onBack = SharePreviews::close)
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(model::keep) }
    // Whose voice it has is the first thing to choose for a video.
    val show = { isVideo: Boolean -> model.show(isVideo); if (isVideo) tab = Options.Audio else if (tab == Options.Audio) tab = Options.Text }
    Scaffold(containerColor = Daura.colors.canvas) { padding ->
        val options: @Composable (Modifier) -> Unit = { OptionTabs(tab, { one -> tab = one }, state, model, { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, it) }
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding), Alignment.TopCenter) {
            // On its side, a tablet or a phone has the options beside the card.
            if (maxWidth > maxHeight && (maxWidth >= 840.dp || maxHeight < 480.dp)) Row(Modifier.fillMaxSize().padding(horizontal = if (maxWidth >= 840.dp) 24.dp else 16.dp, vertical = 12.dp), Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f)) { Stage(state, picture, model, show, Alignment.CenterVertically, Modifier.weight(1f)); Notice(state, picture, model) }
                Column(Modifier.width(if (this@BoxWithConstraints.maxWidth >= 840.dp) 400.dp else 340.dp)) { options(Modifier.weight(1f)); Actions(state, canSend, model) }
            } else Column(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 8.dp)) {
                Stage(state, picture, model, show, Alignment.Top, Modifier.weight(1f))
                Notice(state, picture, model)
                // Less on a short screen, so that there is still a card to see.
                options(Modifier.height((this@BoxWithConstraints.maxHeight * 0.34f).coerceIn(200.dp, 380.dp)))
                Actions(state, canSend, model)
            }
        }
    }
    state.problem?.let {
        val text = if (state.voice != null) it.text.replace("another reciter", "another reciter or no translation audio") else it.text
        AlertDialog(model::seen, title = { Text(it.title) }, text = { Text(text) }, confirmButton = { TextButton(model::seen) { Text("OK") } })
    }
}

/** The card, as large as there is room for, and beside it what is made of it. */
@Composable
private fun Stage(state: ShareState, picture: SharePicture?, model: SharePreviewModel, onShow: (Boolean) -> Unit, place: Alignment.Vertical, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth().padding(bottom = 8.dp)) {
    // The picture's own shape, which is the last one's until the next is drawn.
    val wide = picture?.bitmap?.width ?: state.look.shape.width
    val high = picture?.bitmap?.height ?: state.look.shape.height
    val fit = minOf((maxWidth - RAIL - 12.dp) / wide, maxHeight / high)
    val width = fit * wide
    val height = fit * high
    // Play is under the card where there is room, as below a horizontal one; else over it, away from the words.
    val isUnder = maxHeight - height >= 58.dp
    // There is little room beside and over the card, so the text there does not grow as far as the rest.
    val little = LocalDensity.current.let { Density(it.density, it.fontScale.coerceAtMost(1.3f)) }
    // On a phone the buttons stay at the edge; where it is wider they are next to the card.
    val isWide = maxWidth >= 480.dp
    Row(Modifier.fillMaxSize(), if (isWide) Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(12.dp)) {
        CompositionLocalProvider(LocalDensity provides little) { Rail(state, model, onShow) }
        Column((if (isWide) Modifier.width(width) else Modifier.weight(1f)).fillMaxHeight(), Arrangement.spacedBy(8.dp, place), Alignment.CenterHorizontally) {
            Box(Modifier.size(width, height), Alignment.Center) {
                val shape = RoundedCornerShape(14.dp)
                if (picture != null) Box(Modifier.fillMaxSize().shadow(8.dp, shape).clip(shape).alpha(if (picture.fits) 1f else 0.35f)) {
                    picture.space?.let { ShareLoop(it, wide / state.look.shape.width.toFloat() * fit.value, model) }
                    Image(
                        remember(picture) { picture.bitmap.asImageBitmap() }, "${if (state.film != null) "Video" else "Picture"} card: ${state.plain}",
                        Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.High,
                    )
                }
                if (picture == null || !state.isReady && !state.isFailed || state.film?.let { it.audio == null && !it.isFailed } == true) CircularProgressIndicator()
                if (!isUnder) state.film?.let {
                    CompositionLocalProvider(LocalDensity provides little) { Sound(it, model, true, Modifier.align(if (state.design.place == SharePlace.Bottom) Alignment.TopCenter else Alignment.BottomCenter).padding(10.dp), hasText = width >= 140.dp) }
                }
            }
            if (isUnder) state.film?.let { CompositionLocalProvider(LocalDensity provides little) { Sound(it, model, false, Modifier.width(width)) } }
        }
    }
}

/** Beside the card: closing, what is made of it, and how many ayat a video has. */
@Composable
private fun Rail(state: ShareState, model: SharePreviewModel, onShow: (Boolean) -> Unit) = Column(Modifier.width(RAIL).fillMaxHeight().verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
    val film = state.film
    IconButton(SharePreviews::close, Modifier.size(48.dp).background(Daura.colors.card, CircleShape)) { Icon(Icons.Rounded.Close, "Cancel", tint = Daura.colors.ink) }
    // Apart from Cancel.
    if (state.piece.isRecited) Column(Modifier.padding(top = 10.dp).clip(CircleShape).background(Daura.colors.card).padding(3.dp).selectableGroup()) {
        Kind("Picture", Icons.Rounded.Image, film == null) { onShow(false) }
        Kind("Video", Icons.Rounded.Videocam, film != null) { onShow(true) }
    }
    if (film != null && film.most > 1) Box {
        val ayat = { count: Int -> if (count == 1) "1 ayah" else "$count ayat" }
        var isOpen by remember { mutableStateOf(false) }
        Column(
            Modifier.width(RAIL).clip(MaterialTheme.shapes.medium).background(Daura.colors.card).clickable(onClickLabel = "Choose how many", role = Role.DropdownList) { isOpen = true }
                .semantics(mergeDescendants = true) { contentDescription = ayat(film.ayat) }.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${film.ayat}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Daura.colors.green, maxLines = 1, autoSize = shrinks(MaterialTheme.typography.titleLarge))
                Text(if (film.ayat == 1) "ayah" else "ayat", style = MaterialTheme.typography.labelMedium, color = Daura.colors.green, maxLines = 1, softWrap = false, autoSize = shrinks(MaterialTheme.typography.labelMedium))
                Icon(Icons.Rounded.UnfoldMore, null, Modifier.size(16.dp), tint = Daura.colors.muted)
            }
        }
        DropdownMenu(isOpen, { isOpen = false }) { for (count in 1..film.most) Item(ayat(count), count == film.ayat) { isOpen = false; model.recite(count) } }
    }
}

@Composable
private fun Kind(title: String, icon: ImageVector, isOn: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(48.dp).clip(CircleShape).background(if (isOn) Daura.colors.green.copy(alpha = 0.15f) else Color.Transparent).selectable(isOn, role = Role.RadioButton) { if (!isOn) onClick() }, Alignment.Center,
) { Icon(icon, title, tint = if (isOn) Daura.colors.green else Daura.colors.muted) }

/** Hears what the video says, and tells how long it will be, or how far it is made. It is never in the video itself. */
@Composable
private fun Sound(film: ShareFilm, model: SharePreviewModel, isOver: Boolean, modifier: Modifier, /** There is room for more than the button. */ hasText: Boolean = true) = Row(modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    val progress = film.progress
    if (progress != null) {
        Box(Modifier.size(48.dp).background(Daura.colors.card, CircleShape), Alignment.Center) {
            CircularProgressIndicator({ progress }, Modifier.size(42.dp))
            IconButton(model::stopFilm) { Icon(Icons.Rounded.Close, "Stop Making the Video", tint = Daura.colors.green) }
        }
        if (hasText) Tag("Making ${(progress * 100).roundToInt()}%", isOver)
        return@Row
    }
    val isPlaying = film.place != null
    // Seen on every card, also while it cannot be used.
    val green = MaterialTheme.colorScheme.primary
    val colors = IconButtonDefaults.filledIconButtonColors(green, MaterialTheme.colorScheme.onPrimary, disabledContainerColor = green.copy(alpha = 0.4f).compositeOver(Color.White), disabledContentColor = Color.White)
    FilledIconButton(if (isPlaying) model::stopFilm else model::play, Modifier.size(48.dp), enabled = isPlaying || film.audio != null, colors = colors) {
        val says = if (isPlaying) "Stop" else "Play the Recitation"
        if (film.isLoading) CircularProgressIndicator(Modifier.size(24.dp).semantics { contentDescription = says }, color = LocalContentColor.current, strokeWidth = 2.5.dp)
        else Icon(if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, says)
    }
    if (hasText) film.length?.let { length -> length.roundToInt().let { "${it / 60}:${"%02d".format(Locale.ROOT, it % 60)}" }.let { Tag(it, isOver, Modifier.semantics { contentDescription = "Video length $it" }) } }
}

@Composable
private fun Tag(text: String, isOver: Boolean, modifier: Modifier = Modifier) = Text(
    text, modifier.background(if (isOver) Color.Black.copy(alpha = 0.6f) else Color.Transparent, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
    style = MaterialTheme.typography.labelLarge, color = if (isOver) Color.White else Daura.colors.muted, maxLines = 1, softWrap = false,
)

/** Whose voice or words they are, as in the bar of the readers. Opens the same list as there. */
@Composable
private fun Person(title: String, name: String, avatar: @Composable () -> Unit, isOn: Boolean = true, onClick: () -> Unit, detail: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Daura.colors.card).clickable(isOn, onClickLabel = "Choose the ${title.lowercase()}", role = Role.Button, onClick = onClick)
        .semantics { contentDescription = "$title: $name" }.heightIn(min = 52.dp).padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    avatar()
    Column(Modifier.weight(1f)) {
        Text(name, style = MaterialTheme.typography.titleSmall, color = Daura.colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = detail)
    }
    if (isOn) Icon(Icons.Rounded.UnfoldMore, null, tint = Daura.colors.muted)
}

@Composable
private fun Notice(state: ShareState, picture: SharePicture?, model: SharePreviewModel) {
    val film = state.film
    val now by model.clips.now.collectAsStateWithLifecycle()
    val clip = picture?.space?.takeIf { it.photo == state.moving }?.let { it.photo.fetched(it.width, it.height) }
    if (state.isFailed && !state.isReady || film?.isFailed == true) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (film?.isMissing == true) "This reciter’s recording cannot be cut to these words. Choose another reciter." else if (film?.isFailed == true) "This recitation needs the internet. Try again, or choose another reciter." else "This translation needs the internet the first time.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
        if (film?.isMissing != true) TextButton(model::tryAgain) { Text("Try Again") }
    } else if (clip != null && clip.name in now.failed) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("This moving background needs the internet the first time. Try again, or choose another.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
        TextButton({ model.fetch(clip) }) { Text("Try Again") }
    } else if (picture?.fits == false) {
        // What would still make room.
        val ways = listOfNotNull("fewer ayat".takeIf { film != null && film.ayat > 1 }, "Vertical".takeIf { state.look.shape != ShareShape.Vertical }, "the Plain style".takeIf { state.design.style != ShareStyle.Plain }, "smaller Arabic", "no translation".takeIf { state.look.showsMeaning })
        val all = if (ways.size == 1) ways[0] else ways.dropLast(1).joinToString(", ") + " or " + ways.last()
        Text("Too long for this ${if (film != null) "video" else "picture"}. Try $all, or use Share Text.", Modifier.fillMaxWidth().padding(bottom = 6.dp), style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Actions(state: ShareState, canSend: Boolean, model: SharePreviewModel) = Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
    val context = LocalContext.current
    Action("Share", Icons.Rounded.Share, canSend, isMain = true) { model.share(context) }
    Action(if (state.isSaved) "Saved" else "Save to Photos", if (state.isSaved) Icons.Rounded.Check else Icons.Rounded.Download, canSend, onClick = model::save)
    Action("Share Text", Icons.AutoMirrored.Rounded.Notes, state.isReady) { model.shareText(context) }
}

@Composable
private fun RowScope.Action(title: String, icon: ImageVector, isOn: Boolean, isMain: Boolean = false, onClick: () -> Unit) =
    Button(onClick, Modifier.weight(1f).heightIn(min = 56.dp), isOn, MaterialTheme.shapes.medium, if (isMain) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(title, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
        }
    }

// The options

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionTabs(tab: Options, onTab: (Options) -> Unit, state: ShareState, model: SharePreviewModel, onPick: () -> Unit, modifier: Modifier) = Column(modifier.fillMaxWidth()) {
    val tabs = if (state.film != null) Options.entries else Options.entries - Options.Audio
    PrimaryTabRow(tabs.indexOf(tab).coerceAtLeast(0), containerColor = Color.Transparent, divider = {}) {
        for (one in tabs) Tab(tab == one, { onTab(one) }, unselectedContentColor = Daura.colors.muted) {
            // Not its `text`, which leaves no room for the longer names on a phone.
            Text(one.name, Modifier.padding(vertical = 14.dp), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge, autoSize = shrinks(MaterialTheme.typography.labelLarge))
        }
    }
    // Each tab starts at its top.
    val scroll = remember(tab) { androidx.compose.foundation.ScrollState(0) }
    Column(Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 10.dp), Arrangement.spacedBy(10.dp)) {
        when (tab) {
            Options.Background -> BackgroundOptions(state, model, onPick)
            Options.Audio -> AudioOptions(state, model)
            Options.Text -> { TranslationOptions(state, model); TextOptions(state, model) }
            Options.Layout -> LayoutOptions(state, model)
        }
    }
}

@Composable
private fun LayoutOptions(state: ShareState, model: SharePreviewModel) {
    val haptics = rememberHaptics()
    Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(8.dp)) {
        for (shape in ShareShape.entries) {
            val isOn = state.look.shape == shape
            Column(
                Modifier.weight(1f).clip(MaterialTheme.shapes.medium).background(Daura.colors.card).selectable(isOn, role = Role.RadioButton) { haptics.tick(); model.change { it.copy(shape = shape) } }.padding(vertical = 10.dp, horizontal = 2.dp),
                Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally,
            ) {
                Box(Modifier.height(58.dp), Alignment.Center) {
                    Box(Modifier.size((shape.width * 0.085f).dp, (shape.height * 0.085f).dp).border(if (isOn) 2.5.dp else 1.5.dp, if (isOn) Daura.colors.green else Daura.colors.muted, RoundedCornerShape(5.dp)))
                }
                Text(shape.name, style = MaterialTheme.typography.labelMedium, fontWeight = if (isOn) FontWeight.Bold else FontWeight.Normal, color = Daura.colors.ink, maxLines = 1, softWrap = false, autoSize = shrinks(MaterialTheme.typography.labelMedium))
                Text(shape.ratio, style = MaterialTheme.typography.labelSmall, color = Daura.colors.muted)
            }
        }
    }
    Choices("Style", ShareStyle.entries, state.design.style, { it.title }, model::use)
    Choices("Text Position", state.design.places, state.design.place, { it.name }) { new -> model.change { it.copy(place = new) } }
}

@Composable
private fun BackgroundOptions(state: ShareState, model: SharePreviewModel, onPick: () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(), Arrangement.spacedBy(8.dp)) {
        for (group in state.groups) FilterChip(state.group == group, { model.open(group) }, { Text(group.name) })
    }
    val style = state.design.style
    if (state.group == ShareGroup.Plain) {
        Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(10.dp)) {
            for (ground in ShareGround.entries) Tile(ground.name, style == ShareStyle.Plain && state.look.ground == ground, Modifier.weight(1f), { model.use(ground) }) { Box(Modifier.fillMaxSize().background(ground.color)) }
        }
        if (style == ShareStyle.Plain) Toggle("Pattern", state.look.pattern) { on -> model.change { it.copy(pattern = on) } }
        return
    }
    val hasPhoto = style != ShareStyle.Plain
    val own = state.own
    val now by model.clips.now.collectAsStateWithLifecycle()
    val ownIsOn = hasPhoto && own != null && state.photo == own
    Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(), Arrangement.spacedBy(10.dp)) {
        Tile("Your Photo", ownIsOn, Modifier.width(80.dp), { if (own != null && !ownIsOn) model.use(own) else onPick() }) {
            if (own != null) Thumbnail(own, model)
            else Box(Modifier.fillMaxSize().background(Daura.colors.card), Alignment.Center) { Icon(Icons.Rounded.AddPhotoAlternate, null, tint = Daura.colors.green) }
        }
        for (photo in state.photos) Tile(photo.name, hasPhoto && state.photo == photo, Modifier.width(80.dp), { model.use(photo) }, now.progress(photo)) { Thumbnail(photo, model) }
    }
    if (ownIsOn) Row(Modifier.fillMaxWidth()) {
        TextButton(onPick) { Text("Choose Another") }
        TextButton({ model.removeOwn() }) { Text("Remove Your Photo", color = Daura.colors.red) }
    }
    if (style == ShareStyle.Photo) Measure("Shade", state.look.shade, 0f..1f) { new -> model.change { it.copy(shade = new) } }
    if ((style == ShareStyle.Photo || style == ShareStyle.Page) && state.moving == null) Measure("Blur", state.look.blur, 0f..ShareLook.MAX_BLUR) { new -> model.change { it.copy(blur = new) } }
}

@Composable
private fun TextOptions(state: ShareState, model: SharePreviewModel) {
    Measure("Arabic", state.look.arabicSize, ShareLook.sizes, "Arabic size") { new -> model.change { it.copy(arabicSize = new) } }
    Measure("Translation", state.look.meaningSize, ShareLook.sizes, "Translation size") { new -> model.change { it.copy(meaningSize = new) } }
    // The Arabic fonts, each with two words set in it.
    Row(Modifier.fillMaxWidth().semantics { contentDescription = "Arabic font" }.selectableGroup(), Arrangement.spacedBy(10.dp)) {
        for (font in ArabicFont.entries) Tile(font.title, font == state.font, Modifier.weight(1f), { model.change { it.copy(arabicFont = font.key) } }) {
            Box(Modifier.fillMaxSize().background(Daura.colors.card).padding(horizontal = 4.dp).clearAndSetSemantics {}, Alignment.Center) {
                // As large in the largest text sizes, so that it stays in its tile.
                ArabicLabel(font.bismillah.split(' ').take(2).joinToString(" "), size = (24 / LocalDensity.current.fontScale).sp, font = font)
            }
        }
    }
    val inks = state.design.inks
    Choices("Colour", inks.indices.toList(), state.look.ink.coerceIn(inks.indices), { inks[it].name }) { new -> model.change { it.copy(ink = new) } }
    if (state.film != null) Toggle("Mark Each Word", state.look.marksWords) { on -> model.change { it.copy(marksWords = on) } }
    Toggle("Centred", state.look.centred) { on -> model.change { it.copy(centred = on) } }
}

/** All that is heard in a video: who recites, and whether the translation is read aloud after each ayah. */
@Composable
private fun AudioOptions(state: ShareState, model: SharePreviewModel) {
    var isChoosing by rememberSaveable { mutableStateOf(false) }
    Person("Reciter", state.reciter.name, { ReciterAvatar(state.reciter, model.reciterPhotos, 38.dp) }, onClick = { isChoosing = true }) {
        ArabicLabel(state.reciter.arabic, Modifier.weight(1f, fill = false), size = 14.sp, color = Daura.colors.muted, font = ArabicFont.System, maxLines = 1)
        if (!state.reciter.isMurattal) Text(state.reciter.style, style = MaterialTheme.typography.labelSmall, color = Daura.colors.goldDeep, maxLines = 1)
    }
    if (isChoosing) ReciterSheet(state.reciter, model.reciterPhotos, { one -> model.change { it.copy(reciter = one.id) } }) { isChoosing = false }
    if (state.piece.verse == null) return
    val voice = state.voice
    Toggle("Translation Audio", voice != null, onChange = model::read)
    if (voice != null) Translator(state, model, onlyVoices = true) { Text("${state.translation.language} · ${voice.credit}", style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun Translator(state: ShareState, model: SharePreviewModel, onlyVoices: Boolean = false, isOn: Boolean = true, detail: @Composable RowScope.() -> Unit) {
    var isChoosing by rememberSaveable { mutableStateOf(false) }
    val chosen = state.translation
    Person("Translator", chosen.translator, { Initials(chosen.translator, Modifier.size(38.dp).clip(CircleShape), 38.dp) }, isOn = isOn, onClick = { isChoosing = true }, detail = detail)
    if (isChoosing) TranslatorSheet(chosen, hasVoices = state.film != null, onlyVoices, model::choose) { isChoosing = false }
}

@Composable
private fun TranslationOptions(state: ShareState, model: SharePreviewModel) {
    // What is read aloud is also on the card: both are then chosen in Audio.
    val isHeard = state.voice != null
    Toggle("Translation", state.look.showsMeaning, if (isHeard) "Read aloud, so change it in Audio" else null, !isHeard) { on -> model.change { it.copy(showsMeaning = on) } }
    if (state.look.showsMeaning) {
        if (state.piece.verse != null) Translator(state, model, isOn = !isHeard) {
            Text(state.translation.language, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
            state.translation.nativeTranslator?.let {
                if (state.translation.rightToLeft) UrduText(it, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
                else Text(it, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else if (state.piece.languages.size > 1) Choices("Language", state.piece.languages, state.language, SalahLanguage::title) { new -> model.change { it.choose(new, state.support) } }
    }
    if (state.piece.hasPronunciation) Toggle("Pronunciation", state.look.showsPronunciation) { on -> model.change { it.copy(showsPronunciation = on) } }
}

// The kinds of options

@Composable
private fun Option(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Daura.colors.card).then(modifier).heightIn(min = 52.dp).padding(horizontal = 14.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically, content = content,
)

@Composable
private fun Toggle(title: String, isOn: Boolean, /** Why it cannot be changed. */ note: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Option(Modifier.toggleable(isOn, enabled, role = Role.Switch, onValueChange = onChange)) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.ink)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
    }
    Switch(isOn, null, enabled = enabled)
}

@Composable
private fun Measure(title: String, value: Float, range: ClosedFloatingPointRange<Float>, spoken: String = title, onChange: (Float) -> Unit) = Option {
    Text(title, Modifier.width(80.dp), style = MaterialTheme.typography.bodyMedium, color = Daura.colors.ink, maxLines = 1, softWrap = false, autoSize = shrinks(MaterialTheme.typography.bodyMedium))
    // In steps, so that the card is not drawn for a change nobody can see.
    val steps = 20
    val step = (range.endInclusive - range.start) / steps
    Slider(value, { new -> (range.start + ((new - range.start) / step).roundToInt() * step).let { if (it != value) onChange(it) } }, Modifier.weight(1f).semantics { contentDescription = spoken }, valueRange = range)
}

/** A few to choose from, all in view. */
@Composable
private fun <T> Choices(title: String, all: List<T>, chosen: T, name: (T) -> String, onChoose: (T) -> Unit) = Column(
    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Daura.colors.card).padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 2.dp),
) {
    Text(title, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.ink)
    Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(), Arrangement.spacedBy(8.dp)) { for (one in all) FilterChip(one == chosen, { onChoose(one) }, { Text(name(one)) }) }
}

@Composable
private fun Item(title: String, isOn: Boolean, onClick: () -> Unit) =
    DropdownMenuItem({ Text(title) }, onClick, Modifier.semantics { selected = isOn }, trailingIcon = { if (isOn) Icon(Icons.Rounded.Check, null, tint = Daura.colors.green) })

@Composable
private fun Tile(name: String, isOn: Boolean, modifier: Modifier, onClick: () -> Unit, /** While it is fetched. */ progress: Float? = null, picture: @Composable () -> Unit) = Column(
    modifier.clip(MaterialTheme.shapes.small).selectable(isOn, role = Role.RadioButton, onClick = onClick), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
) {
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxWidth().height(76.dp).clip(shape).border(if (isOn) 3.dp else 1.dp, if (isOn) Daura.colors.green else Daura.colors.line, shape)) {
        Box(Modifier.fillMaxSize().padding(if (isOn) 3.dp else 1.dp).clip(RoundedCornerShape(10.dp))) { picture() }
        if (progress != null) CircularProgressIndicator({ progress.coerceAtLeast(0.03f) }, Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(7.dp).size(28.dp).semantics { contentDescription = "Downloading" }, color = Color.White, trackColor = Color.White.copy(alpha = 0.35f))
        if (isOn) Icon(Icons.Rounded.CheckCircle, null, Modifier.align(Alignment.TopEnd).padding(7.dp).size(20.dp).background(Color.White, CircleShape), tint = Color(0xFF1F6438))
    }
    Text(name, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.labelMedium, fontWeight = if (isOn) FontWeight.Bold else FontWeight.Normal, color = Daura.colors.ink, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, autoSize = shrinks(MaterialTheme.typography.labelMedium))
}

@Composable
private fun Thumbnail(photo: SharePhoto, model: SharePreviewModel) {
    val picture by produceState<Bitmap?>(null, photo.id) { value = model.thumbnail(photo) }
    picture?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Box(Modifier.fillMaxSize().background(Daura.colors.stripe))
}
