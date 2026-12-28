package com.mujassir.daura.feature.quiz

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen

/** Which of the three steps of registering this is. */
@Composable
internal fun Steps(step: Int) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("Step $step of 3", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Daura.colors.goldDeep)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (one in 1..3) Box(Modifier.weight(1f).height(6.dp).background(if (one <= step) Daura.colors.gold else Daura.colors.line, CircleShape))
    }
}

/** Name and email, then the code. [onDone]: registered; the reminders are the third step. */
@Composable
internal fun RegisterScreen(round: String, onBack: () -> Unit, onJustPlay: () -> Unit, model: QuizModel = hiltViewModel(), onDone: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    // Somebody new who is signed in to Family finds those details, to change or to send.
    val parent = model.parent.takeIf { state.token == null }
    val known = state.next?.me?.takeIf { state.token != null }
    var name by rememberSaveable { mutableStateOf(state.name.ifBlank { known?.name ?: parent?.name.orEmpty() }) }
    var email by rememberSaveable { mutableStateOf(known?.email ?: parent?.email.orEmpty()) }
    var code by rememberSaveable { mutableStateOf("") }
    var isSent by rememberSaveable { mutableStateOf(false) }
    var isNew by rememberSaveable { mutableStateOf(false) }
    val wish by model.wish.collectAsStateWithLifecycle()
    val allowed = state.next?.target(round)?.languages
    val change = { isSent = false; code = ""; isNew = false; model.problem = null }
    BackHandler(isSent) { change() }

    DauraScreen("Register", if (isSent) change else onBack) { padding ->
        val idle = model.busy == null
        if (!isSent) {
            val canSend = idle && name.isNotBlank() && Regex("\\S+@\\S+\\.\\S+").matches(email.trim())
            // The same email was confirmed with a code before: only another one needs a new code.
            val isSame = known != null && email.trim().equals(known.email, ignoreCase = true)
            val send = {
                if (!canSend) Unit
                else if (isSame) model.run("register", { if (allowed != null) model.quiz.agree(allowed); onDone() }) { model.quiz.registerAgain(round, name) }
                else model.run("code", { if (allowed != null) model.quiz.agree(allowed); isSent = true }) { model.quiz.sendCode(email) }
            }
            Page(padding, end = {
                Problem(model.problem?.message)
                Note("Your name, email and answers are sent to Daura. You can delete your registration at any time.", align = TextAlign.Center)
                MainButton(if (isSame) (if (idle) "Register" else "Registering…") else if (idle) "Send me a code" else "Sending…", enabled = canSend, onClick = send)
                TextButton(onJustPlay, enabled = idle) { Text("Just play, without email") }
            }) {
                Steps(1)
                BigTitle("Your name and email")
                DauraCard {
                    CardTitle("Your name in the quiz", Modifier.padding(bottom = 10.dp))
                    NameField(name, idle) { name = it }
                    Note("Other players see it if you win. First name or nickname only.", Modifier.padding(top = 8.dp))
                }
                DauraCard {
                    CardTitle("Your email", Modifier.padding(bottom = 10.dp))
                    OutlinedTextField(
                        email, { email = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.EmailAddress; contentDescription = "Your email" }, idle, singleLine = true, shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                    )
                    Note("The organiser uses it to know who you are and to choose the prize players. Other players never see it.", Modifier.padding(top = 8.dp))
                }
                if (allowed != null) LanguageCard(allowed, wish, model.quiz::speak)
            }
        } else {
            val confirm = { if (idle && code.length == 6) model.run("register", onDone) { model.quiz.register(round, name, email, code) } }
            Page(padding, end = {
                Problem(model.problem?.message)
                MainButton(if (model.busy == "register") "Confirming…" else "Confirm", enabled = idle && code.length == 6, onClick = confirm)
            }) {
                Steps(2)
                BigTitle("Enter your code")
                Text(
                    buildAnnotatedString {
                        append(if (isNew) "We sent a new 6-digit code to " else "We sent a 6-digit code to ")
                        withStyle(SpanStyle(Daura.colors.ink, fontWeight = FontWeight.SemiBold)) { append(email.trim()) }
                        append(". It works for 10 minutes.")
                    },
                    style = MaterialTheme.typography.bodyLarge, color = Daura.colors.muted,
                )
                DauraCard {
                    CardTitle("Code", Modifier.padding(bottom = 10.dp))
                    OutlinedTextField(
                        code, { text -> code = text.mapNotNull { it.digitToIntOrNull() }.joinToString("").take(6) }, Modifier.fillMaxWidth().semantics { contentType = ContentType.SmsOtpCode; contentDescription = "6-digit code" },
                        idle, singleLine = true, shape = MaterialTheme.shapes.medium, textStyle = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp, textAlign = TextAlign.Center, fontFeatureSettings = "tnum"),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { confirm() }),
                    )
                }
                DauraCard {
                    CardTitle("No email yet?")
                    Note("Look in your spam folder, or check the address.", Modifier.padding(top = 4.dp))
                    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        TextButton({ model.run("code", { isNew = true; code = "" }) { model.quiz.sendCode(email) } }, enabled = idle) { Text(if (model.busy == "code") "Sending…" else "Send a new code") }
                        TextButton(change, enabled = idle) { Text("Change email") }
                    }
                }
            }
        }
    }
}
