package com.yamitzky.whiplash.shared

import com.yamitzky.whiplash.shared.llm.LlmException
import com.yamitzky.whiplash.shared.llm.LlmProvider
import com.yamitzky.whiplash.shared.llm.LlmService
import com.yamitzky.whiplash.shared.llm.anthropic.AnthropicMessagesProvider
import com.yamitzky.whiplash.shared.llm.gemini.GeminiProvider
import com.yamitzky.whiplash.shared.llm.openai.OpenAiChatCompletionsProvider
import com.yamitzky.whiplash.shared.model.BackendProvider
import com.yamitzky.whiplash.shared.model.ModelConfig
import com.yamitzky.whiplash.shared.model.ResponsePattern
import com.yamitzky.whiplash.shared.model.Role
import com.yamitzky.whiplash.shared.store.InMemoryKeyValueStore
import com.yamitzky.whiplash.shared.store.InMemorySecretStore
import com.yamitzky.whiplash.shared.store.SettingsStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.content.TextContent
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Android の入力画面が渡す本文 (貼り付け、文字選択メニュー、共有) が、LlmService を通って
 * HTTP の送信内容のどこに入るかを、プロバイダーごとに確かめる。
 * サーバーは 500 を返す。送った内容だけを見たいので、応答の読み取りは各プロバイダーのテストに任せる。
 */
class LlmServiceRequestBodyTest {
    /** 貼り付けで入りうる、改行と引用符と絵文字を含む本文。 */
    private val pasted = "第一段落です。\n\n\"引用\" と 'quote' と 🍣\n最後の行"
    private val systemPrompt = "与えられたテキストの内容を簡潔に要約してください。"

    private fun sendAndCapture(provider: BackendProvider, make: (HttpClient) -> LlmProvider, additionalInstructions: String? = null): JsonObject {
        val sent = mutableListOf<String>()
        val client = HttpClient(MockEngine { data ->
            sent += (data.body as TextContent).text
            respond("""{"error":{"message":"stub"}}""", HttpStatusCode.InternalServerError, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        val model = ModelConfig(name = "m", provider = provider, modelIdentifier = "model-x")
        val settings = SettingsStore(InMemoryKeyValueStore(), InMemorySecretStore())
        settings.addModel(model)
        settings.setApiKey("key", provider)
        val role = Role(name = "要約", icon = "📝", systemPrompt = systemPrompt, responsePatterns = listOf(ResponsePattern.RichMessage), modelId = model.id)
        val service = LlmService(settings, providerFor = { if (it == provider) make(client) else null })

        runTest {
            assertFailsWith<LlmException> {
                service.generateStreamingResponse(pasted, role, additionalInstructions) {}
            }
        }
        return Json.parseToJsonElement(sent.single()).jsonObject
    }

    private val JsonObject.userText: String
        get() = this["messages"]!!.jsonArray.last().jsonObject["content"]!!.jsonPrimitive.content

    @Test
    fun OpenAI互換は本文をuserのcontentに入れる() {
        for (provider in listOf(BackendProvider.Ollama, BackendProvider.LmStudio, BackendProvider.OpenAI, BackendProvider.OpenResponses)) {
            val body = sendAndCapture(provider, ::OpenAiChatCompletionsProvider)
            val messages = body["messages"]!!.jsonArray.map { it.jsonObject }
            assertEquals(listOf("system", "user"), messages.map { it["role"]!!.jsonPrimitive.content }, "$provider")
            assertEquals(systemPrompt, messages[0]["content"]!!.jsonPrimitive.content, "$provider")
            assertEquals(pasted, body.userText, "$provider")
        }
    }

    @Test
    fun Anthropicは本文をuserのcontentに入れる() {
        val body = sendAndCapture(BackendProvider.Anthropic, ::AnthropicMessagesProvider)
        assertEquals(systemPrompt, body["system"]!!.jsonPrimitive.content)
        assertEquals(pasted, body.userText)
    }

    @Test
    fun Geminiは本文をuserのpartsに入れる() {
        val body = sendAndCapture(BackendProvider.Gemini, ::GeminiProvider)
        val content = body["contents"]!!.jsonArray.single().jsonObject
        assertEquals("user", content["role"]!!.jsonPrimitive.content)
        assertEquals(pasted, content["parts"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content)
        val system = body["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content
        assertEquals(systemPrompt, system)
    }

    @Test
    fun 入力欄の追加の指示は本文の後ろに足す() {
        val body = sendAndCapture(BackendProvider.Anthropic, ::AnthropicMessagesProvider, additionalInstructions = "3行で")
        assertEquals("$pasted\n\n---\n追加指示: 3行で", body.userText)
    }
}
