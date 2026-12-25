package com.nabin.stardive.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nabin.stardive.shared.FreeModelCatalog
import com.nabin.stardive.shared.FreeModelEntry
import com.nabin.stardive.shared.FreeModels
import com.nabin.stardive.shared.SettingsStore
import com.nabin.stardive.shared.StardiveSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * Free Models browser (v1.3.4), organised BY PROVIDER: filter chips
 * All / OpenRouter / NVIDIA / Gemini / Local / Demo, grouped sections
 * with counts, OpenRouter sub-grouped by model vendor (id prefix).
 * OpenRouter list is fetched live from the public models API (no key
 * needed) and cached for offline use. Tap a model to select that
 * provider + model.
 */
@Composable
fun FreeModelsView(
    settings: StardiveSettings,
    store: SettingsStore,
    onSettingsChange: (StardiveSettings) -> Unit,
    onDone: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<FreeModelEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var updatedAt by remember { mutableStateOf(0L) }
    var fromCache by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var providerFilter by remember { mutableStateOf("all") }
    var visionFilter by remember { mutableStateOf<Boolean?>(null) }
    var vendorFilter by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        if (loading) return
        loading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
                        .connectTimeout(15, TimeUnit.SECONDS)
                        .readTimeout(30, TimeUnit.SECONDS).build()
                    client.newCall(
                        Request.Builder()
                            .url(FreeModelCatalog.OPENROUTER_MODELS_URL).build()
                    ).execute().use { resp ->
                        if (!resp.isSuccessful) error("HTTP ${resp.code}")
                        resp.body?.string() ?: error("Empty response")
                    }
                }
            }
            loading = false
            result.onSuccess { json ->
                val parsed = runCatching { FreeModelCatalog.parseOpenRouter(json) }
                    .getOrDefault(emptyList())
                if (parsed.isNotEmpty()) {
                    entries = parsed
                    updatedAt = System.currentTimeMillis()
                    fromCache = false
                    error = null
                    cacheFreeModels(context, json, updatedAt)
                } else {
                    error = "OpenRouter returned no free models just now."
                }
            }.onFailure {
                error = "Couldn't load the live list (${it.message ?: "network error"})." +
                    if (entries.isNotEmpty()) " Showing the saved list." else ""
            }
        }
    }

    LaunchedEffect(Unit) {
        val (json, at) = cachedFreeModels(context)
        if (json != null) {
            entries = runCatching { FreeModelCatalog.parseOpenRouter(json) }
                .getOrDefault(emptyList())
            updatedAt = at
            fromCache = entries.isNotEmpty()
        }
        refresh()
    }

    fun select(provider: String, model: String) {
        onSettingsChange(settings.copy(provider = provider, providerModel = model))
        notice = "Selected $model (${providerLabel(provider)})." +
            if (provider == "openrouter" && !store.hasProviderKey("openrouter"))
                " Add your OpenRouter key in Settings → API Keys to use it."
            else if (provider in setOf("nvidia", "gemini") &&
                !store.hasProviderKey(provider))
                " Add your ${providerLabel(provider)} key in Settings → API Keys to use it."
            else ""
    }

    val vendors = entries.map { it.providerLabel }.distinct().sorted()
    val shownOpenRouter = FreeModelCatalog.filter(entries, query, visionFilter)
        .filter { vendorFilter == null || it.providerLabel == vendorFilter }

    Box(
        modifier = Modifier.fillMaxSize()
            .background(Brush.verticalGradient(Glass.backgroundGradient(dark)))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .padding(top = 36.dp, start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDone) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                }
                Text("Free models", fontSize = 24.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f))
                IconButton(onClick = { refresh() }, enabled = !loading) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                }
            }
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    "Every free route, by provider. Tap a model to use it." +
                        if (settings.alwaysFreeModels)
                            " Always use free models is on."
                        else " Tip: turn on Always use free models in Settings" +
                            " → Models to block paid models everywhere.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    label = { Text("Search free models") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                // Provider filter chips
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("all" to "All", "openrouter" to "OpenRouter",
                        "nvidia" to "NVIDIA", "gemini" to "Gemini",
                        "local" to "Local", "demo" to "Demo").forEach { (id, label) ->
                        Chip(label, providerFilter == id, dark) { providerFilter = id }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("All types", visionFilter == null, dark) { visionFilter = null }
                    Chip("Vision", visionFilter == true, dark) { visionFilter = true }
                    Chip("Text", visionFilter == false, dark) { visionFilter = false }
                }
                notice?.let {
                    Text(it, color = Glass.accentBlue,
                        style = MaterialTheme.typography.bodySmall)
                }
                if (loading && entries.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator()
                        Text("Loading free models from OpenRouter…")
                    }
                }
                error?.let {
                    Text(it, color = Glass.dangerRed,
                        style = MaterialTheme.typography.bodySmall)
                }
                if (updatedAt > 0) {
                    Text(
                        "OpenRouter list updated " +
                            DateFormat.getDateTimeInstance(
                                DateFormat.MEDIUM, DateFormat.SHORT)
                                .format(Date(updatedAt)) +
                            if (fromCache) " (saved copy)" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f)
                    )
                }

                // OpenRouter, sub-grouped by vendor
                if (providerFilter in setOf("all", "openrouter")) {
                    SectionHeader("OpenRouter — free", shownOpenRouter.size, dark)
                    LimitNote(FreeModels.limitLabel("openrouter") +
                        " List fetched live — it rotates often.")
                    if (!store.hasProviderKey("openrouter")) {
                        Text("Needs your OpenRouter key (Settings → API Keys). " +
                            "Browsing needs no key.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground
                                .copy(alpha = 0.6f))
                    }
                    if (vendors.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Chip("All vendors", vendorFilter == null, dark) {
                                vendorFilter = null
                            }
                            vendors.forEach { v ->
                                Chip(v, vendorFilter == v, dark) { vendorFilter = v }
                            }
                        }
                    }
                    if (shownOpenRouter.isEmpty() && !loading) {
                        Text("No free OpenRouter models match.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    shownOpenRouter.groupBy { it.providerLabel }
                        .toSortedMap().forEach { (vendor, models) ->
                            Text("$vendor (${models.size})",
                                fontWeight = FontWeight.Medium,
                                style = MaterialTheme.typography.bodyMedium)
                            models.forEach { e ->
                                ModelRow(
                                    title = e.name,
                                    subtitle = "${e.id} · " +
                                        FreeModelCatalog.contextLabel(e.contextLength) +
                                        if (e.vision) " · Vision" else " · Text",
                                    badge = "Free",
                                    selected = settings.provider == "openrouter" &&
                                        settings.providerModel == e.id,
                                    dark = dark
                                ) { select("openrouter", e.id) }
                            }
                        }
                }

                if (providerFilter in setOf("all", "nvidia")) {
                    SectionHeader("NVIDIA — free (rate-limited)",
                        FreeModels.NVIDIA_FREE_VISION.size, dark)
                    LimitNote(FreeModels.limitLabel("nvidia") +
                        " Curated free-endpoint list — NVIDIA's catalog also" +
                        " lists models without a free endpoint. NVIDIA may" +
                        " record prompts/answers to improve its products.")
                    FreeModels.NVIDIA_FREE_VISION.forEach { m ->
                        ModelRow(m, "NVIDIA NIM · Vision · ~40/min",
                            "Free (rate-limited)",
                            settings.provider == "nvidia" &&
                                settings.providerModel == m, dark
                        ) { select("nvidia", m) }
                    }
                }
                if (providerFilter in setOf("all", "gemini")) {
                    SectionHeader("Google Gemini — free tier",
                        FreeModels.GEMINI_FREE.size, dark)
                    LimitNote(FreeModels.limitLabel("gemini") +
                        " Free-tier content may improve Google's products.")
                    FreeModels.GEMINI_FREE.forEach { m ->
                        ModelRow(m,
                            if (m.contains("lite"))
                                "Gemini free tier · Vision · ~500/day"
                            else "Gemini free tier · Vision · free, very limited",
                            "Free",
                            settings.provider == "gemini" &&
                                settings.providerModel == m, dark
                        ) { select("gemini", m) }
                    }
                }
                if (providerFilter in setOf("all", "local")) {
                    SectionHeader("Local — your computer", 3, dark)
                    LimitNote(FreeModels.limitLabel("ollama"))
                    listOf("ollama" to "Ollama (local/LAN)",
                        "lmstudio" to "LM Studio (local/LAN)",
                        "vllm" to "vLLM (local/LAN)").forEach { (id, label) ->
                        ModelRow(label, "Runs on your own computer, no key",
                            "Local", settings.provider == id, dark
                        ) {
                            select(id, com.nabin.stardive.shared.Providers
                                .byId(id).defaultModel)
                        }
                    }
                }
                if (providerFilter in setOf("all", "demo")) {
                    SectionHeader("Demo", 1, dark)
                    ModelRow("Demo (no key, offline)",
                        "Scripted, nothing leaves your phone", "Free",
                        settings.provider == "demo", dark
                    ) { select("demo", "demo") }
                }
                Spacer(Modifier.padding(bottom = 24.dp))
            }
        }
    }
}

private fun providerLabel(id: String): String = when (id) {
    "openrouter" -> "OpenRouter"; "nvidia" -> "NVIDIA"; "gemini" -> "Gemini"
    "demo" -> "Demo"; else -> id.replaceFirstChar { it.uppercase() }
}

@Composable
private fun Chip(label: String, selected: Boolean, dark: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) Color.White else Glass.accentBlue,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) Glass.accentBlue else Glass.card(dark))
            .border(1.dp, Glass.cardBorder(dark), RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    )
}

@Composable
private fun LimitNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f))
}

@Composable
private fun SectionHeader(title: String, count: Int, dark: Boolean) {
    Text("$title ($count)", fontSize = 17.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun ModelRow(
    title: String, subtitle: String, badge: String,
    selected: Boolean, dark: Boolean, onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Glass.card(dark))
            .border(1.dp, Glass.cardBorder(dark), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f))
        }
        Text(badge, color = Glass.accentCyan,
            style = MaterialTheme.typography.labelMedium)
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Filled.Check, contentDescription = "Selected",
                tint = Glass.accentBlue)
        }
    }
}

private fun cacheFreeModels(context: Context, json: String, at: Long) {
    context.getSharedPreferences("stardive_free_models", Context.MODE_PRIVATE)
        .edit().putString("openrouter_json", json).putLong("updated_at", at).apply()
}

private fun cachedFreeModels(context: Context): Pair<String?, Long> {
    val prefs = context.getSharedPreferences("stardive_free_models", Context.MODE_PRIVATE)
    return prefs.getString("openrouter_json", null) to prefs.getLong("updated_at", 0L)
}
