package com.yamitzky.whiplash.android

import com.yamitzky.whiplash.shared.llm.LlmImage
import com.yamitzky.whiplash.shared.llm.LlmRequest
import com.yamitzky.whiplash.shared.model.BackendProvider
import com.yamitzky.whiplash.shared.model.ModelConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GeminiNanoPromptTest {
    private fun request(instructions: String, prompt: String, images: List<LlmImage> = emptyList()) = LlmRequest(
        model = ModelConfig(name = "Gemini Nano", provider = BackendProvider.FoundationModels, modelIdentifier = ""),
        endpoint = "",
        apiKey = null,
        instructions = instructions,
        prompt = prompt,
        images = images,
    )

    private val image = LlmImage(byteArrayOf(1, 2, 3), "image/jpeg")

    @Test
    fun `ロールの指示と貼り付けた本文を ## で区切って 1 つの本文にする`() {
        assertEquals(
            "与えられたテキストを要約してください。\n\n##\n\n第一段落です。\n最後の行",
            GeminiNanoProvider.promptText(request("与えられたテキストを要約してください。", "第一段落です。\n最後の行")),
        )
    }

    @Test
    fun `指示の無いロールでは本文だけを送る`() {
        assertEquals("本文", GeminiNanoProvider.promptText(request("", "本文")))
    }

    @Test
    fun `画像だけのときは指示だけを本文にする`() {
        assertEquals("書き起こしてください。", GeminiNanoProvider.promptText(request("書き起こしてください。", "", listOf(image))))
    }

    @Test
    fun `画像だけで指示も無いときは本文を送らない`() {
        assertNull(GeminiNanoProvider.promptText(request("", "", listOf(image))))
    }

    @Test
    fun `画像も本文も無いときは空の本文を送る`() {
        assertEquals("", GeminiNanoProvider.promptText(request("", "")))
    }
}
