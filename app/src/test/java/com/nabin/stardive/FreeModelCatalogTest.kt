package com.nabin.stardive

import com.nabin.stardive.shared.FreeModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeModelCatalogTest {
    private val fixture = """
    {"data":[
      {"id":"google/gemma-4-31b-it:free","name":"Gemma 4 31B (free)",
       "context_length":262144,
       "architecture":{"modality":"text+image->text",
         "input_modalities":["text","image"]},
       "pricing":{"prompt":"0","completion":"0"}},
      {"id":"meta-llama/llama-3.3-70b-instruct:free","name":"Llama 3.3 70B (free)",
       "context_length":131072,
       "architecture":{"modality":"text->text","input_modalities":["text"]},
       "pricing":{"prompt":"0","completion":"0"}},
      {"id":"deepseek/deepseek-v4.1-flash-1214","name":"DeepSeek V4.1 Flash",
       "context_length":1048576,
       "architecture":{"modality":"text->text"},
       "pricing":{"prompt":"0.00000014","completion":"0.00000028"}},
      {"id":"stealth/tinsel-alpha","name":"Tinsel Alpha","context_length":1000000,
       "architecture":{"modality":"text+image->text"},
       "pricing":{"prompt":"0","completion":"0"}},
      {"id":"openai/gpt-5-mini","name":"GPT-5 Mini","context_length":400000,
       "architecture":{"modality":"text+image->text"},
       "pricing":{"prompt":"0.00000025","completion":"0.000002"}}
    ]}
    """.trimIndent()

    @Test fun parsesOnlyFreeVisionFirst() {
        val entries = FreeModelCatalog.parseOpenRouter(fixture)
        assertEquals(3, entries.size)
        // Vision first, then text; paid models excluded even if vision.
        assertTrue(entries[0].vision)
        assertTrue(entries[1].vision)
        assertFalse(entries[2].vision)
        assertEquals("meta-llama/llama-3.3-70b-instruct:free", entries[2].id)
        assertEquals("Google", entries.first { it.id.startsWith("google/") }.providerLabel)
        assertEquals(262144, entries.first { it.id.startsWith("google/") }.contextLength)
    }

    @Test fun filterSearchAndVision() {
        val entries = FreeModelCatalog.parseOpenRouter(fixture)
        assertEquals(1, FreeModelCatalog.filter(entries, "gemma", null).size)
        assertEquals(2, FreeModelCatalog.filter(entries, "", true).size)
        assertEquals(1, FreeModelCatalog.filter(entries, "", false).size)
        assertEquals(0, FreeModelCatalog.filter(entries, "gpt", null).size)
    }

    @Test fun contextLabels() {
        assertEquals("262K context", FreeModelCatalog.contextLabel(262144))
        assertEquals("1M context", FreeModelCatalog.contextLabel(1048576))
        assertEquals("context unknown", FreeModelCatalog.contextLabel(0))
    }
}
