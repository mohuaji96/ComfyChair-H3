package sh.hnet.comfychair.storage

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import sh.hnet.comfychair.model.ApiProvider
import sh.hnet.comfychair.util.DebugLogger

/**
 * Persistence for prompt-optimiser providers.
 *
 * Non-secret fields go into plain SharedPreferences JSON; the API key goes through
 * [CredentialStorage] (EncryptedSharedPreferences) so it never lands in the file that
 * export/backup copies around.
 */
object ApiProviderStore {

    private const val TAG = "ApiProviderStore"
    private const val PREFS = "PromptProviders"
    private const val KEY_LIST = "providers"
    private const val KEY_CURRENT = "current"
    // Address each provider's key was entered for. Not secret, so it stays in the plain file.
    private const val KEY_BINDING_PREFIX = "key_endpoint_"

    const val ASSET_TEMPLATE = "prompt_expert.md"
    const val ASSET_TEMPLATE_LITE = "prompt_expert_lite.md"

    private var cachedTemplate: String? = null
    private var cachedAsset: String? = null
    private var credentials: CredentialStorage? = null

    private fun creds(context: Context): CredentialStorage {
        val app = context.applicationContext
        return credentials ?: CredentialStorage(app).also { credentials = it }
    }

    /** The bundled system prompt. Falls back to a short stub if the asset is missing. */
    fun builtinTemplate(context: Context, source: String = ApiProvider.TEMPLATE_FULL): String {
        val asset = if (source == ApiProvider.TEMPLATE_LITE) ASSET_TEMPLATE_LITE else ASSET_TEMPLATE
        cachedTemplate?.let { if (cachedAsset == asset) return it }
        val text = try {
            context.assets.open(asset).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            DebugLogger.e(TAG, "Bundled prompt template missing: ${e.message}")
            ""
        }
        cachedTemplate = text
        cachedAsset = asset
        return text
    }

    fun builtinLineCount(context: Context, source: String = ApiProvider.TEMPLATE_FULL): Int =
        builtinTemplate(context, source).lineSequence().count()

    fun load(context: Context): List<ApiProvider> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LIST, null)
            ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    // The fallback must be the template this provider actually uses, or a lite
                    // or custom entry would come back as the full 491-line prompt.
                    val source = obj.optString("templateSource").ifEmpty {
                        ApiProvider.TEMPLATE_FULL
                    }
                    val fallback = builtinTemplate(context, source)
                    val provider = ApiProvider.fromJson(obj, fallback)
                    if (provider.id.isNotEmpty()) add(provider)
                }
            }
        } catch (e: Exception) {
            DebugLogger.w(TAG, "Failed to read providers: ${e.message}")
            emptyList()
        }
    }

    fun save(context: Context, providers: List<ApiProvider>) {
        // An untouched template stays out of the prefs blob: it is 41 KB, and the editor
        // autosaves on every keystroke pause, so re-serialising it per provider would turn
        // each save into hundreds of kilobytes of SharedPreferences churn.
        val array = JSONArray()
        providers.forEach { provider ->
            val json = provider.toJson()
            val source = provider.templateSource
            if (source != ApiProvider.TEMPLATE_CUSTOM &&
                provider.systemPrompt == builtinTemplate(context, source)
            ) {
                json.put("systemPrompt", "")
            }
            array.put(json)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LIST, array.toString())
            .apply()
    }

    fun currentId(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CURRENT, null)

    fun setCurrentId(context: Context, id: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (id == null) remove(KEY_CURRENT) else putString(KEY_CURRENT, id)
            apply()
        }
    }

    /**
     * The key a provider may use, or null when it has none or it belongs to another address.
     *
     * A key is saved together with the address it was entered for ([setApiKey]); a provider whose
     * address has since changed - by an edit or by a restored backup that kept the same provider
     * id - keeps the stored key but does not send it. The key stays in the encrypted store, so
     * pointing the provider back at its old address works again.
     */
    fun apiKey(context: Context, provider: ApiProvider): String? {
        val key = creds(context).getApiKey(provider.id)?.takeIf { it.isNotBlank() } ?: return null
        val endpoint = endpointOf(provider)
        val bound = binding(context, provider.id)
        if (bound == null) {
            // Saved before keys were bound to an address: it was entered for this provider as it
            // stands now. Record that, so the next address change stops it from travelling.
            if (endpoint.isNotEmpty()) bind(context, provider.id, endpoint)
            return key
        }
        if (bound != endpoint) {
            DebugLogger.w(TAG, "Key of ${provider.id} belongs to another address; not used")
            return null
        }
        return key
    }

    fun setApiKey(context: Context, providerId: String, key: String) {
        creds(context).setApiKey(providerId, key.trim())
        val provider = load(context).firstOrNull { it.id == providerId }
        if (provider != null) {
            val endpoint = endpointOf(provider)
            if (endpoint.isNotEmpty()) bind(context, providerId, endpoint)
        }
    }

    fun removeApiKey(context: Context, providerId: String) {
        creds(context).clearApiKey(providerId)
        prefs(context).edit().remove(KEY_BINDING_PREFIX + providerId).apply()
    }

    /** Whether [provider] has a key it may actually use; a key bound to an old address counts as none. */
    fun hasApiKey(context: Context, provider: ApiProvider): Boolean = apiKey(context, provider) != null

    /** Endpoint two providers must share for a key to be interchangeable: scheme, host, port and path. */
    fun endpointOf(provider: ApiProvider): String = endpointKey(provider.baseUrl, provider.apiPath)

    /**
     * [baseUrl] reduced to what identifies a service: scheme, host, port, path without a trailing
     * slash. A bare host means https, as everywhere else a provider URL is read. The port is the
     * one in effect, so `https://api.example.com` and `https://api.example.com:443` are the same.
     */
    fun endpointKey(baseUrl: String, apiPath: String = ""): String {
        var raw = baseUrl.trim()
        if (raw.isEmpty()) return ""
        if (!raw.startsWith("http://", true) && !raw.startsWith("https://", true)) raw = "https://$raw"
        val url = raw.toHttpUrlOrNull() ?: return raw.lowercase()
        val path = url.encodedPath.trimEnd('/')
        val custom = apiPath.trim().trimStart('/')
        return buildString {
            append(url.scheme.lowercase())
            append("://")
            append(url.host.lowercase())
            append(':')
            append(url.port)
            append(path)
            if (custom.isNotEmpty()) {
                if (path.isNotEmpty() || !custom.startsWith("/")) append('/')
                append(custom)
            }
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun binding(context: Context, providerId: String): String? =
        prefs(context).getString(KEY_BINDING_PREFIX + providerId, null)

    private fun bind(context: Context, providerId: String, endpoint: String) {
        prefs(context).edit().putString(KEY_BINDING_PREFIX + providerId, endpoint).apply()
    }

    /**
     * Returns the stored providers, creating a first one seeded with the bundled template
     * when the list is still empty.
     */
    fun loadOrSeed(context: Context): List<ApiProvider> {
        val existing = load(context)
        if (existing.isNotEmpty()) return existing
        val seeded = listOf(
            ApiProvider.create(
                id = newId(),
                name = "",
                systemPrompt = builtinTemplate(context)
            )
        )
        save(context, seeded)
        setCurrentId(context, seeded.first().id)
        return seeded
    }

    /** Exports the JSON without keys, for the About screen / debugging if ever needed. */
    fun snapshotJson(context: Context): String =
        JSONObject().put("providers", JSONArray().also { arr ->
            load(context).forEach { arr.put(it.toJson()) }
        }).toString()

    fun newId(): String = "p" + System.currentTimeMillis().toString(36) +
        Integer.toHexString((0..0xFFFF).random())
}
