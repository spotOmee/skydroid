package com.skydroid.app.catalog

import android.content.Context
import com.skydroid.actionmodels.ActionPreset
import com.skydroid.actionmodels.ChatCompletionsActionModel
import com.skydroid.actionmodels.ModelPresets
import com.skydroid.actionmodels.OpenRouterRouting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
data class CatalogModel(
    val id: String,
    val name: String,
    val provider: String,
    val inputPrice: String,
    val outputPrice: String,
    val efforts: List<String> = emptyList(),
    val defaultEffort: String? = null,
) {
    fun matches(query: String): Boolean {
        val hay = "$provider $name $id".lowercase()
        return query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.all { hay.contains(it.lowercase()) }
    }
}

data class ProviderEndpoint(
    val id: String,
    val name: String,
    val tier: String,
    val rates: String,
)

class ActionCatalog(context: Context) {
    private val prefs = context.getSharedPreferences("skydroid_catalog", Context.MODE_PRIVATE)
    private val cacheFile = File(context.filesDir, "openrouter_catalog.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val _models = MutableStateFlow<List<CatalogModel>>(loadCache())
    val models: StateFlow<List<CatalogModel>> = _models

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed

    private val _favorites = MutableStateFlow(loadFavorites())
    val favorites: StateFlow<List<String>> = _favorites

    private val _routing = MutableStateFlow(OpenRouterRouting.fromWire(prefs.getString("routing", null)))
    val routing: StateFlow<OpenRouterRouting> = _routing

    fun model(id: String): CatalogModel = _models.value.firstOrNull { it.id == id } ?: buildModel(id, null, null, null, null)

    fun setRouting(value: OpenRouterRouting) {
        _routing.value = value
        prefs.edit().putString("routing", value.wireName).apply()
    }

    fun effort(choiceKey: String, primaryId: String): String? {
        val saved = prefs.getString("effort_$choiceKey", null) ?: return null
        return saved.takeIf { model(primaryId).efforts.contains(it) }
    }

    fun setEffort(choiceKey: String, value: String?) {
        prefs.edit().apply {
            if (value == null) remove("effort_$choiceKey") else putString("effort_$choiceKey", value)
        }.apply()
    }

    fun providerTag(choiceKey: String): String? = prefs.getString("provider_$choiceKey", null)

    fun setProviderTag(choiceKey: String, tag: String?) {
        prefs.edit().apply {
            if (tag == null) remove("provider_$choiceKey") else putString("provider_$choiceKey", tag)
        }.apply()
    }

    fun toggleFavorite(id: String) {
        val cur = _favorites.value.toMutableList()
        if (id in cur) cur.remove(id) else cur.add(0, id)
        _favorites.value = cur
        prefs.edit().putStringSet("favorites", cur.toSet()).apply()
    }

    fun buildOpenRouterModels(
        choiceKey: String,
        primaryId: String,
        automatic: Boolean,
        apiKey: String,
    ): Pair<ChatCompletionsActionModel, ChatCompletionsActionModel?> {
        val primary = ModelPresets.openRouterModel(
            id = primaryId,
            apiKey = apiKey,
            routing = _routing.value,
            effort = effort(choiceKey, primaryId),
            providerTag = providerTag(choiceKey),
        )
        val fallback = if (automatic) {
            ModelPresets.openRouterModel(
                id = ActionPreset.TERRA.id,
                apiKey = apiKey,
                routing = _routing.value,
            )
        } else {
            null
        }
        return primary to fallback
    }

    suspend fun refresh() {
        if (_loading.value) return
        _loading.value = true
        _failed.value = false
        try {
            val fresh = withContext(Dispatchers.IO) { fetchModels() }
            if (fresh.isNotEmpty()) {
                _models.value = fresh
                withContext(Dispatchers.IO) {
                    cacheFile.writeText(json.encodeToString(fresh))
                }
            } else {
                _failed.value = true
            }
        } catch (_: Throwable) {
            _failed.value = true
        } finally {
            _loading.value = false
        }
    }

    suspend fun fetchEndpoints(modelId: String): List<ProviderEndpoint> = withContext(Dispatchers.IO) {
        try {
            val parts = modelId.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8") }
            val req = Request.Builder().url("https://openrouter.ai/api/v1/models/$parts/endpoints").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val rows = obj["data"]?.jsonObject?.get("endpoints")?.jsonArray ?: return@withContext emptyList()
                val seen = mutableSetOf<String>()
                rows.mapNotNull { el ->
                    val row = el as? JsonObject ?: return@mapNotNull null
                    val tag = row["tag"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() && seen.add(it) }
                        ?: return@mapNotNull null
                    val name = row["provider_name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val prices = row["pricing"] as? JsonObject
                    val inP = formatPrice(prices?.get("prompt")?.jsonPrimitive?.contentOrNull)
                    val outP = formatPrice(prices?.get("completion")?.jsonPrimitive?.contentOrNull)
                    val tier = row["service_tier"]?.jsonPrimitive?.contentOrNull ?: "default"
                    ProviderEndpoint(tag, name, tier, "$inP in / $outP out")
                }.sortedBy { it.id }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun fetchModels(): List<CatalogModel> {
        val req = Request.Builder()
            .url("https://openrouter.ai/api/v1/models")
            .header("Cache-Control", "no-cache")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            val rows = obj["data"]?.jsonArray ?: return emptyList()
            val seen = mutableSetOf<String>()
            return rows.mapNotNull { el ->
                val row = el as? JsonObject ?: return@mapNotNull null
                val id = row["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                if (!id.contains("/") || id.endsWith(":batch")) return@mapNotNull null
                val arch = row["architecture"] as? JsonObject ?: return@mapNotNull null
                val inputs = (arch["input_modalities"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: return@mapNotNull null
                val outputs = (arch["output_modalities"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: return@mapNotNull null
                if ("image" !in inputs || "text" !in inputs || "text" !in outputs) return@mapNotNull null
                if (!seen.add(id)) return@mapNotNull null
                val prices = row["pricing"] as? JsonObject
                buildModel(
                    id = id,
                    label = row["name"]?.jsonPrimitive?.contentOrNull,
                    prompt = prices?.get("prompt")?.jsonPrimitive?.contentOrNull,
                    completion = prices?.get("completion")?.jsonPrimitive?.contentOrNull,
                    reasoning = row["reasoning"] as? JsonObject,
                )
            }
        }
    }

    private fun buildModel(
        id: String,
        label: String?,
        prompt: String?,
        completion: String?,
        reasoning: JsonObject?,
    ): CatalogModel {
        val parts = label?.split(": ") ?: emptyList()
        val author = id.substringBefore("/")
        val provider = if (parts.size > 1) parts[0] else author.replaceFirstChar { it.uppercase(Locale.US) }
        val title = if (parts.size > 1) parts.drop(1).joinToString(": ") else label
        val name = ActionPreset.fromId(id)?.title ?: title ?: id.substringAfter("/")
        val levels = listOf("none", "minimal", "low", "medium", "high", "xhigh", "max")
        val supportedEl = reasoning?.get("supported_efforts")
        val listed = when (supportedEl) {
            is JsonNull -> levels
            is JsonArray -> supportedEl.mapNotNull { it.jsonPrimitive.contentOrNull }
            else -> emptyList()
        }
        val mandatory = reasoning?.get("mandatory")?.jsonPrimitive?.booleanOrNull == true
        val efforts = levels.filter { it in listed && (it != "none" || !mandatory) }
        return CatalogModel(
            id = id,
            name = name,
            provider = provider,
            inputPrice = formatPrice(prompt),
            outputPrice = formatPrice(completion),
            efforts = efforts,
            defaultEffort = reasoning?.get("default_effort")?.jsonPrimitive?.contentOrNull,
        )
    }

    private fun formatPrice(raw: String?): String {
        val price = raw?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return "—"
        if (price < 0) return "Varies"
        val million = price * 1_000_000.0
        if (million > 0 && million < 0.0001) return "<$0.0001"
        return "$" + String.format(Locale.US, "%.4f", million).trimEnd('0').trimEnd('.')
    }

    private fun loadCache(): List<CatalogModel> = try {
        if (cacheFile.isFile) json.decodeFromString(cacheFile.readText()) else emptyList()
    } catch (_: Throwable) {
        emptyList()
    }

    private fun loadFavorites(): List<String> = prefs.getStringSet("favorites", emptySet()).orEmpty().toList()
}
