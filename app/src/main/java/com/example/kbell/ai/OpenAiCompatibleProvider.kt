package com.example.kbell.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Any chat model with an OpenAI-compatible API: the address, the model name and the key are set
 * in the app settings, so switching providers needs no change in code.
 */
class OpenAiCompatibleProvider(
    private val baseUrl: String,
    private val model: String,
    private val apiKey: String,
    /** False for models without vision: they only get the description of the movement. */
    private val acceptsImages: Boolean = true,
    private val client: OkHttpClient = defaultClient(),
) : AnalysisProvider, TextModel {

    /** The text sent to the model by the last call, without its images, and the text that came back. */
    var lastExchange: Pair<String, String>? = null
        private set

    override suspend fun analyse(request: ClipRequest): ClipAnalysis {
        val body = chatRequestBody(
            model = model,
            system = ClipPrompt.system(),
            user = request.motionSummary,
            images = if (acceptsImages) request.images else emptyList(),
            thinkingOff = isDeepSeek(baseUrl),
        )
        return ClipAnalysisParser.parse(complete(body))
    }

    /** A question in text, answered in text. */
    override suspend fun ask(system: String, user: String): String = complete(
        chatRequestBody(
            model = model,
            system = system,
            user = user,
            images = emptyList(),
            // A set of exercises with a note to each is longer than a description of one exercise.
            maxTokens = 2000,
            thinkingOff = isDeepSeek(baseUrl),
        ),
    )

    /** Sends the smallest possible request, to check the address, the model and the key. */
    suspend fun ping(): String = complete(
        chatRequestBody(
            model = model,
            system = "Ты проверка связи. Ответь только объектом json вида {\"ok\": true} и ничем другим.",
            user = "Проверка связи.",
            images = emptyList(),
            thinkingOff = isDeepSeek(baseUrl),
        ),
    ).take(80)

    private suspend fun complete(requestBody: String): String = withContext(Dispatchers.IO) {
        val request = try {
            Request.Builder()
                .url(endpoint(baseUrl))
                .header("Authorization", "Bearer $apiKey")
                .post(requestBody.toRequestBody(JSON))
                .build()
        } catch (e: IllegalArgumentException) {
            throw ProviderException("Неверный адрес API: $baseUrl", e)
        }
        val sent = requestBody.replace(IMAGE, "\"<image>\"")
        lastExchange = sent to "(no answer)"
        try {
            client.newCall(request).await().use { response ->
                val raw = response.body?.string().orEmpty()
                lastExchange = sent to raw
                if (!response.isSuccessful) throw ProviderException(failure(response.code, raw))
                contentOf(raw) ?: throw ProviderException("Нейросеть вернула пустой ответ. Попробуйте ещё раз.")
            }
        } catch (e: IOException) {
            lastExchange = sent to "(no answer: ${e.javaClass.simpleName}: ${e.message})"
            throw ProviderException("Нет связи с сервером: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        /** An inline image of a request; the debug record keeps the text and leaves these out. */
        private val IMAGE = Regex("\"data:image/[a-z]+;base64,[^\"]*\"")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()

        /** The chat endpoint under the given address; an address that already ends with it is kept as is. */
        fun endpoint(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
        }

        /** DeepSeek reasons before answering by default, which is slow and costs tokens; that is switched off. */
        fun isDeepSeek(baseUrl: String): Boolean = runCatching { URI(baseUrl.trim()).host }.getOrNull()
            ?.endsWith("deepseek.com") == true

        /** The request in the OpenAI chat format: a system prompt and a user turn with text and inline images. */
        fun chatRequestBody(
            model: String,
            system: String,
            user: String,
            images: List<ByteArray>,
            jsonMode: Boolean = true,
            thinkingOff: Boolean = false,
            maxTokens: Int = 1200,
        ): String = buildJsonObject {
            put("model", model)
            putJsonArray("messages") {
                add(buildJsonObject { put("role", "system"); put("content", system) })
                add(
                    buildJsonObject {
                        put("role", "user")
                        put("content", userContent(user, images))
                    },
                )
            }
            put("temperature", 0.2)
            put("max_tokens", maxTokens)
            if (jsonMode) putJsonObject("response_format") { put("type", "json_object") }
            if (thinkingOff) putJsonObject("thinking") { put("type", "disabled") }
        }.toString()

        private fun userContent(user: String, images: List<ByteArray>): JsonElement = if (images.isEmpty()) {
            JsonPrimitive(user)
        } else {
            buildJsonArray {
                add(buildJsonObject { put("type", "text"); put("text", user) })
                for (image in images) {
                    add(
                        buildJsonObject {
                            put("type", "image_url")
                            putJsonObject("image_url") {
                                put("url", "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(image))
                            }
                        },
                    )
                }
            }
        }

        /** The assistant's text of a chat response, whatever shape providers use for the content. */
        fun contentOf(responseBody: String): String? {
            val root = runCatching { json.parseToJsonElement(responseBody) as? JsonObject }.getOrNull()
            val choice = (root?.get("choices") as? JsonArray)?.firstOrNull() as? JsonObject
            val content = (choice?.get("message") as? JsonObject)?.get("content") ?: return plainText(responseBody)
            return when (content) {
                is JsonPrimitive -> content.content.takeIf { it.isNotBlank() }
                is JsonArray -> content.mapNotNull { part ->
                    val piece = part as? JsonObject ?: return@mapNotNull null
                    val type = (piece["type"] as? JsonPrimitive)?.content
                    if (type == "image_url" || type == "refusal") null else (piece["text"] as? JsonPrimitive)?.content
                }.joinToString("").takeIf { it.isNotBlank() }
                else -> plainText(responseBody)
            }
        }

        /** Some providers answer with plain text instead of the chat envelope. */
        private fun plainText(responseBody: String): String? =
            responseBody.trim().takeIf { it.isNotEmpty() && !it.startsWith('{') }

        private fun failure(code: Int, responseBody: String): String {
            val root = runCatching { json.parseToJsonElement(responseBody) as? JsonObject }.getOrNull()
            val nested = root?.get("error") as? JsonObject
            val detail = listOfNotNull(nested?.get("message"), root?.get("message"))
                .firstNotNullOfOrNull { (it as? JsonPrimitive)?.content }
                ?.take(200)
            val reason = when (code) {
                401, 403 -> "Неверный ключ API."
                404 -> "Адрес или модель не найдены."
                429 -> "Превышен лимит запросов или закончен баланс."
                in 400..499 -> "Сервер отклонил запрос."
                else -> "Сервер ответил ошибкой."
            }
            return if (detail == null) reason else "$reason $detail"
        }
    }
}

/** The response of the call. Cancelling the waiting coroutine cancels the call and its connection. */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

        override fun onResponse(call: Call, response: Response) = continuation.resume(response) { response.close() }
    })
}
