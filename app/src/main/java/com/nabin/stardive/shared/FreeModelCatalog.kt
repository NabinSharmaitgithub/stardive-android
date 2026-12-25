package com.nabin.stardive.shared

import com.nabin.stardive.core.speech.JsonMini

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
     * Parse OpenRouter's public models list, keeping only free models.
     * Uses JsonMini, NOT org.json: AGP unit tests put the android.jar
     * stub org.json first on the classpath, so org.json throws
     * "Stub!" on CI while passing locally with the real jar first
     * (CI run #18). Pure-Kotlin parsing is deterministic everywhere.
     */
    fun parseOpenRouter(json: String): List<FreeModelEntry> {
        val root = JsonMini.parse(json) as? Map<*, *> ?: return emptyList()
        val data = root["data"] as? List<*> ?: return emptyList()
        val out = mutableListOf<FreeModelEntry>()
        for (item in data) {
            val m = item as? Map<*, *> ?: continue
            val id = (m["id"] as? String)?.trim().orEmpty()
            if (id.isBlank()) continue
            val pricing = m["pricing"] as? Map<*, *>
            fun price(key: String): Double? = when (val v = pricing?.get(key)) {
                is Number -> v.toDouble()
                is String -> v.toDoubleOrNull()
                else -> null
            }
            val zeroPriced = price("prompt") == 0.0 && price("completion") == 0.0
            if (!zeroPriced && !id.endsWith(":free")) continue
            val arch = m["architecture"] as? Map<*, *>
            val modality = arch?.get("modality") as? String ?: ""
            val inputs = arch?.get("input_modalities") as? List<*>
            val vision = "image" in modality ||
                (inputs?.any { it == "image" } == true)
            out += FreeModelEntry(
                id = id,
                name = (m["name"] as? String)?.ifBlank { id } ?: id,
                contextLength = (m["context_length"] as? Number)?.toInt() ?: 0,
                vision = vision,
                providerLabel = id.substringBefore('/')
                    .replaceFirstChar { it.uppercase() }
            )
        }
        return out.sortedWith(compareByDescending<FreeModelEntry> { it.vision }
            .thenBy { it.name.lowercase() })
    }

    fun filter(entries: List<FreeModelEntry>, query: String,
               visionOnly: Boolean?): List<FreeModelEntry> {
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
