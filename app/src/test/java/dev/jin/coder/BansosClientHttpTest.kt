package dev.jin.coder

import dev.jin.coder.ai.AiStreamEvent
import dev.jin.coder.ai.BansosClient
import dev.jin.coder.ai.ChatTurnMessage
import dev.jin.coder.ai.ProviderCatalog
import dev.jin.coder.data.AgentMode
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class BansosClientHttpTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun buildClient(): BansosClient = BansosClient(
        httpClient = OkHttpClient(),
        opencodeChatUrl = server.url("/opencode/chat/completions").toString(),
        opencodeResponsesUrl = server.url("/opencode/responses").toString(),
        kiloChatUrl = server.url("/kilo/chat/completions").toString()
    )

    @Test
    fun streamChatParsesSplitTextAndToolCallDeltas() = runBlocking {
        val sse = buildString {
            append("data: {\"choices\":[{\"delta\":{\"content\":\"Hola \"}}]}\n\n")
            append("data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_abc\",\"function\":{\"name\":\"sh\",\"arguments\":\"{\\\"cmd\\\":\\\"echo\"}}]}}]}\n\n")
            append("data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"name\":\"ell\",\"arguments\":\" hi\\\"}\"}}]}}]}\n\n")
            append("data: {\"choices\":[{\"delta\":{\"content\":\"mundo\"}}]}\n\n")
            append("data: [DONE]\n\n")
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )

        val events = buildClient().streamChat(
            provider = ProviderCatalog.findProvider("bansos"),
            modelId = "deepseek-v4.1-flash-free",
            mode = AgentMode.BUILD,
            messages = listOf(ChatTurnMessage("user", "say hi")),
            allowTools = true
        ).toList()

        val completed = events.filterIsInstance<AiStreamEvent.Completed>().single()
        assertEquals("Hola mundo", completed.fullText)
        assertEquals(1, completed.toolCalls.size)
        assertEquals("call_abc", completed.toolCalls.first().id)
        assertEquals("bash", completed.toolCalls.first().name)
        assertEquals("""{"cmd":"echo hi"}""", completed.toolCalls.first().argumentsJson)

        val req = server.takeRequest()
        assertEquals("/opencode/chat/completions", req.path)
        assertEquals("Bearer public", req.getHeader("Authorization"))
        assertEquals("opencode", req.getHeader("x-opencode-client"))
    }

    @Test
    fun kiloVisionFallbackRetriesWithVisionCapableModelAfterHttp404() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(404)
                .setBody("""{"error":{"message":"No endpoints found that support image input. Filter by Image Support"}}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"Veo un botón azul.\"}}]}\n\ndata: [DONE]\n\n")
        )

        val events = buildClient().streamChat(
            provider = ProviderCatalog.findProvider("bansos"),
            modelId = "kilo-auto/free",
            mode = AgentMode.BUILD,
            messages = listOf(ChatTurnMessage("user", "describe", imageBase64List = listOf("Zm9v"))),
            allowTools = false
        ).toList()

        val completed = events.filterIsInstance<AiStreamEvent.Completed>().single()
        assertTrue(completed.fullText.contains("Veo un botón azul."))

        val firstReq = JSONObject(server.takeRequest().body.readUtf8())
        val secondReq = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("kilo-auto/free", firstReq.getString("model"))
        assertEquals("nvidia/nemotron-3.5-super-vl:free", secondReq.getString("model"))
    }

    @Test
    fun responsesOnlyModelUsesResponsesEndpointAndFallsBackToKiloOnHttp500() = runBlocking {
        val sseResp = buildString {
            append("data: {\"type\":\"response.reasoning_summary_text.delta\",\"delta\":\"Pensando...\"}\n\n")
            append("data: {\"type\":\"response.output_text.delta\",\"delta\":\"Respuesta nativa\"}\n\n")
            append("data: {\"type\":\"response.output_item.added\",\"item\":{\"type\":\"function_call\",\"id\":\"item_9\",\"call_id\":\"fc_1\",\"name\":\"read\",\"arguments\":\"{\\\"path\\\":\"}}\n\n")
            append("data: {\"type\":\"response.function_call_arguments.delta\",\"item_id\":\"item_9\",\"delta\":\"\\\"a.txt\\\"}\"}\n\n")
            append("data: {\"type\":\"response.completed\",\"response\":{\"usage\":{\"input_tokens\":12,\"output_tokens\":8}}}\n\n")
            append("data: [DONE]\n\n")
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sseResp)
        )

        val okEvents = buildClient().streamChat(
            provider = ProviderCatalog.findProvider("bansos"),
            modelId = "subq-savant-1.4-free",
            mode = AgentMode.BUILD,
            messages = listOf(ChatTurnMessage("user", "hola")),
            allowTools = false
        ).toList()
        val okDone = okEvents.filterIsInstance<AiStreamEvent.Completed>().single()
        assertEquals("Respuesta nativa", okDone.fullText)
        assertEquals("Pensando...", okDone.reasoningSummary)
        assertEquals(20, okDone.reportedTokens)
        assertEquals(1, okDone.toolCalls.size)
        assertEquals("read_file", okDone.toolCalls.first().name)
        assertEquals("/opencode/responses", server.takeRequest().path)

        // Now simulate /responses 429 FreeUsageLimitError -> honest HTTP 429 notice + KiloCode fallback
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("retry-after", "3600")
                .setBody("""{"error":{"type":"FreeUsageLimitError","message":"Free usage limit reached"}}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"Fallback OK\"}}]}\n\ndata: [DONE]\n\n")
        )
        val fbEvents = buildClient().streamChat(
            provider = ProviderCatalog.findProvider("bansos"),
            modelId = "muse-ember-1.1-free",
            mode = AgentMode.BUILD,
            messages = listOf(ChatTurnMessage("user", "hola")),
            allowTools = false
        ).toList()
        val fbDone = fbEvents.filterIsInstance<AiStreamEvent.Completed>().single()
        assertTrue(fbDone.fullText.contains("Fallback OK"))
        assertTrue(fbEvents.filterIsInstance<AiStreamEvent.TextDelta>().any { it.delta.contains("HTTP 429") })
        assertEquals("/opencode/responses", server.takeRequest().path)
        assertEquals("/kilo/chat/completions", server.takeRequest().path)
    }
}
