package com.nabin.stardive.shared

import org.json.JSONObject

/** One free model in the Free Models browser (v1.3.4). */
data class FreeModelEntry(
    val id: String,
    val name: String,
    val contextLength: Int,
    val vision: Boolean,
    val providerLabel: String
)

object FreeModelCatalog {
    const val OPENROUTER_MODELS_URL = "https://openrouter.ai/api/v1/models"

    /**
     * Parse OpenRouter's public models list, keeping only free models:
     * pricing prompt+completion both zero, or an id ending in :free.
     * Vision = architecture modality / input_modalities includes image.
     * Sorted vision first, then by name.
     */
    fun parseOpenRouter(json: String): List<FreeModelEntry> {
        val data = JSONObject(json).optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<FreeModelEntry>()
        for (i in 0 until data.length()) {
            val m = data.optJSONObject(i) ?: continue
            val id = m.optString("id").trim()
            if (id.isBlank()) continue
            val pricing = m.optJSONObject("pricing")
            fun price(key: String): Double? =
                pricing?.optString(key)?.toDoubleOrNull()
            val zeroPriced = price("prompt") == 0.0 && price("completion") == 0.0
            if (!zeroPriced && !id.endsWith(":free")) continue
            val arch = m.optJSONObject("architecture")
            val modality = arch?.optString("modality").orEmpty()
            val inputs = arch?.optJSONArray("input_modalities")
            val vision = "image" in modality || (inputs != null &&
                (0 until inputs.length()).any { inputs.optString(it) == "image" })
            out += FreeModelEntry(
                id = id,
                name = m.optString("name").ifBlank { id },
                contextLength = m.optInt("context_length", 0),
                vision = vision,
                providerLabel = id.substringBefore('/').replaceFirstChar { it.uppercase() }
            )
        }
        return out.sortedWith(compareByDescending<FreeModelEntry> { it.vision }
            .thenBy { it.name.lowercase() })
    }

    fun filter(entries: List<FreeModelEntry>, query: String,
               visionOnly: Boolean?, ): List<FreeModelEntry> {
        val q = query.trim().lowercase()
        return entries.filter { e ->
            (visionOnly == null || e.vision == visionOnly) &&
                (q.isBlank() || q in e.name.lowercase() || q in e.id.lowercase() ||
                    q in e.providerLabel.lowercase())
        }
    }

    fun contextLabel(tokens: Int): String = when {
        tokens <= 0 -> "context unknown"
        tokens >= 1_000_000 -> "${tokens / 1_000_000}M context"
        tokens >= 1_000 -> "${tokens / 1_000}K context"
        else -> "$tokens context"
    }
}
