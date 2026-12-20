package com.example.kbell.ai

import com.example.kbell.core.model.Arms
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.Sides
import com.example.kbell.core.model.SignalId
import com.example.kbell.core.pose.BodySignals
import com.example.kbell.core.pose.Posture
import com.example.kbell.core.recognition.Channel
import com.example.kbell.core.recognition.FakeMotion
import com.example.kbell.core.recognition.MotionAnalyzer
import com.example.kbell.core.recognition.TemplateMatcher
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ClipAnalysisParserTest {
    private val answer = """
        Вот что я вижу:
        ```json
        {"name": "Фермерская прогулка",
         "description": "Гиря в опущенной руке, ходьба с прямой спиной.",
         "pattern": "Шаги чередуются, корпус неподвижен.",
         "primaryMuscles": ["CORE", "QUADS", "calves"],
         "secondaryMuscles": "core, forearms",
         "sides": "unilateral", "mode": "TIME", "signal": "WRIST_HEIGHT",
         "expectedReps": 0, "targetReps": 9999, "workSeconds": "45", "restSeconds": -3}
        ```
    """.trimIndent()

    @Test
    fun `an answer wrapped in prose and markdown is read`() {
        val a = ClipAnalysisParser.parse(answer)
        assertEquals("Фермерская прогулка", a.name)
        assertEquals(listOf(Muscle.CORE, Muscle.QUADS), a.primaryMuscles)
        assertEquals(listOf(Muscle.CORE), a.secondaryMuscles)
        assertEquals(Sides.UNILATERAL, a.sides)
        assertEquals(CountingMode.TIME, a.mode)
    }

    @Test
    fun `numbers are clamped and missing ones fall back to defaults`() {
        val a = ClipAnalysisParser.parse(answer)
        assertEquals(ClipAnalysisParser.MAX_REPS, a.targetReps)
        assertEquals(45, a.workSeconds)
        assertEquals(ClipAnalysisParser.DEFAULT_REST_SECONDS, a.restSeconds)
        assertEquals(0, a.expectedReps)
    }

    @Test
    fun `a time-counted exercise gets no signal even if the model names one`() {
        assertNull(ClipAnalysisParser.parse(answer).signal)

        val reps = ClipAnalysisParser.parse("""{"name":"Жим","mode":"REPS","signal":"elbow_angle"}""")
        assertEquals(SignalId.ELBOW_ANGLE, reps.signal)
        assertEquals(CountingMode.REPS, reps.mode)
    }

    @Test
    fun `a name is required`() {
        try {
            ClipAnalysisParser.parse("""{"name":"   ","mode":"REPS"}""")
            fail("a blank name was accepted")
        } catch (e: ProviderException) {
            assertTrue(e.message!!.contains("не назвала"))
        }
    }

    @Test
    fun `text that is not json is rejected`() {
        try {
            ClipAnalysisParser.parse("Извините, я не могу помочь с этим.")
            fail("prose was accepted")
        } catch (e: ProviderException) {
            assertTrue(e.message!!.contains("json"))
        }
    }
}

class OpenAiCompatibleProviderTest {
    /** Answers every request the same way and remembers the last one. */
    private class Server(private val status: Int, private val body: String) : Interceptor {
        var last: Request? = null

        override fun intercept(chain: Interceptor.Chain): Response {
            last = chain.request()
            return Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("answer")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
    }

    private val answer =
        """{"choices":[{"message":{"role":"assistant","content":"{\"name\":\"Жим\",\"mode\":\"REPS\",\"signal\":\"WRIST_HEIGHT\",\"expectedReps\":6}"}}]}"""

    private fun provider(server: Server, baseUrl: String = "https://api.deepseek.com/v1", images: Boolean = true) =
        OpenAiCompatibleProvider(
            baseUrl = baseUrl,
            model = "deepseek-flash",
            apiKey = "sk-test",
            acceptsImages = images,
            client = OkHttpClient.Builder().addInterceptor(server).build(),
        )

    /** The JSON of the last request the server saw. */
    private fun Server.requestBody() = Json.parseToJsonElement(
        Buffer().also { last!!.body!!.writeTo(it) }.readUtf8(),
    ).jsonObject

    @Test
    fun `the request follows the OpenAI chat format`() = runBlocking {
        val server = Server(200, answer)
        val analysis = provider(server).analyse(ClipRequest(listOf(byteArrayOf(1), byteArrayOf(2)), "движение"))

        assertEquals("Жим", analysis.name)
        assertEquals(6, analysis.expectedReps)
        assertEquals("https://api.deepseek.com/v1/chat/completions", server.last!!.url.toString())
        assertEquals("Bearer sk-test", server.last!!.header("Authorization"))

        val body = server.requestBody()
        assertEquals("deepseek-flash", body["model"]!!.jsonPrimitive.content)
        val messages = body["messages"]!!.jsonArray
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        val user = messages[1].jsonObject
        assertEquals("user", user["role"]!!.jsonPrimitive.content)
        val parts = user["content"]!!.jsonArray
        assertEquals("text", parts[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("движение", parts[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("image_url", parts[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue(parts[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content.startsWith("data:image/jpeg;base64,"))
        assertEquals(3, parts.size)
        assertEquals("json_object", body["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        // DeepSeek reasons before answering unless told not to.
        assertEquals("disabled", body["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a model without vision gets only the text`() = runBlocking {
        val server = Server(200, answer)
        provider(server, images = false).analyse(ClipRequest(listOf(byteArrayOf(1)), "движение"))

        val user = server.requestBody()["messages"]!!.jsonArray[1].jsonObject
        assertEquals("движение", user["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun `another provider is not told how to think`() = runBlocking {
        val server = Server(200, answer)
        provider(server, baseUrl = "http://10.0.2.2:8765/v1").analyse(ClipRequest(emptyList(), "движение"))

        assertEquals("http://10.0.2.2:8765/v1/chat/completions", server.last!!.url.toString())
        assertNull(server.requestBody()["thinking"])
    }

    @Test
    fun `an address that already points at the endpoint is kept`() {
        assertEquals("https://x.example/v1/chat/completions", OpenAiCompatibleProvider.endpoint("https://x.example/v1/chat/completions/"))
        assertEquals("https://x.example/chat/completions", OpenAiCompatibleProvider.endpoint("  https://x.example "))
    }

    @Test
    fun `errors are explained`() {
        fun message(status: Int, body: String): String? = runBlocking {
            try {
                provider(Server(status, body)).analyse(ClipRequest(emptyList(), "текст"))
                null
            } catch (e: ProviderException) {
                e.message
            }
        }
        assertEquals("Неверный ключ API. Authentication Fails", message(401, """{"error":{"message":"Authentication Fails"}}"""))
        assertEquals("Адрес или модель не найдены.", message(404, "not found"))
        assertEquals("Сервер отклонил запрос. bad request", message(400, """{"message":"bad request"}"""))
        assertEquals("Сервер ответил ошибкой.", message(503, ""))
        assertNull(message(200, answer))
        assertEquals(
            "Нейросеть вернула пустой ответ. Попробуйте ещё раз.",
            message(200, """{"choices":[{"message":{"content":"  "}}]}"""),
        )
    }

    @Test
    fun `content given as parts is joined`() {
        val parts = """{"choices":[{"message":{"content":[{"type":"text","text":"{\"name\":"},{"type":"text","text":"\"Тяга\"}"}]}}]}"""
        assertEquals("""{"name":"Тяга"}""", OpenAiCompatibleProvider.contentOf(parts))
        assertTrue(OpenAiCompatibleProvider.contentOf(answer)!!.startsWith("""{"name":"Жим""""))
    }
}

class ClipPromptTest {
    @Test
    fun `the system prompt names every allowed code and shows the json shape`() {
        val system = ClipPrompt.system()
        assertTrue(system.contains("json"))
        Muscle.entries.forEach { assertTrue(it.name, system.contains(it.name)) }
        SignalId.entries.forEach { assertTrue(it.name, system.contains(it.name)) }
        assertTrue(system.contains("\"expectedReps\""))
    }

    @Test
    fun `the description tells what the body did`() {
        val features = MotionAnalyzer.analyse(FakeMotion.press(0, 9.0))!!
        val text = ClipPrompt.describe(features, frameCount = 270, durationMs = 9_000)

        assertTrue(text, text.contains("270 кадров за 9,00 с"))
        assertTrue(text, text.contains("правая рука"))
        assertEquals(6, features.channels.getValue(Channel.WRIST_R).cycles)
        assertTrue(text, Regex("""запястье правое: 0,8\d…2,1\d \(длины торса\); 6""").containsMatchIn(text))
        assertTrue(text, text.contains("Самый периодичный сигнал: ${features.mostPeriodic()!!.label}."))
        assertTrue(text, Regex("""Локоть рабочей руки: от \d+° до \d+°""").containsMatchIn(text))
    }

    @Test
    fun `without a skeleton the model is told to rely on the stills`() {
        val text = ClipPrompt.describe(null, frameCount = 0, durationMs = 0)
        assertTrue(text.contains("Скелет распознать не удалось"))
    }
}

class ClipDraftTest {
    private fun analysis(
        signal: SignalId? = SignalId.WRIST_HEIGHT,
        expectedReps: Int = 6,
        mode: CountingMode = CountingMode.REPS,
    ) = ClipAnalysis(
        name = "Жим сбоку",
        description = "Жим из упора у плеча",
        pattern = "Рука идёт вверх и опускается",
        primaryMuscles = listOf(Muscle.SHOULDERS),
        secondaryMuscles = listOf(Muscle.ARMS),
        sides = Sides.UNILATERAL,
        mode = mode,
        signal = signal,
        expectedReps = expectedReps,
        targetReps = 10,
        workSeconds = 40,
        restSeconds = 20,
    )

    @Test
    fun `the signal of the model is kept when the clip counts the same`() {
        val draft = ClipDraft.fromAnalysis(analysis(), FakeMotion.press(0, 9.0))
        assertEquals(SignalId.WRIST_HEIGHT, draft.rule!!.signal)
        assertEquals(6, draft.countedReps)
        assertEquals(6, draft.expectedReps)
        assertNull(draft.warning)
        assertEquals(Sides.UNILATERAL, draft.sides)
        assertEquals(10, draft.targetReps)
        assertEquals(SignalId.WRIST_HEIGHT, draft.template.signal)
        assertEquals(Arms.ONE, draft.template.arms)
    }

    @Test
    fun `thresholds sit a third of the way from each end of the movement`() {
        val rule = ClipDraft.fromAnalysis(analysis(), FakeMotion.press(0, 9.0)).rule!!
        assertEquals(1.30, rule.enter, 0.06)
        assertEquals(1.72, rule.exit, 0.06)
        assertTrue(rule.enter < rule.exit)
    }

    @Test
    fun `a signal that does not repeat in the clip is replaced by the one that counts it right`() {
        val draft = ClipDraft.fromAnalysis(analysis(signal = SignalId.KNEE_ANGLE), FakeMotion.press(0, 9.0))
        assertEquals(SignalId.WRIST_HEIGHT, draft.rule!!.signal)
        assertEquals(6, draft.countedReps)
        assertTrue(draft.warning!!, draft.warning.contains("6"))
        assertTrue(draft.warning, draft.warning.contains("колене"))
    }

    @Test
    fun `a wrong expectation keeps the model's signal and leaves a warning`() {
        val draft = ClipDraft.fromAnalysis(analysis(expectedReps = 2), FakeMotion.press(0, 9.0))
        assertEquals(SignalId.WRIST_HEIGHT, draft.rule!!.signal)
        assertEquals(6, draft.countedReps)
        assertTrue(draft.warning!!.contains("2"))
    }

    @Test
    fun `a signal that counts nothing on a moving clip is replaced`() {
        // The model counts by the wrist, but the clip shows a squat: the wrists never move.
        val clip = FakeMotion.squat(0, 8.0)
        val draft = ClipDraft.fromAnalysis(analysis(expectedReps = 5), clip)
        assertEquals(SignalId.KNEE_ANGLE, draft.rule!!.signal)
        assertEquals(5, draft.countedReps)
        assertTrue(draft.warning!!, draft.warning.contains("запястья"))
    }

    @Test
    fun `without a model the clip alone gives the counting rule`() {
        val draft = ClipDraft.fromClip(FakeMotion.squat(0, 8.0))
        assertEquals(SignalId.KNEE_ANGLE, draft.rule!!.signal)
        assertEquals(5, draft.countedReps)
        assertEquals(CountingMode.REPS, draft.mode)
        assertEquals(Sides.BILATERAL, draft.sides)
        assertEquals("", draft.name)
        assertNull(draft.warning)

        assertEquals(Sides.UNILATERAL, ClipDraft.fromClip(FakeMotion.clean(0, 8.0)).sides)
    }

    @Test
    fun `a clip without repetitions becomes an exercise counted by time`() {
        val draft = ClipDraft.fromClip(FakeMotion.still(0, 8.0))
        assertNull(draft.rule)
        assertEquals(CountingMode.TIME, draft.mode)
        assertTrue(draft.warning!!.contains("по времени"))
    }

    @Test
    fun `a time-counted exercise has no rule and is recognised by its posture`() {
        val draft = ClipDraft.fromAnalysis(analysis(mode = CountingMode.TIME), FakeMotion.getUp(0, 16.0))
        assertNull(draft.rule)
        assertEquals(CountingMode.TIME, draft.mode)
        assertNull(draft.template.signal)
        assertEquals(Posture.LOW, draft.template.posture)
    }

    @Test
    fun `recount follows the rule the user chose`() {
        val clip: List<BodySignals> = FakeMotion.press(0, 9.0)
        val draft = ClipDraft.fromAnalysis(analysis(), clip)
        assertEquals(6, ClipDraft.recount(draft, clip).countedReps)
        val stillKnee = draft.copy(rule = RepRule(SignalId.KNEE_ANGLE, enter = 100.0, exit = 160.0))
        assertEquals(0, ClipDraft.recount(stillKnee, clip).countedReps)
    }

    @Test
    fun `the exercise of a draft is recognised by its own movement`() {
        val draft = ClipDraft.fromClip(FakeMotion.squat(0, 8.0))
        val exercise = ClipDraft.toExercise(draft.copy(name = "  Присед с гирей над головой "))

        assertEquals(0L, exercise.id)
        assertFalse(exercise.builtIn)
        assertEquals("Присед с гирей над головой", exercise.name)
        assertEquals(SignalId.KNEE_ANGLE, exercise.rule!!.signal)

        // The same movement, seen at another moment, fits the stored template.
        val again = MotionAnalyzer.analyse(FakeMotion.squat(5_000, 8.0))!!
        assertTrue(TemplateMatcher.score(again, exercise.template!!) >= 0.95)
    }
}
