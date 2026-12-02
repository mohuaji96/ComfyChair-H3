package sh.hnet.comfychair.storage

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.model.LoraTrigger
import sh.hnet.comfychair.model.LoraTriggerRead
import kotlin.coroutines.resume

/**
 * Every LoRA's trigger words, keyed by the LoRA's own path on the server.
 *
 * One entry per file, not per screen: the same LoRA picked on two screens, or in two projects, is the
 * same file with the same words, so reading or retrying it once settles it everywhere.
 */
object LoraTriggerStore {
    private const val PREFS_NAME = "LoraTriggers"
    private const val KEY_ENTRIES = "entries"

    private const val FIELD_WORDS = "words"
    private const val FIELD_SOURCE = "source"
    private const val FIELD_ENABLED = "enabled"
    private const val FIELD_SELECTED_WORDS = "selectedWords"

    private val _triggers = MutableStateFlow<Map<String, LoraTrigger>>(emptyMap())

    /** Current state of every known LoRA, for the screens that show them. */
    val triggers: StateFlow<Map<String, LoraTrigger>> = _triggers.asStateFlow()

    private var loaded = false

    /** Names whose metadata was already read in this session, so a list doesn't re-read as it scrolls. */
    private val attempted = mutableSetOf<String>()

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        _triggers.value = read(prefs(context))
        loaded = true
    }

    /** The entry for [name]; an empty one when the LoRA was never seen. */
    fun of(context: Context, name: String): LoraTrigger {
        ensureLoaded(context)
        return _triggers.value[name] ?: LoraTrigger()
    }

    /** All known entries, sorted so the Settings list has a stable order. */
    fun all(context: Context): Map<String, LoraTrigger> {
        ensureLoaded(context)
        return _triggers.value.toSortedMap()
    }

    fun setEnabled(context: Context, name: String, enabled: Boolean) {
        val current = of(context, name)
        if (current.enabled == enabled) return
        put(context, name, current.copy(enabled = enabled))
    }

    fun toggleWord(context: Context, name: String, word: String) {
        val current = of(context, name)
        put(context, name, current.toggleWord(word))
    }

    /** Words typed in by hand; a hand-written phrase outranks whatever the file records. */
    fun setManualWords(context: Context, name: String, words: List<String>) {
        val cleaned = cleanUp(words)
        val current = of(context, name)
        put(
            context,
            name,
            current.copy(
                words = cleaned,
                source = if (cleaned.isEmpty()) LoraTrigger.Source.NONE else LoraTrigger.Source.MANUAL,
                failure = null
            )
        )
        // Typed-in words are the answer; re-reading the file must not quietly overwrite them
        attempted += name
    }

    /**
     * Forget what the file said and read it again, unless the words were typed in by hand: those are
     * the user's own correction and stay until they clear them.
     */
    fun forgetFetched(context: Context, name: String) {
        val current = of(context, name)
        if (current.source == LoraTrigger.Source.MANUAL) return
        put(context, name, current.copy(words = emptyList(), source = LoraTrigger.Source.NONE, failure = null))
        attempted -= name
    }

    /**
     * Reset manual customisation or saved cache back to default, clearing the MANUAL source
     * and forcing a fresh fetch from the server.
     */
    suspend fun resetToDefault(context: Context, name: String) {
        if (name.isBlank()) return
        ensureLoaded(context)
        attempted -= name
        put(context, name, LoraTrigger(source = LoraTrigger.Source.NONE))
        ensureFetched(context, name, refetch = true)
    }

    fun clearAll(context: Context) {
        _triggers.value = emptyMap()
        attempted.clear()
        prefs(context).edit().remove(KEY_ENTRIES).commit()
    }

    /**
     * Read [name]'s metadata once per session if it is still unknown, so picking a LoRA fills its
     * words in without the user asking. LoRAs that were already read (or have hand-written words)
     * are left alone; [refetch] is what the explicit retry uses.
     */
    suspend fun ensureFetched(context: Context, name: String, refetch: Boolean = false) {
        if (name.isBlank()) return
        ensureLoaded(context)
        val current = of(context, name)
        if (current.source == LoraTrigger.Source.MANUAL) return
        if (!refetch && (current.words.isNotEmpty() || name in attempted)) return
        // A LoRA with nothing recorded is remembered too, so browsing a list doesn't read it again
        attempted += name
        when (val read = readFromServer(name)) {
            is LoraTriggerRead.Found -> {
                val latest = of(context, name)
                if (latest.source == LoraTrigger.Source.MANUAL) return
                put(context, name, latest.copy(words = read.words, source = LoraTrigger.Source.FETCHED, failure = null))
            }
            LoraTriggerRead.Empty -> {
                val latest = of(context, name)
                if (latest.source == LoraTrigger.Source.MANUAL) return
                put(context, name, latest.copy(words = emptyList(), failure = null))
            }
            is LoraTriggerRead.Failed -> put(context, name, of(context, name).copy(failure = read))
        }
    }

    private suspend fun readFromServer(name: String): LoraTriggerRead {
        val client = ConnectionManager.clientOrNull
            ?: return LoraTriggerRead.Failed(LoraTriggerRead.Failed.Reason.OFFLINE)
        return suspendCancellableCoroutine { continuation ->
            client.fetchLoraTrigger(name) { read ->
                if (continuation.isActive) continuation.resume(read)
            }
        }
    }

    private fun put(context: Context, name: String, trigger: LoraTrigger) {
        if (name.isBlank()) return
        ensureLoaded(context)
        _triggers.value = _triggers.value + (name to trigger)
        write(context, _triggers.value)
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun read(prefs: SharedPreferences): Map<String, LoraTrigger> {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            buildMap {
                json.keys().forEach { name ->
                    val entry = json.optJSONObject(name) ?: return@forEach
                    val words = entry.optJSONArray(FIELD_WORDS)?.let { array ->
                        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
                    }.orEmpty()
                    val source = runCatching {
                        LoraTrigger.Source.valueOf(entry.optString(FIELD_SOURCE, LoraTrigger.Source.NONE.name))
                    }.getOrDefault(LoraTrigger.Source.NONE)
                    val selectedWords = entry.optJSONArray(FIELD_SELECTED_WORDS)?.let { array ->
                        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.toSet()
                    }
                    put(
                        name,
                        LoraTrigger(
                            words = words,
                            source = source,
                            // Written entries are the ones the user switched on; unknown means on
                            enabled = entry.optBoolean(FIELD_ENABLED, true),
                            selectedWords = selectedWords
                        )
                    )
                }
            }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun write(context: Context, triggers: Map<String, LoraTrigger>) {
        val json = JSONObject()
        triggers.forEach { (name, trigger) ->
            json.put(name, JSONObject().apply {
                put(FIELD_WORDS, JSONArray(trigger.words))
                put(FIELD_SOURCE, trigger.source.name)
                put(FIELD_ENABLED, trigger.enabled)
                trigger.selectedWords?.let { put(FIELD_SELECTED_WORDS, JSONArray(it.toList())) }
            })
        }
        prefs(context).edit().putString(KEY_ENTRIES, json.toString()).apply()
    }

    /** Splits what was typed (commas or newlines) and drops repeats, keeping the typed order. */
    fun cleanUp(words: List<String>): List<String> {
        val seen = mutableSetOf<String>()
        return words.asSequence()
            .flatMap { it.split(',', ';', '\n').asSequence() }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter { seen.add(it.lowercase()) }
            .toList()
    }
}
