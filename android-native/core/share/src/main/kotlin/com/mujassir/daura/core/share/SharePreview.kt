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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.audio.Reciter
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.content.quran.Translation
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.ArabicLabel
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.UrduText
import com.mujassir.daura.core.design.rememberHaptics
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

private enum class Options { Background, Translation, Text, Layout }

@OptIn(ExperimentalMaterial3Api::class)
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
    BackHandler(onBack = SharePreviews::close)
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(model::keep) }
    Scaffold(
        topBar = {
            TopAppBar(
                { if (state.piece.isRecited) Kinds(state.film != null, model::show) else Text("Preview", fontWeight = FontWeight.SemiBold) }, navigationIcon = { IconButton(SharePreviews::close) { Icon(Icons.Rounded.Close, "Cancel") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Daura.colors.canvas),
            )
        },
        containerColor = Daura.colors.canvas,
    ) { padding ->
        val options: @Composable (Modifier) -> Unit = { OptionTabs(tab, { one -> tab = one }, state, model, { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, it) }
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding), Alignment.TopCenter) {
            // On its side, a tablet or a phone has the options beside the card.
            if (maxWidth > maxHeight && (maxWidth >= 840.dp || maxHeight < 480.dp)) Row(Modifier.fillMaxSize().padding(horizontal = if (maxWidth >= 840.dp) 24.dp else 16.dp).padding(bottom = 12.dp), Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f)) { Card(state, picture, model, Modifier.weight(1f)); film?.let { Voice(state, it, canSend, model) }; Notice(state, picture, model) }
                Column(Modifier.width(if (this@BoxWithConstraints.maxWidth >= 840.dp) 400.dp else 340.dp)) { options(Modifier.weight(1f)); Actions(state, canSend, model) }
            } else Column(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                Card(state, picture, model, Modifier.weight(1f))
                film?.let { Voice(state, it, canSend, model) }
                Notice(state, picture, model)
                options(Modifier.height(if (this@BoxWithConstraints.maxHeight >= 960.dp) 380.dp else 290.dp))
                Actions(state, canSend, model)
            }
        }
    }
    state.problem?.let { AlertDialog(model::seen, title = { Text(it.title) }, text = { Text(it.text) }, confirmButton = { TextButton(model::seen) { Text("OK") } }) }
}

/** What is made of an ayah. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Kinds(isVideo: Boolean, onChoose: (Boolean) -> Unit) = SingleChoiceSegmentedButtonRow(Modifier.widthIn(max = 260.dp)) {
    listOf("Picture" to false, "Video" to true).forEachIndexed { index, (name, video) ->
        SegmentedButton(isVideo == video, { onChoose(video) }, SegmentedButtonDefaults.itemShape(index, 2), icon = {}) {
            Text(name, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge, autoSize = shrinks(MaterialTheme.typography.labelLarge))
        }
    }
}

/** The picture itself, just as it is sent, or the video where it plays. */
@Composable
private fun Card(state: ShareState, picture: SharePicture?, model: SharePreviewModel, modifier: Modifier) = Box(modifier.fillMaxWidth().padding(vertical = 10.dp), Alignment.Center) {
    val shape = RoundedCornerShape(14.dp)
    if (picture != null) {
        val image = remember(picture) { picture.bitmap.asImageBitmap() }
        Image(
            image, "${if (state.film != null) "Video" else "Picture"} card: ${state.plain}", Modifier.aspectRatio(image.width / image.height.toFloat(), matchHeightConstraintsFirst = image.height > image.width).shadow(8.dp, shape).clip(shape).alpha(if (picture.fits) 1f else 0.35f),
            contentScale = ContentScale.Fit, filterQuality = FilterQuality.High,
        )
    }
    state.film?.playing?.let { file ->
        val size = state.look.shape
        ShareFilmView(file, model::stopFilm, Modifier.aspectRatio(size.width / size.height.toFloat(), matchHeightConstraintsFirst = size.height > size.width).clip(shape))
    }
    if (picture == null || !state.isReady && !state.isFailed || state.film?.let { it.audio == null && !it.isFailed } == true) CircularProgressIndicator()
}

/** Under the card of a video: play it, whose voice it has, and how many ayat. */
@Composable
private fun Voice(state: ShareState, film: ShareFilm, canPlay: Boolean, model: SharePreviewModel) = Row(
    Modifier.fillMaxWidth().padding(bottom = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    val progress = film.progress
    if (progress != null) {
        Box(Modifier.size(48.dp), Alignment.Center) {
            CircularProgressIndicator({ progress }, Modifier.size(44.dp))
            IconButton(model::stopFilm) { Icon(Icons.Rounded.Close, "Stop Making the Video", tint = Daura.colors.green) }
        }
        Text("Making the video… ${(progress * 100).roundToInt()}%", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
        return@Row
    }
    val isPlaying = film.playing != null
    FilledIconButton(if (isPlaying) model::stopFilm else model::play, Modifier.size(48.dp), enabled = isPlaying || canPlay) {
        Icon(if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, if (isPlaying) "Stop" else "Play the Video")
    }
    var isChoosing by rememberSaveable { mutableStateOf(false) }
    Person("Reciter", state.reciter.name, { ReciterAvatar(state.reciter, model.reciterPhotos, 38.dp) }, Modifier.weight(1f), { isChoosing = true }) {
        // Beside the number of ayat there is only room for one of the names.
        if (film.most == 1) ArabicLabel(state.reciter.arabic, Modifier.weight(1f, fill = false), size = 14.sp, color = Daura.colors.muted, font = ArabicFont.System, maxLines = 1)
        if (!state.reciter.isMurattal) Text(state.reciter.style, style = MaterialTheme.typography.labelSmall, color = Daura.colors.goldDeep, maxLines = 1)
    }
    if (isChoosing) ReciterSheet(state.reciter, model.reciterPhotos, { one -> model.change { it.copy(reciter = one.id) } }) { isChoosing = false }
    val ayat = { count: Int -> if (count == 1) "1 ayah" else "$count ayat" }
    if (film.most > 1) Picker(ayat(film.ayat), "Ayat", Modifier.width(112.dp)) { close ->
        for (count in 1..film.most) Item(ayat(count), count == film.ayat) { close(); model.recite(count) }
    }
}

/** Whose voice or words they are, as in the bar of the readers. Opens the same list as there. */
@Composable
private fun Person(title: String, name: String, avatar: @Composable () -> Unit, modifier: Modifier = Modifier, onClick: () -> Unit, detail: @Composable RowScope.() -> Unit) = Row(
    modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Daura.colors.card).clickable(onClickLabel = "Choose the ${title.lowercase()}", role = Role.Button, onClick = onClick)
        .semantics { contentDescription = "$title: $name" }.heightIn(min = 52.dp).padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    avatar()
    Column(Modifier.weight(1f)) {
        Text(name, style = MaterialTheme.typography.titleSmall, color = Daura.colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = detail)
    }
    Icon(Icons.Rounded.UnfoldMore, null, tint = Daura.colors.muted)
}

@Composable
private fun Picker(chosen: String, title: String, modifier: Modifier, items: @Composable ColumnScope.(close: () -> Unit) -> Unit) = Box(modifier) {
    var isOpen by remember { mutableStateOf(false) }
    Option(Modifier.semantics { contentDescription = title }.selectable(false, role = Role.DropdownList) { isOpen = true }) {
        Text(chosen, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Daura.colors.green, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Rounded.ArrowDropDown, null, tint = Daura.colors.muted)
    }
    DropdownMenu(isOpen, { isOpen = false }) { items { isOpen = false } }
}

@Composable
private fun Notice(state: ShareState, picture: SharePicture?, model: SharePreviewModel) {
    val film = state.film
    if (state.isFailed && !state.isReady || film?.isFailed == true) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (film?.isMissing == true) "This reciter’s recording cannot be cut to these words. Choose another reciter." else if (film?.isFailed == true) "This recitation needs the internet. Try again, or choose another reciter." else "This translation needs the internet the first time.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
        if (film?.isMissing != true) TextButton(model::tryAgain) { Text("Try Again") }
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
    PrimaryTabRow(tab.ordinal, containerColor = Color.Transparent, divider = {}) {
        for (one in Options.entries) Tab(tab == one, { onTab(one) }, unselectedContentColor = Daura.colors.muted) {
            // Not its `text`, which leaves no room for the longer names on a phone.
            Text(one.name, Modifier.padding(vertical = 14.dp), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge, autoSize = shrinks(MaterialTheme.typography.labelLarge))
        }
    }
    // Each tab starts at its top.
    val scroll = remember(tab) { androidx.compose.foundation.ScrollState(0) }
    Column(Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 10.dp), Arrangement.spacedBy(10.dp)) {
        when (tab) {
            Options.Background -> BackgroundOptions(state, model, onPick)
            Options.Translation -> TranslationOptions(state, model)
            Options.Text -> TextOptions(state, model)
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
}

@Composable
private fun BackgroundOptions(state: ShareState, model: SharePreviewModel, onPick: () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(), Arrangement.spacedBy(8.dp)) {
        for (group in ShareGroup.entries) FilterChip(state.group == group, { model.open(group) }, { Text(group.name) })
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
    val ownIsOn = hasPhoto && own != null && state.look.photo == own.id
    Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(), Arrangement.spacedBy(10.dp)) {
        Tile("Your Photo", ownIsOn, Modifier.width(80.dp), { if (own != null && !ownIsOn) model.use(own) else onPick() }) {
            if (own != null) Thumbnail(own, model)
            else Box(Modifier.fillMaxSize().background(Daura.colors.card), Alignment.Center) { Icon(Icons.Rounded.AddPhotoAlternate, null, tint = Daura.colors.green) }
        }
        for (photo in state.photos) Tile(photo.name, hasPhoto && state.photo == photo, Modifier.width(80.dp), { model.use(photo) }) { Thumbnail(photo, model) }
    }
    if (ownIsOn) Row(Modifier.fillMaxWidth()) {
        TextButton(onPick) { Text("Choose Another") }
        TextButton({ model.removeOwn() }) { Text("Remove Your Photo", color = Daura.colors.red) }
    }
    if (style == ShareStyle.Photo) Measure("Shade", state.look.shade, 0f..1f) { new -> model.change { it.copy(shade = new) } }
    if (style == ShareStyle.Photo || style == ShareStyle.Page) Measure("Blur", state.look.blur, 0f..ShareLook.MAX_BLUR) { new -> model.change { it.copy(blur = new) } }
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

@Composable
private fun TranslationOptions(state: ShareState, model: SharePreviewModel) {
    Toggle("Translation", state.look.showsMeaning) { on -> model.change { it.copy(showsMeaning = on) } }
    if (state.look.showsMeaning) {
        if (state.piece.verse != null) {
            var isChoosing by rememberSaveable { mutableStateOf(false) }
            val chosen = state.translation
            Person("Translator", chosen.translator, { Initials(chosen.translator, Modifier.size(38.dp).clip(CircleShape), 38.dp) }, onClick = { isChoosing = true }) {
                Text(chosen.language, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
                chosen.nativeTranslator?.let {
                    if (chosen.rightToLeft) UrduText(it, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
                    else Text(it, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (isChoosing) TranslatorSheet(chosen, { one -> model.change { it.choose(one, state.support) } }) { isChoosing = false }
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
private fun Toggle(title: String, isOn: Boolean, onChange: (Boolean) -> Unit) = Option(Modifier.toggleable(isOn, role = Role.Switch, onValueChange = onChange)) {
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Daura.colors.ink)
    Switch(isOn, null)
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
private fun Tile(name: String, isOn: Boolean, modifier: Modifier, onClick: () -> Unit, picture: @Composable () -> Unit) = Column(
    modifier.clip(MaterialTheme.shapes.small).selectable(isOn, role = Role.RadioButton, onClick = onClick), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
) {
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxWidth().height(76.dp).clip(shape).border(if (isOn) 3.dp else 1.dp, if (isOn) Daura.colors.green else Daura.colors.line, shape)) {
        Box(Modifier.fillMaxSize().padding(if (isOn) 3.dp else 1.dp).clip(RoundedCornerShape(10.dp))) { picture() }
        if (isOn) Icon(Icons.Rounded.CheckCircle, null, Modifier.align(Alignment.TopEnd).padding(7.dp).size(20.dp).background(Color.White, CircleShape), tint = Color(0xFF1F6438))
    }
    Text(name, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.labelMedium, fontWeight = if (isOn) FontWeight.Bold else FontWeight.Normal, color = Daura.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Thumbnail(photo: SharePhoto, model: SharePreviewModel) {
    val picture by produceState<Bitmap?>(null, photo.id) { value = model.thumbnail(photo) }
    picture?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Box(Modifier.fillMaxSize().background(Daura.colors.stripe))
}
