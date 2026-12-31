package com.mujassir.daura.feature.quiz

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.media.Reports
import com.mujassir.daura.core.media.SharedFiles
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal const val LONGEST_CERTIFICATE_NAME = 40

@Composable
internal fun CertificatePicture(certificate: Certificate, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    // The old one stays while the next is drawn, so that typing a name does not make it blink.
    val picture by produceState<ImageBitmap?>(null, certificate) { value = CertificateDrawing(context, certificate).bitmap(1.4f).asImageBitmap() }
    Box(
        modifier.fillMaxWidth().aspectRatio(CertificateDrawing.WIDTH / CertificateDrawing.HEIGHT).clip(MaterialTheme.shapes.small).background(Daura.colors.line)
            .semantics { contentDescription = certificate.spoken; role = Role.Image },
    ) { picture?.let { Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds) } }
}

/** On the results: the certificate of this quiz, or that it waits. Its name is confirmed before it is shared. */
@Composable
internal fun CertificateCard(certificate: Certificate, isSharing: Boolean, onOpen: () -> Unit, onShare: () -> Unit) = DauraCard {
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onOpen)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            CardTitle("Your certificate")
            Icon(Icons.Rounded.ChevronRight, null, tint = Daura.colors.muted)
        }
        if (certificate.isReady) CertificatePicture(certificate, Modifier.padding(top = 12.dp))
        else Note("Waiting for approval." + if (certificate.nameFixed) "" else " You can check your name meanwhile.", Modifier.padding(top = 10.dp))
    }
    if (certificate.isReady) Button(
        if (certificate.nameFixed) onShare else onOpen, Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 48.dp), !isSharing,
        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold),
    ) {
        Icon(if (certificate.nameFixed) Icons.Rounded.Share else Icons.Rounded.WorkspacePremium, null, Modifier.padding(end = 10.dp).size(20.dp))
        Text(if (isSharing) "Making the PDF…" else if (certificate.nameFixed) "Share certificate" else "Check name and share", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun CertificateScreen(round: String, onBack: () -> Unit, model: QuizModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val certificate = state.certificate(round)
    val bar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var isSharing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { model.quiz.refreshCertificates() }
    DauraScreen("Certificate", onBack, snackbar = bar) { padding ->
        CertificatePage(padding, certificate, model.busy != null || isSharing, model.problem?.message, { name -> model.run("name") { model.quiz.nameCertificate(round, name) } }) {
            // Made on the phone and handed to the phone's own list of apps.
            if (certificate != null && !isSharing) scope.launch {
                isSharing = true
                try { SharedFiles.share(context, CertificateDrawing(context, certificate).pdf(), Reports.Format.Pdf.type) }
                catch (stopped: CancellationException) { throw stopped } catch (_: Exception) { bar.showSnackbar("The PDF could not be made. Try again.") } finally { isSharing = false }
            }
        }
    }
}

@Composable
internal fun CertificatePage(padding: PaddingValues, certificate: Certificate?, isBusy: Boolean, problem: String?, onConfirm: (String) -> Unit, onShare: () -> Unit) {
    if (certificate == null) return Page(padding) { Note("This certificate is no longer here.") }
    var name by rememberSaveable { mutableStateOf(certificate.name) }
    val typed = name.trim()
    Page(padding, end = {
        Problem(problem)
        if (!certificate.nameFixed) MainButton(if (isBusy) "One moment…" else "Confirm my name", enabled = !isBusy && typed.isNotEmpty()) { onConfirm(typed) }
        else if (certificate.isReady) MainButton(if (isBusy) "Making the PDF…" else "Share PDF", enabled = !isBusy, onClick = onShare)
    }) {
        // As it would look with the name being typed.
        CertificatePicture(if (certificate.nameFixed || typed.isEmpty()) certificate else certificate.copy(name = typed))
        if (!certificate.isReady) DauraCard {
            CardTitle("Waiting for approval")
            Note("The certificates for 1st, 2nd and 3rd place are approved by an admin first. Come back here later to save yours.", Modifier.padding(top = 4.dp))
        }
        if (!certificate.nameFixed) DauraCard {
            CardTitle("Check your name", Modifier.padding(bottom = 10.dp))
            OutlinedTextField(
                name, { name = it.take(LONGEST_CERTIFICATE_NAME) }, Modifier.fillMaxWidth().semantics { contentDescription = "Your full name" }, !isBusy, singleLine = true, shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            )
            Note("Write it as it should be on the certificate. After you confirm it, you cannot change it.", Modifier.padding(top = 8.dp))
        } else if (certificate.isReady) Note("Is something not right? Ask the organiser.")
    }
}

/** On the quiz's own page: the latest quiz, and under it all of them. Only the second for someone without any. */
@Composable
internal fun MineCard(latest: LatestQuiz?, certificate: Certificate?, onOpen: (Any) -> Unit) = DauraCard {
    if (latest != null) {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Show the results", role = Role.Button) { onOpen(QuizResult(latest.roundId, isEarlier = true)) },
            Arrangement.SpaceBetween, Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Note(if (latest.score == null) "Last quiz" else "Your last quiz")
                if (latest.startsAt > 0) Text(dayOf(latest.startsAt), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
                Text(latest.score ?: "See who won", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.green)
                if (certificate != null) Row(
                    Modifier.padding(top = 6.dp).background(Daura.colors.goldDeep.copy(alpha = 0.12f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
                    Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
                ) {
                    Icon(if (certificate.isReady) Icons.Rounded.WorkspacePremium else Icons.Rounded.Schedule, null, Modifier.size(16.dp), tint = Daura.colors.goldDeep)
                    Text(if (certificate.isReady) "Certificate ready" else "Certificate waiting for approval", style = MaterialTheme.typography.labelLarge, color = Daura.colors.goldDeep)
                }
            }
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(24.dp), tint = Daura.colors.muted)
        }
        HorizontalDivider(Modifier.padding(top = 14.dp), color = Daura.colors.line)
    }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { onOpen(MyQuizzes) }.heightIn(min = 48.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.History, null, Modifier.size(20.dp), tint = Daura.colors.green)
        Text(if (latest == null) "My quizzes and certificates" else "All my quizzes and certificates", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Daura.colors.green)
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(24.dp), tint = Daura.colors.muted)
    }
}

/** Every quiz someone took part in, the latest first, then certificates without a quiz of theirs. An email can be confirmed here too. */
@Composable
internal fun MyQuizzesScreen(onBack: () -> Unit, onOpen: (Any) -> Unit, model: QuizModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    var hasAsked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { model.quiz.refreshPlayed(); hasAsked = true }
    DauraScreen("My quizzes", onBack) { padding ->
        Page(padding) {
            val others = state.certificates.map { it.certificate }.filter { one -> state.played.none { it.quiz.roundId == one.roundId } }
            for ((quiz) in state.played) DauraCard {
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Show the results", role = Role.Button) { onOpen(QuizResult(quiz.roundId, isEarlier = true)) }, Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(quiz.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
                        Note(dayOf(quiz.startsAt))
                        Text(quiz.score, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.green)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(24.dp), tint = Daura.colors.muted)
                }
                state.certificate(quiz.roundId)?.let { CertificateButton(it, onOpen) }
            }
            for (one in others) DauraCard {
                CardTitle(one.course)
                Note(one.kindText)
                CertificateButton(one, onOpen)
            }
            val isEmpty = state.played.isEmpty() && others.isEmpty()
            if (isEmpty) CardTitle(if (!hasAsked) "One moment…" else if (state.token != null) "No quizzes yet" else "No quizzes on this phone yet")
            if (state.token != null) Note("Quizzes and certificates for ${state.next?.me?.email?.ifBlank { null } ?: "your confirmed email"} are shown here.")
            else ConfirmEmail(model, isEmpty)
        }
    }
}

private fun dayOf(time: Long) = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH).format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))

@Composable
private fun CertificateButton(one: Certificate, onOpen: (Any) -> Unit) =
    SecondButton(if (one.isReady) "Certificate" else "Certificate: waiting for approval", Modifier.padding(top = 12.dp)) { onOpen(ShowCertificate(one.roundId)) }

@Composable
private fun ConfirmEmail(model: QuizModel, isFirst: Boolean) = DauraCard {
    var email by rememberSaveable { mutableStateOf(model.parent.email.orEmpty()) }
    var code by rememberSaveable { mutableStateOf("") }
    var isSent by rememberSaveable { mutableStateOf(false) }
    val idle = model.busy == null
    CardTitle(if (isFirst) "Find your quizzes" else "Quizzes for an email")
    Note(
        if (isSent) "We sent a 6-digit code to ${email.trim()}. It works for 10 minutes."
        else "Confirm the email you gave for the course or the quiz to see its quizzes and certificates. Quizzes you played with a name only are here without it, on the phone you played on.",
        Modifier.padding(top = 4.dp, bottom = 12.dp),
    )
    if (!isSent) OutlinedTextField(
        email, { email = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.EmailAddress; contentDescription = "Your email" }, idle, singleLine = true, shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
    ) else OutlinedTextField(
        code, { text -> code = text.mapNotNull { it.digitToIntOrNull() }.joinToString("").take(6) }, Modifier.fillMaxWidth().semantics { contentType = ContentType.SmsOtpCode; contentDescription = "6-digit code" },
        idle, singleLine = true, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
    )
    Problem(model.problem?.message, Modifier.padding(top = 8.dp))
    if (!isSent) MainButton(if (idle) "Send me a code" else "Sending…", Modifier.padding(top = 12.dp), idle && Regex("\\S+@\\S+\\.\\S+").matches(email.trim())) { model.run("code", { isSent = true }) { model.quiz.sendCertificateCode(email) } }
    else {
        MainButton(if (idle) "Confirm" else "Confirming…", Modifier.padding(top = 12.dp), idle && code.length == 6) { model.run("signin") { model.quiz.signIn(email, code) } }
        TextButton({ isSent = false; code = ""; model.problem = null }, Modifier.align(Alignment.CenterHorizontally), idle) { Text("Change email", fontWeight = FontWeight.SemiBold) }
    }
}
