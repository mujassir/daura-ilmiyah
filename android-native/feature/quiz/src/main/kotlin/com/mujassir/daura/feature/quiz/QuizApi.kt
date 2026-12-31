package com.mujassir.daura.feature.quiz

import com.mujassir.daura.core.data.json.DauraJson
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Something the quiz server would not do. [message] is for people; [code] is to act on. */
class QuizError(val status: Int, val code: String, message: String) : IOException(message) {
    val isOffline get() = code == OFFLINE
    /** No fault of what was sent: it can work later. A server from before the question answers 404. */
    val isPassing get() = isOffline || status == 404 || status == 429 || status >= 500
    /** The server does not know the player any more. */
    val isUnknownPlayer get() = code == "unauthorized"

    companion object {
        const val OFFLINE = "offline"
        fun offline() = QuizError(0, OFFLINE, "No connection. Check the internet and try again.")
    }
}

class QuizAddress(val url: String) { companion object { val built get() = QuizAddress(BuildConfig.QUIZ_API_URL) } }

/** The quiz server. [key]: the player's token, or the key of a round. */
@Singleton
class QuizApi @Inject constructor(private val http: OkHttpClient, address: QuizAddress, private val clock: QuizClock) {
    @Serializable private data class Failure(val error: Detail) { @Serializable data class Detail(val code: String, val message: String = "") }

    private val base = address.url.toHttpUrl()

    suspend fun next(token: String?): QuizNext = decode<QuizNext>(text(request("GET", "v1/next", token))).also { clock.heard(it.serverTime) }
    suspend fun sendCode(email: String, device: String) { text(request("POST", "v1/code", null, body(CodeRequest(email, device)))) }
    internal suspend fun register(token: String?, what: RegisterRequest): RegisterAnswer = decode(text(request("POST", "v1/register", token, body(what))))
    internal suspend fun named(what: NamedRequest) { text(request("POST", "v1/named", null, body(what))) }
    suspend fun delete(token: String) { text(request("DELETE", "v1/player", token)) }
    suspend fun results(round: String, key: String?): QuizResults = decode(text(request("GET", "v1/rounds/$round/results", key)))
    suspend fun sendCertificateCode(email: String, device: String) { text(request("POST", "v1/code", null, body(CodeRequest(email, device, "certificates")))) }
    /** Confirms an email without enrolling for a quiz. */
    internal suspend fun signIn(what: SignInRequest): SignedIn = decode(text(request("POST", "v1/signin", null, body(what))))
    internal suspend fun quizzes(token: String): PlayedQuizzes = decode(text(request("GET", "v1/quizzes", token)))
    internal suspend fun certificates(token: String): Certificates = decode(text(request("GET", "v1/certificates", token)))
    internal suspend fun nameCertificate(round: String, name: String, key: String?): CertificateNamed = decode(text(request("POST", "v1/certificates/$round/name", key, body(CertificateName(name)))))
    suspend fun report(round: String, name: String, device: String) { text(request("POST", "v1/report", null, body(ReportRequest(round, name, device)))) }
    /** The live round, for a WebSocket. */
    fun play(round: String): Request = request("GET", "v1/rounds/$round/play", null)

    private fun request(method: String, path: String, key: String?, body: RequestBody? = null) =
        Request.Builder().url(base.newBuilder().addPathSegments(path).build()).method(method, body).apply { if (key != null) header("Authorization", "Bearer $key") }.build()
    private inline fun <reified T> body(what: T) = DauraJson.encodeToString(what).toRequestBody(JSON)
    private inline fun <reified T> decode(text: String): T = try { DauraJson.decodeFromString<T>(text) } catch (_: IllegalArgumentException) { throw QuizError(500, "server_error", UNKNOWN) }

    private suspend fun text(request: Request): String = withContext(Dispatchers.IO) {
        try {
            http.newCall(request).await().use { response ->
                val text = response.body.string()
                if (response.isSuccessful) return@use text
                val failure = runCatching { DauraJson.decodeFromString<Failure>(text) }.getOrNull()?.error
                // A 401 that is not the quiz's own, such as a Wi-Fi sign-in page's, must not forget the player.
                if (failure == null && response.code == 401) throw QuizError.offline()
                throw QuizError(response.code, failure?.code ?: "server_error", failure?.message?.ifBlank { null } ?: UNKNOWN)
            }
        } catch (known: QuizError) {
            throw known
        } catch (_: IOException) {
            throw QuizError.offline()
        }
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { waiting ->
        waiting.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (waiting.isActive) waiting.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) = waiting.resume(response) { _, late, _ -> late.close() }
        })
    }

    internal companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        const val UNKNOWN = "Something went wrong. Try again."
    }
}
