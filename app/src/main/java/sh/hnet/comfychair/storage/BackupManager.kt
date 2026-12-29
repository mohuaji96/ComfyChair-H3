package sh.hnet.comfychair.storage

import android.content.Context
import android.content.pm.PackageManager
import android.util.Base64
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject
import sh.hnet.comfychair.R
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstTaskSnapshot
import sh.hnet.comfychair.burst.storage.BurstProjectJson
import sh.hnet.comfychair.burst.storage.BurstSeriesJson
import sh.hnet.comfychair.model.Server
import sh.hnet.comfychair.util.DebugLogger
import sh.hnet.comfychair.util.GalleryColumns
import sh.hnet.comfychair.util.Obfuscator
import sh.hnet.comfychair.util.UuidUtils

/**
 * Result of a restore operation.
 */
sealed class RestoreResult {
    /**
     * @param skippedWorkflows Names of the backup's workflows that weren't restored (invalid, or already there)
     * @param skippedPrompts Names of the backup's prompts that weren't restored
     */
    data class Success(
        val serversChanged: Boolean,
        val skippedWorkflows: List<String> = emptyList(),
        val skippedPrompts: List<String> = emptyList(),
        /** 连拍项目里有素材没跟着备份过来：这几张图恢复后要重新加。 */
        val skippedBurstAssets: List<String> = emptyList(),
        /** 读不动、或指向备份外面文件的项目，整份没有恢复。 */
        val skippedBurstProjects: List<String> = emptyList()
    ) : RestoreResult() {
        /** 有东西没恢复：成功提示就不该出现，改由 [BackupRestore] 说明少了什么。 */
        val partial: Boolean
            get() = skippedWorkflows.isNotEmpty() || skippedPrompts.isNotEmpty() ||
                skippedBurstAssets.isNotEmpty() || skippedBurstProjects.isNotEmpty()
    }

    /** The file was refused before anything was written. */
    data class Failure(val errorMessageResId: Int) : RestoreResult()

    /** Restoring stopped on an unexpected error, possibly after some data was written; [details] only for the user. */
    data class Crashed(val details: String?) : RestoreResult()
}

/** What a backup file is, checked without writing anything. */
sealed class BackupCheck {
    data class Valid(val servers: Int, val workflows: Int, val prompts: Int) : BackupCheck()
    /** Not JSON at all. */
    data object Unreadable : BackupCheck()
    /** JSON, but not a ComfyChair backup. */
    data object NotBackup : BackupCheck()
    data object UnsupportedVersion : BackupCheck()
    data object NoServers : BackupCheck()
    /** 文件超过导入上限，没有读进来。 */
    data object TooLarge : BackupCheck()
}

/**
 * Manages backup and restore operations for app configuration.
 *
 * Backup v4 format (hierarchical, server-first):
 * - servers: Array of server objects with id, name, hostname, port
 * - selectedServerId: Currently selected server ID
 * - appSettings: App-wide settings
 * - screenPreferences: { serverId: { textToImage: {...}, imageToImage: {...}, ... } }
 * - workflowValues: { serverId: { workflowId: {...}, ... } }
 * - userWorkflows: Array of user-uploaded workflows
 */
class BackupManager(private val context: Context) {

    companion object {
        private const val TAG = "BackupManager"
        const val BACKUP_VERSION = 5
        private const val USER_WORKFLOWS_DIR = "user_workflows"
        // 连拍素材是用户选的图，不是配置。带进备份是为了恢复后还能重新提交，
        // 但一份备份不该被图撑成几百兆，所以整体给一个上限。
        private const val BURST_ASSET_BUDGET_BYTES = 32L * 1024 * 1024
        // 导入一侧的对称上限：正常的备份装不下更多，多出来的只可能是被人改过的文件。
        private const val MAX_BURST_ASSETS = 2_000
        private const val MAX_BURST_ASSET_ENCODED_CHARS = BURST_ASSET_BUDGET_BYTES * 4 / 3 + 16
        private val WORKFLOW_FILENAME = Regex("""^[A-Za-z0-9._ -]+\.json$""")

        // SharedPreferences names
        private const val PREFS_APP_SETTINGS = "AppSettings"
        private const val PREFS_TEXT_TO_IMAGE = "TextToImageFragmentPrefs"
        private const val PREFS_IMAGE_TO_IMAGE = "ImageToImageFragmentPrefs"
        private const val PREFS_TEXT_TO_VIDEO = "TextToVideoFragmentPrefs"
        private const val PREFS_IMAGE_TO_VIDEO = "ImageToVideoFragmentPrefs"
        private const val PREFS_VIDEO_TO_VIDEO = "VideoToVideoFragmentPrefs"
        private const val PREFS_WORKFLOW_VALUES = "WorkflowValuesPrefs"
        private const val PREFS_USER_WORKFLOWS = "UserWorkflowsPrefs"
        private const val PREFS_PROMPT_PRESETS = "PromptPresetPrefs"
    }

    private val validator = BackupValidator()
    private val serverStorage = ServerStorage(context)

    /**
     * Create a backup of all app configuration.
     * Returns JSON string on success, or failure with error.
     */
    fun createBackup(): Result<String> {
        DebugLogger.i(TAG, "Creating backup (v$BACKUP_VERSION)...")
        return try {
            val servers = serverStorage.getServers()
            val selectedServerId = serverStorage.getSelectedServerId()

            val backup = JSONObject().apply {
                put("version", BACKUP_VERSION)
                put("exportedAt", getIso8601Timestamp())
                put("appVersion", getAppVersionName())

                // Servers
                put("servers", JSONArray().apply {
                    servers.forEach { server ->
                        put(server.toJson())
                    }
                })
                put("selectedServerId", selectedServerId ?: "")

                put("appSettings", readAppSettings())
                put("screenPreferences", readScreenPreferences(servers))
                put("workflowValues", readWorkflowValues(servers))
                put("userWorkflows", readUserWorkflows())
                put("promptPresets", readPromptPresets())
                put("h3Extensions", readH3Extensions())
                put("burst", readBurst())
            }

            DebugLogger.i(TAG, "Backup created successfully with ${servers.size} servers")
            Result.success(backup.toString(2))
        } catch (e: Exception) {
            DebugLogger.e(TAG, "Backup creation failed: ${Obfuscator.error(e)}")
            Result.failure(e)
        }
    }

    /**
     * Restore configuration from a backup JSON string.
     * Uses lenient validation: skips invalid entries but continues with valid data.
     * Server ID mapping: if a server name exists, map backup server ID to existing server ID.
     */
    fun restoreBackup(jsonString: String): RestoreResult {
        DebugLogger.i(TAG, "Starting backup restore...")

        // The whole file is checked before the first write: a refused file changes nothing
        val (json, check) = parse(jsonString)
        when (check) {
            is BackupCheck.Valid -> Unit
            BackupCheck.Unreadable, BackupCheck.NotBackup -> return RestoreResult.Failure(R.string.error_backup_invalid_json)
            BackupCheck.UnsupportedVersion -> return RestoreResult.Failure(R.string.error_backup_unsupported_version)
            BackupCheck.NoServers -> return RestoreResult.Failure(R.string.error_backup_no_servers)
            BackupCheck.TooLarge -> return RestoreResult.Failure(R.string.error_backup_too_large)
        }

        return try {
            // Restore configuration first; only clear derived media after it succeeded, so a
            // failed restore leaves the existing previews and videos untouched.
            val result = restoreBackupV4(json!!)
            clearCacheFiles()
            result
        } catch (e: Exception) {
            DebugLogger.e(TAG, "Restore failed: ${Obfuscator.error(e)}")
            RestoreResult.Crashed(e.message)
        }
    }

    /** Checks a backup file without writing anything: what it is, and what it would bring back. */
    fun check(jsonString: String): BackupCheck = parse(jsonString).second

    private fun parse(jsonString: String): Pair<JSONObject?, BackupCheck> {
        val json = try {
            JSONObject(jsonString)
        } catch (e: Exception) {
            DebugLogger.e(TAG, "Failed to parse backup JSON: ${Obfuscator.error(e)}")
            return null to BackupCheck.Unreadable
        }
        // A ComfyChair backup has a version and a list of servers
        if (!json.has("version") || json.optJSONArray("servers") == null) {
            DebugLogger.e(TAG, "Backup structure validation failed")
            return json to BackupCheck.NotBackup
        }
        // v4 and v5 are supported
        val version = json.optInt("version", -1)
        if (version !in 4..BACKUP_VERSION) {
            DebugLogger.e(TAG, "Unsupported backup version: $version (required: 4-$BACKUP_VERSION)")
            return json to BackupCheck.UnsupportedVersion
        }
        val servers = json.optJSONArray("servers")
        val serverCount = (0 until (servers?.length() ?: 0)).count { i -> servers?.optJSONObject(i)?.let(Server::fromJson) != null }
        if (serverCount == 0 || !validator.validateStructure(json)) {
            DebugLogger.e(TAG, "No servers in backup")
            return json to BackupCheck.NoServers
        }
        return json to BackupCheck.Valid(
            servers = serverCount,
            workflows = json.optJSONArray("userWorkflows")?.length() ?: 0,
            prompts = json.optJSONArray("promptPresets")?.length() ?: 0
        )
    }

    /**
     * Restore backup (v4 format - hierarchical, server-first).
     */
    private fun restoreBackupV4(json: JSONObject): RestoreResult {
        // Restore servers (checked to be there by parse())
        val serversArray = json.getJSONArray("servers")

        val existingServers = serverStorage.getServers()
        val serverIdMapping = mutableMapOf<String, String>() // backupId -> actualId
        val takenIds = existingServers.map { it.id }.toMutableSet()
        var serversChanged = false

        for (i in 0 until serversArray.length()) {
            val serverJson = serversArray.optJSONObject(i) ?: continue
            val parsed = Server.fromJson(serverJson) ?: continue
            // A restored entry is about to be used for real connections, so it goes through the same
            // checks a typed one does: the host has to be a host and the port has to exist.
            if (!validator.validateHostname(parsed.hostname) || !validator.validatePort(parsed.port)) {
                DebugLogger.w(TAG, "Skipping a server with an unusable address in the backup")
                continue
            }

            // The endpoint is what makes two entries the same server; a name that happens to match
            // another address is a different machine and stays separate.
            val existingServer = existingServers.find {
                it.hostname.equals(parsed.hostname, ignoreCase = true) && it.port == parsed.port
            }
            if (existingServer != null) {
                // Map backup server ID to existing server ID
                serverIdMapping[parsed.id] = existingServer.id
                continue
            }
            // An id already in use would make two entries indistinguishable for credentials and
            // caches, so the one from the backup gets a fresh id.
            val id = if (parsed.id in takenIds) UuidUtils.generateRandomId() else parsed.id
            takenIds += id
            val server = parsed.copy(id = id)
            serverStorage.addServer(server)
            serverIdMapping[parsed.id] = id
            serversChanged = true
        }

        // Set selected server
        val selectedServerId = json.optString("selectedServerId", "")
        if (selectedServerId.isNotEmpty()) {
            val mappedId = serverIdMapping[selectedServerId] ?: selectedServerId
            serverStorage.setSelectedServerId(mappedId)
        }

        // Restore app settings
        json.optJSONObject("appSettings")?.let { restoreAppSettings(it) }

        // Restore screen preferences with server ID mapping
        json.optJSONObject("screenPreferences")?.let { prefs ->
            restoreScreenPreferencesV4(prefs, serverIdMapping)
        }

        // Restore workflow values with server ID mapping
        json.optJSONObject("workflowValues")?.let { values ->
            restoreWorkflowValues(values, serverIdMapping)
        }

        // Restore user workflows
        var skippedWorkflows = emptyList<String>()
        json.optJSONArray("userWorkflows")?.let { workflows ->
            skippedWorkflows = restoreUserWorkflows(workflows)
        }

        // Restore prompt presets (v5+)
        var skippedPrompts = emptyList<String>()
        json.optJSONArray("promptPresets")?.let { presets ->
            skippedPrompts = restorePromptPresets(presets)
        }

        // Restore H3 extensions if present in the backup
        json.optJSONObject("h3Extensions")?.let { ext ->
            restoreH3Extensions(ext)
        }

        // 连拍项目与任务记录：换机、重装之后这些东西以前整批消失，项目里的素材也跟着没了。
        val burst = json.optJSONObject("burst")?.let { restoreBurst(it, serverIdMapping) } ?: BurstRestoreReport()

        DebugLogger.i(TAG, "Backup restore completed. Servers changed: $serversChanged, skipped workflows: ${skippedWorkflows.size}, skipped prompts: ${skippedPrompts.size}, skipped burst assets: ${burst.skippedAssets.size}")
        return RestoreResult.Success(
            serversChanged = serversChanged,
            skippedWorkflows = skippedWorkflows,
            skippedPrompts = skippedPrompts,
            skippedBurstAssets = burst.skippedAssets,
            skippedBurstProjects = burst.skippedProjects
        )
    }

    // Read methods

    private fun readAppSettings(): JSONObject {
        val prefs = context.getSharedPreferences(PREFS_APP_SETTINGS, Context.MODE_PRIVATE)
        return JSONObject().apply {
            put("autoConnectEnabled", prefs.getBoolean("autoConnect", true))
            put("livePreviewEnabled", prefs.getBoolean("live_preview_enabled", true))
            put("viewerLoop", prefs.getBoolean("viewer_loop", true))
            val storageMode = AppSettings.getMediaStorageMode(context)
            put("mediaStorageMode", storageMode.key)
            // Equivalent former switches, so older app versions restore the same behaviour
            put("memoryFirstCache", storageMode != MediaStorageMode.DEVICE)
            put("mediaCacheDisabled", storageMode == MediaStorageMode.MEMORY_ONLY)
            put("debugLoggingEnabled", prefs.getBoolean("debug_logging_enabled", false))
            put("disabledWorkflows", JSONArray(prefs.getStringSet("disabled_workflows", null).orEmpty().sorted()))
            put("promptSpellCheckEnabled", prefs.getBoolean("prompt_spell_check", false))
            put("galleryColumns", AppSettings.getGalleryColumns(context).name)
            put("h3PreviewEnabled", prefs.getBoolean("h3_preview_enabled", true))
            put("relayNotifyEnabled", AppSettings.isRelayNotifyEnabled(context))
            put("burstSegmentTimeoutSec", AppSettings.getBurstSegmentTimeoutSeconds(context))
            put("themeId", AppSettings.getThemeId(context))
        }
    }

    private fun readScreenPreferences(servers: List<Server>): JSONObject {
        val result = JSONObject()
        servers.forEach { server ->
            result.put(server.id, JSONObject().apply {
                put("textToImage", readTextToImagePrefs(server.id))
                put("imageToImage", readImageToImagePrefs(server.id))
                put("textToVideo", readTextToVideoPrefs(server.id))
                put("imageToVideo", readImageToVideoPrefs(server.id))
                put("videoToVideo", readVideoScreenPrefs(PREFS_VIDEO_TO_VIDEO, server.id))
            })
        }
        return result
    }

    private fun readTextToImagePrefs(serverId: String): JSONObject {
        val prefs = context.getSharedPreferences(PREFS_TEXT_TO_IMAGE, Context.MODE_PRIVATE)
        return JSONObject().apply {
            put("selectedWorkflowId", prefs.getString("${serverId}_selectedWorkflowId", "") ?: "")
            put("positivePrompt", prefs.getString("${serverId}_positivePrompt", "") ?: "")
        }
    }

    private fun readImageToImagePrefs(serverId: String): JSONObject {
        val prefs = context.getSharedPreferences(PREFS_IMAGE_TO_IMAGE, Context.MODE_PRIVATE)
        return JSONObject().apply {
            put("selectedWorkflowId", prefs.getString("${serverId}_selectedWorkflowId", "") ?: "")
            put("positivePrompt", prefs.getString("${serverId}_positivePrompt", "") ?: "")
            put("editingPositivePrompt", prefs.getString("${serverId}_editingPositivePrompt", "") ?: "")
            put("mode", prefs.getString("${serverId}_mode", "INPAINTING") ?: "INPAINTING")
            put("selectedEditingWorkflowId", prefs.getString("${serverId}_selectedEditingWorkflowId", "") ?: "")
        }
    }

    private fun readTextToVideoPrefs(serverId: String): JSONObject {
        val prefs = context.getSharedPreferences(PREFS_TEXT_TO_VIDEO, Context.MODE_PRIVATE)
        return JSONObject().apply {
            put("selectedWorkflowId", prefs.getString("${serverId}_selectedWorkflowId", "") ?: "")
            put("positivePrompt", prefs.getString("${serverId}_positivePrompt", "") ?: "")
        }
    }

    /** A video screen's own choices: the selected workflow and the prompt (Video to Video). */
    private fun readVideoScreenPrefs(prefsName: String, serverId: String): JSONObject {
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        return JSONObject().apply {
            put("selectedWorkflowId", prefs.getString("${serverId}_selectedWorkflowId", "") ?: "")
            put("positivePrompt", prefs.getString("${serverId}_positivePrompt", "") ?: "")
        }
    }

    private fun readImageToVideoPrefs(serverId: String): JSONObject {
        val prefs = context.getSharedPreferences(PREFS_IMAGE_TO_VIDEO, Context.MODE_PRIVATE)
        return JSONObject().apply {
            put("selectedWorkflowId", prefs.getString("${serverId}_selectedWorkflowId", "") ?: "")
            put("positivePrompt", prefs.getString("${serverId}_positivePrompt", "") ?: "")
        }
    }

    private fun readWorkflowValues(servers: List<Server>): JSONObject {
        val prefs = context.getSharedPreferences(PREFS_WORKFLOW_VALUES, Context.MODE_PRIVATE)
        val result = JSONObject()

        servers.forEach { server ->
            val serverValues = JSONObject()

            // Find all keys that start with this server's ID
            prefs.all.forEach { (key, value) ->
                if (key.startsWith("${server.id}_") && value is String) {
                    val workflowId = key.removePrefix("${server.id}_")
                    try {
                        serverValues.put(workflowId, JSONObject(value))
                    } catch (e: Exception) {
                        // Skip invalid JSON
                    }
                }
            }

            if (serverValues.length() > 0) {
                result.put(server.id, serverValues)
            }
        }

        return result
    }

    private fun readUserWorkflows(): JSONArray {
        val prefs = context.getSharedPreferences(PREFS_USER_WORKFLOWS, Context.MODE_PRIVATE)
        val metadataJson = prefs.getString("user_workflows_json", null) ?: return JSONArray()

        val result = JSONArray()
        val dir = File(context.filesDir, USER_WORKFLOWS_DIR)

        try {
            val metadataArray = JSONArray(metadataJson)

            for (i in 0 until metadataArray.length()) {
                val metadata = metadataArray.getJSONObject(i)
                val filename = metadata.getString("filename")
                val file = File(dir, filename)

                if (file.exists()) {
                    val workflowEntry = JSONObject().apply {
                        put("id", metadata.getString("id"))
                        put("name", metadata.getString("name"))
                        put("description", metadata.optString("description", ""))
                        put("type", metadata.getString("type"))
                        put("filename", filename)
                        put("fileContent", file.readText())
                    }
                    result.put(workflowEntry)
                }
            }
        } catch (e: Exception) {
            // Return partial result on error
        }

        return result
    }

    private fun readPromptPresets(): JSONArray {
        val prefs = context.getSharedPreferences(PREFS_PROMPT_PRESETS, Context.MODE_PRIVATE)
        val presetsJson = prefs.getString("presets_json", null) ?: return JSONArray()

        return try {
            JSONArray(presetsJson)
        } catch (e: Exception) {
            JSONArray()
        }
    }

    // Restore methods

    private fun restoreAppSettings(json: JSONObject) {
        val prefs = context.getSharedPreferences(PREFS_APP_SETTINGS, Context.MODE_PRIVATE)
        val editor = prefs.edit()

        if (json.has("autoConnectEnabled")) {
            editor.putBoolean("autoConnect", json.optBoolean("autoConnectEnabled", true))
        }
        if (json.has("viewerLoop")) {
            editor.putBoolean("viewer_loop", json.optBoolean("viewerLoop", true))
        }
        if (json.has("livePreviewEnabled")) {
            editor.putBoolean("live_preview_enabled", json.optBoolean("livePreviewEnabled", true))
        }
        // Media storage: the current setting, or migrated from the former switches of older backups
        val storageMode = MediaStorageMode.fromKey(json.optString("mediaStorageMode").ifEmpty { null })
            ?: if (json.has("memoryFirstCache")) MediaStorageMode.migrate(json.optBoolean("memoryFirstCache", true)) else null
        if (storageMode != null) {
            editor.putString("media_storage_mode", storageMode.key)
            editor.remove("memory_first_cache")
            editor.remove("media_cache_disabled")
        }
        if (json.has("debugLoggingEnabled")) {
            editor.putBoolean("debug_logging_enabled", json.optBoolean("debugLoggingEnabled", false))
        }
        // Workflows switched off one by one, or the former switch for all built-in workflows of
        // older backups, which AppSettings migrates when the workflows are reloaded
        val disabledWorkflows = json.optJSONArray("disabledWorkflows")
        if (disabledWorkflows != null) {
            editor.putStringSet("disabled_workflows", (0 until disabledWorkflows.length()).map { disabledWorkflows.optString(it) }.filter { it.isNotEmpty() }.toSet())
            editor.remove("show_built_in_workflows")
        } else if (json.has("showBuiltInWorkflows")) {
            editor.remove("disabled_workflows")
            editor.putBoolean("show_built_in_workflows", json.optBoolean("showBuiltInWorkflows", true))
        }
        if (json.has("promptSpellCheckEnabled")) {
            editor.putBoolean("prompt_spell_check", json.optBoolean("promptSpellCheckEnabled", false))
        }
        if (json.has("galleryColumns")) {
            editor.putString("gallery_columns", GalleryColumns.of(json.optString("galleryColumns")).name)
        }
        if (json.has("h3PreviewEnabled")) {
            editor.putBoolean("h3_preview_enabled", json.optBoolean("h3PreviewEnabled", true))
        }
        if (json.has("relayNotifyEnabled")) {
            editor.putBoolean("relay_notify", json.optBoolean("relayNotifyEnabled", false))
        }
        // 旧备份没有这一项：不动，读的时候照旧回落到默认值。
        if (json.has("burstSegmentTimeoutSec")) {
            editor.putInt(
                "burst_segment_timeout_sec",
                json.optInt("burstSegmentTimeoutSec", AppSettings.BURST_SEGMENT_TIMEOUT_DEFAULT)
                    .coerceIn(AppSettings.BURST_SEGMENT_TIMEOUT_MIN, AppSettings.BURST_SEGMENT_TIMEOUT_MAX)
            )
        }
        val restoredThemeId = json.optString("themeId").takeIf { json.has("themeId") && it.isNotBlank() }

        editor.apply()
        // Keep the live Compose theme flow in sync with the restored preference.
        restoredThemeId?.let { AppSettings.setThemeId(context, it) }
    }

    private fun restoreScreenPreferencesV4(json: JSONObject, serverIdMapping: Map<String, String>) {
        val keys = json.keys()
        while (keys.hasNext()) {
            val backupServerId = keys.next()
            val actualServerId = serverIdMapping[backupServerId] ?: backupServerId
            val serverPrefs = json.optJSONObject(backupServerId) ?: continue

            serverPrefs.optJSONObject("textToImage")?.let {
                restoreTextToImagePrefs(it, actualServerId)
            }
            serverPrefs.optJSONObject("imageToImage")?.let {
                restoreImageToImagePrefs(it, actualServerId)
            }
            serverPrefs.optJSONObject("textToVideo")?.let {
                restoreTextToVideoPrefs(it, actualServerId)
            }
            serverPrefs.optJSONObject("imageToVideo")?.let {
                restoreImageToVideoPrefs(it, actualServerId)
            }
            serverPrefs.optJSONObject("videoToVideo")?.let {
                restoreVideoScreenPrefs(PREFS_VIDEO_TO_VIDEO, it, actualServerId)
            }
        }
    }

    private fun restoreTextToImagePrefs(json: JSONObject, serverId: String) {
        val prefs = context.getSharedPreferences(PREFS_TEXT_TO_IMAGE, Context.MODE_PRIVATE)
        prefs.edit().apply {
            json.optString("selectedWorkflowId").takeIf { it.isNotEmpty() }?.let {
                putString("${serverId}_selectedWorkflowId", it)
            }
            json.optString("positivePrompt").takeIf { it.isNotEmpty() }?.let { prompt ->
                validator.validateAndSanitizePrompt(prompt)?.let {
                    putString("${serverId}_positivePrompt", it)
                }
            }
            apply()
        }
    }

    private fun restoreImageToImagePrefs(json: JSONObject, serverId: String) {
        val prefs = context.getSharedPreferences(PREFS_IMAGE_TO_IMAGE, Context.MODE_PRIVATE)
        prefs.edit().apply {
            json.optString("selectedWorkflowId").takeIf { it.isNotEmpty() }?.let {
                putString("${serverId}_selectedWorkflowId", it)
            }
            json.optString("positivePrompt").takeIf { it.isNotEmpty() }?.let { prompt ->
                validator.validateAndSanitizePrompt(prompt)?.let {
                    putString("${serverId}_positivePrompt", it)
                }
            }
            json.optString("editingPositivePrompt").takeIf { it.isNotEmpty() }?.let { prompt ->
                validator.validateAndSanitizePrompt(prompt)?.let {
                    putString("${serverId}_editingPositivePrompt", it)
                }
            }
            json.optString("mode").takeIf { it == "INPAINTING" || it == "EDITING" }?.let {
                putString("${serverId}_mode", it)
            }
            json.optString("selectedEditingWorkflowId").takeIf { it.isNotEmpty() }?.let {
                putString("${serverId}_selectedEditingWorkflowId", it)
            }
            apply()
        }
    }

    private fun restoreTextToVideoPrefs(json: JSONObject, serverId: String) {
        val prefs = context.getSharedPreferences(PREFS_TEXT_TO_VIDEO, Context.MODE_PRIVATE)
        prefs.edit().apply {
            json.optString("selectedWorkflowId").takeIf { it.isNotEmpty() }?.let {
                putString("${serverId}_selectedWorkflowId", it)
            }
            json.optString("positivePrompt").takeIf { it.isNotEmpty() }?.let { prompt ->
                validator.validateAndSanitizePrompt(prompt)?.let {
                    putString("${serverId}_positivePrompt", it)
                }
            }
            apply()
        }
    }

    /** A video screen's own choices back: the selected workflow and the prompt (Video to Video). */
    private fun restoreVideoScreenPrefs(prefsName: String, json: JSONObject, serverId: String) {
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        prefs.edit().apply {
            json.optString("selectedWorkflowId").takeIf { it.isNotEmpty() }?.let {
                putString("${serverId}_selectedWorkflowId", it)
            }
            json.optString("positivePrompt").takeIf { it.isNotEmpty() }?.let { prompt ->
                validator.validateAndSanitizePrompt(prompt)?.let {
                    putString("${serverId}_positivePrompt", it)
                }
            }
            apply()
        }
    }

    private fun restoreImageToVideoPrefs(json: JSONObject, serverId: String) {
        val prefs = context.getSharedPreferences(PREFS_IMAGE_TO_VIDEO, Context.MODE_PRIVATE)
        prefs.edit().apply {
            json.optString("selectedWorkflowId").takeIf { it.isNotEmpty() }?.let {
                putString("${serverId}_selectedWorkflowId", it)
            }
            json.optString("positivePrompt").takeIf { it.isNotEmpty() }?.let { prompt ->
                validator.validateAndSanitizePrompt(prompt)?.let {
                    putString("${serverId}_positivePrompt", it)
                }
            }
            apply()
        }
    }

    private fun restoreWorkflowValues(json: JSONObject, serverIdMapping: Map<String, String>) {
        val prefs = context.getSharedPreferences(PREFS_WORKFLOW_VALUES, Context.MODE_PRIVATE)
        val editor = prefs.edit()

        val serverKeys = json.keys()
        while (serverKeys.hasNext()) {
            val backupServerId = serverKeys.next()
            val actualServerId = serverIdMapping[backupServerId] ?: backupServerId
            val serverValues = json.optJSONObject(backupServerId) ?: continue

            val workflowKeys = serverValues.keys()
            while (workflowKeys.hasNext()) {
                val workflowId = workflowKeys.next()
                val valueObj = serverValues.optJSONObject(workflowId) ?: continue

                val sanitizedValue = sanitizeWorkflowValue(valueObj)
                if (sanitizedValue != null) {
                    editor.putString("${actualServerId}_$workflowId", sanitizedValue.toString())
                }
            }
        }

        editor.apply()
    }

    private fun sanitizeWorkflowValue(json: JSONObject): JSONObject? {
        return try {
            JSONObject().apply {
                // Dimensions and parameters
                json.optInt("width").takeIf { it > 0 && validator.validateDimension(it) }?.let {
                    put("width", it)
                }
                json.optInt("height").takeIf { it > 0 && validator.validateDimension(it) }?.let {
                    put("height", it)
                }
                json.optInt("steps").takeIf { it > 0 && validator.validateSteps(it) }?.let {
                    put("steps", it)
                }
                json.optDouble("cfg").takeIf { !it.isNaN() && validator.validateCfg(it.toFloat()) }?.let {
                    put("cfg", it)
                }
                json.optString("samplerName").takeIf { it.isNotEmpty() && validator.validateSampler(it) }?.let {
                    put("samplerName", it)
                }
                json.optString("scheduler").takeIf { it.isNotEmpty() && validator.validateScheduler(it) }?.let {
                    put("scheduler", it)
                }

                // Prompts
                if (json.has("negativePrompt")) {
                    put("negativePrompt", validator.sanitizeString(json.optString("negativePrompt")))
                }

                // Video parameters
                json.optDouble("megapixels").takeIf { !it.isNaN() && validator.validateMegapixels(it.toFloat()) }?.let {
                    put("megapixels", it)
                }
                json.optInt("length").takeIf { it > 0 && validator.validateLength(it) }?.let {
                    put("length", it)
                }
                json.optInt("frameRate").takeIf { it > 0 && validator.validateFrameRate(it) }?.let {
                    put("frameRate", it)
                }

                // Model names - must match WorkflowValues field names exactly (every model slot: a missing one is
                // silently dropped on restore)
                listOf(
                    "model",  // Checkpoint
                    "unetModel", "textEncoderModel", "latentUpscaleModel",
                    "loraModel", "vaeModel", "audioVaeModel", "clipModel",
                    "clip1Model", "clip2Model", "clip3Model", "clip4Model",  // All 4 CLIP slots
                    "highnoiseUnetModel", "lownoiseUnetModel",
                    "highnoiseLoraModel", "lownoiseLoraModel"
                ).forEach { key ->
                    json.optString(key).takeIf { it.isNotEmpty() }?.let {
                        put(key, validator.sanitizeString(it, 500))
                    }
                }

                // LoRA chains
                listOf("loraChain", "highnoiseLoraChain", "lownoiseLoraChain").forEach { key ->
                    json.optString(key).takeIf { it.isNotEmpty() }?.let {
                        put(key, it)
                    }
                }

                // Advanced generation parameters
                json.optLong("seed", -1).takeIf { it >= 0 && validator.validateSeed(it) }?.let {
                    put("seed", it)
                }
                if (json.has("randomSeed")) {
                    put("randomSeed", json.optBoolean("randomSeed"))
                }
                json.optDouble("denoise").takeIf { !it.isNaN() && validator.validateDenoise(it.toFloat()) }?.let {
                    put("denoise", it)
                }
                json.optInt("batchSize").takeIf { it > 0 && validator.validateBatchSize(it) }?.let {
                    put("batchSize", it)
                }
                json.optString("upscaleMethod").takeIf { it.isNotEmpty() }?.let {
                    put("upscaleMethod", validator.sanitizeString(it, 100))
                }
                json.optDouble("scaleBy").takeIf { !it.isNaN() && validator.validateScaleBy(it.toFloat()) }?.let {
                    put("scaleBy", it)
                }
                json.optInt("stopAtClipLayer", 1).takeIf { it != 1 && validator.validateStopAtClipLayer(it) }?.let {
                    put("stopAtClipLayer", it)
                }

                // Node attribute edits
                if (json.has("nodeAttributeEdits")) {
                    put("nodeAttributeEdits", json.optString("nodeAttributeEdits"))
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Restore user workflows.
     * Returns the names of the skipped workflows (unnamed ones by their position).
     */
    private fun restoreUserWorkflows(workflows: JSONArray): List<String> {
        val skippedNames = mutableListOf<String>()
        var restored = 0
        val dir = File(context.filesDir, USER_WORKFLOWS_DIR)
        if (!dir.exists()) dir.mkdirs()

        val prefs = context.getSharedPreferences(PREFS_USER_WORKFLOWS, Context.MODE_PRIVATE)
        val existingJson = prefs.getString("user_workflows_json", null)
        val existingArray = if (existingJson != null) {
            try { JSONArray(existingJson) } catch (e: Exception) { JSONArray() }
        } else {
            JSONArray()
        }

        // Collect existing workflow IDs to avoid duplicates
        val existingIds = mutableSetOf<String>()
        for (i in 0 until existingArray.length()) {
            existingArray.optJSONObject(i)?.optString("id")?.let { existingIds.add(it) }
        }

        for (i in 0 until workflows.length()) {
            val shownName = workflows.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() } ?: "#${i + 1}"
            fun skip() { skippedNames += shownName }
            try {
                val workflow = workflows.getJSONObject(i)
                val id = workflow.getString("id")
                val name = workflow.getString("name")
                val description = workflow.optString("description", "")
                val typeStr = workflow.getString("type")
                val filename = workflow.getString("filename")
                val fileContent = workflow.getString("fileContent")

                // Validate
                if (!validator.validateWorkflowName(name) ||
                    !validator.validateWorkflowType(typeStr)) {
                    skip()
                    continue
                }

                // Validate file content is valid JSON
                try {
                    JSONObject(fileContent)
                } catch (e: Exception) {
                    skip()
                    continue
                }

                // Already here (the same backup restored again): nothing to restore, and not a skipped one
                if (id in existingIds) continue

                // The file name comes from the backup: a plain .json name in the workflows folder only, never a path
                // out of it (a crafted name like "../shared_prefs/…" would write elsewhere in the app's data)
                if (!isSafeWorkflowFilename(filename)) {
                    skip()
                    continue
                }
                // Another workflow's file keeps its content: a name already taken gets a number
                val file = uniqueFile(dir, filename)
                if (!file.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
                    skip()
                    continue
                }
                file.writeText(fileContent)

                // Add to metadata
                val metadata = JSONObject().apply {
                    put("id", id)
                    put("name", name)
                    put("description", description)
                    put("type", typeStr)
                    put("filename", file.name)
                }
                existingArray.put(metadata)
                existingIds.add(id)
                restored++
            } catch (e: Exception) {
                skip()
            }
        }

        // Save updated metadata
        prefs.edit().putString("user_workflows_json", existingArray.toString()).apply()

        DebugLogger.i(TAG, "User workflows restored: $restored, skipped: ${skippedNames.size}")
        return skippedNames
    }

    /** A workflow file name a backup may use: one plain `.json` name, no folders, not hidden. */
    private fun isSafeWorkflowFilename(name: String): Boolean =
        name.length <= 200 && WORKFLOW_FILENAME.matches(name) && !name.startsWith(".")

    /** [name] in [dir], or with a number before `.json` when that file already exists. */
    private fun uniqueFile(dir: File, name: String): File {
        val base = name.removeSuffix(".json")
        return generateSequence(1) { it + 1 }
            .map { n -> File(dir, if (n == 1) name else "${base}_$n.json") }
            .first { !it.exists() }
    }

    /**
     * Restore prompt presets.
     * Merges with existing presets, skipping duplicates by ID. Returns the names of the skipped presets.
     */
    private fun restorePromptPresets(presets: JSONArray): List<String> {
        val prefs = context.getSharedPreferences(PREFS_PROMPT_PRESETS, Context.MODE_PRIVATE)
        val existingJson = prefs.getString("presets_json", null)
        val existingArray = if (existingJson != null) {
            try { JSONArray(existingJson) } catch (e: Exception) { JSONArray() }
        } else {
            JSONArray()
        }

        // Collect existing preset IDs to avoid duplicates
        val existingIds = mutableSetOf<String>()
        for (i in 0 until existingArray.length()) {
            existingArray.optJSONObject(i)?.optString("id")?.let { existingIds.add(it) }
        }

        var restored = 0
        val skippedNames = mutableListOf<String>()

        for (i in 0 until presets.length()) {
            val shownName = presets.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() } ?: "#${i + 1}"
            fun skip() { skippedNames += shownName }
            try {
                val preset = presets.getJSONObject(i)
                val id = preset.optString("id")
                val screenType = preset.optString("screenType")
                val name = preset.optString("name")
                val prompt = preset.optString("prompt")
                val tagsArray = preset.optJSONArray("tags")
                val isFavorite = preset.optBoolean("isFavorite", false)
                val createdAt = preset.optLong("createdAt", System.currentTimeMillis())

                // Validate required fields
                if (id.isBlank() || !validator.validateScreenType(screenType) ||
                    !validator.validatePresetName(name)) {
                    skip()
                    continue
                }

                // Already here (the same backup restored again): not a skipped one
                if (id in existingIds) continue

                // Validate and sanitize tags
                val validTags = JSONArray()
                if (tagsArray != null) {
                    val tagCount = minOf(tagsArray.length(), BackupValidator.MAX_TAGS_PER_PRESET)
                    for (j in 0 until tagCount) {
                        val tag = tagsArray.optString(j)
                        if (validator.validateTag(tag)) {
                            validTags.put(validator.sanitizeString(tag, BackupValidator.MAX_TAG_LENGTH))
                        }
                    }
                }

                // Sanitize prompt
                val sanitizedPrompt = validator.validateAndSanitizePrompt(prompt) ?: ""

                // Create validated preset JSON
                val validatedPreset = JSONObject().apply {
                    put("id", id)
                    put("screenType", screenType)
                    put("name", validator.sanitizeString(name, BackupValidator.MAX_PRESET_NAME_LENGTH))
                    put("prompt", sanitizedPrompt)
                    put("tags", validTags)
                    put("isFavorite", isFavorite)
                    put("createdAt", createdAt)
                }

                existingArray.put(validatedPreset)
                existingIds.add(id)
                restored++
            } catch (e: Exception) {
                skip()
            }
        }

        // Save updated presets
        prefs.edit().putString("presets_json", existingArray.toString()).apply()

        DebugLogger.i(TAG, "Prompt presets restored: $restored, skipped: ${skippedNames.size}")
        return skippedNames
    }

    /**
     * Clear cached media files.
     */
    private fun clearCacheFiles() {
        // Clear files with server ID prefix pattern
        context.filesDir.listFiles()?.forEach { file ->
            val name = file.name
            // Clear media files (have UUID prefix followed by underscore)
            if (name.matches(Regex("[a-f0-9-]{36}_.*\\.(png|mp4)"))) {
                try {
                    file.delete()
                } catch (e: Exception) {
                    // Ignore
                }
            }
        }

        // Clear cache directory
        context.cacheDir.listFiles()?.forEach { file ->
            if (file.name.startsWith("gallery_video_") ||
                file.name.startsWith("playback_") ||
                file.name.endsWith(".png") ||
                file.name.endsWith(".mp4")) {
                try {
                    file.delete()
                } catch (e: Exception) {
                    // Ignore
                }
            }
        }
    }

    // Utilities

    private fun getIso8601Timestamp(): String {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        dateFormat.timeZone = TimeZone.getTimeZone("UTC")
        return dateFormat.format(Date())
    }

    private fun getAppVersionName(): String {
        return try {
            val packageInfo = context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
            packageInfo.versionName ?: "unknown"
        } catch (e: PackageManager.NameNotFoundException) {
            "unknown"
        }
    }

    /**
     * 连拍项目、任务记录和项目素材。
     *
     * 项目与记录是纯文本，一并不大；素材是用户选进来的图，只有跟着一起走，
     * 恢复出来的项目才能重新提交。所以素材也带，但总量有上限：超过的部分列在
     * `assetsSkipped` 里，恢复时如实说"这几张没随备份过来"，而不是悄悄少几张。
     */
    private fun readBurst(): JSONObject = JSONObject().apply {
        put("projects", readJsonTree("burst_projects"))
        put("tasks", readJsonTree("burst_tasks"))
        put("series", readJsonTree("burst_series"))
        val assets = JSONArray()
        val skipped = JSONArray()
        var budget = BURST_ASSET_BUDGET_BYTES
        assetsFolder().listFiles()?.sortedBy { it.name }?.forEach { file ->
            if (!file.isFile) return@forEach
            if (file.length() <= 0 || file.length() > budget) {
                skipped.put(file.name)
                return@forEach
            }
            val bytes = runCatching { file.readBytes() }.getOrNull()
            if (bytes == null) {
                skipped.put(file.name)
                return@forEach
            }
            budget -= bytes.size
            assets.put(JSONObject().put("name", file.name)
                .put("data", Base64.encodeToString(bytes, Base64.NO_WRAP)))
        }
        put("assets", assets)
        put("assetsSkipped", skipped)
    }

    /** The JSON files under one folder of `filesDir`, path kept relative. */
    private fun readJsonTree(folder: String): JSONArray {
        val out = JSONArray()
        val root = File(context.filesDir, folder)
        if (!root.exists()) return out
        root.walkTopDown()
            // 索引是缓存：导出去会被当成项目解析失败，恢复时也会挡在项目列表前面。
            .filter { it.isFile && it.extension == "json" && it.name != "projects_index.json" }
            .sortedBy { it.absolutePath }
            .forEach { file ->
                // 读不出来的跳过：一份坏记录不该让整个备份失败。
                val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@forEach
                if (text.isBlank()) return@forEach
                out.put(JSONObject().put("path", file.relativeTo(root).path.replace('\\', '/'))
                    .put("text", text))
            }
        return out
    }

    private fun assetsFolder() = File(context.filesDir, "burst_assets")

    /** 恢复连拍部分时没能带过来的东西，交给恢复结果如实说明。 */
    private data class BurstRestoreReport(
        val skippedAssets: List<String> = emptyList(),
        val skippedProjects: List<String> = emptyList()
    )

    /**
     * 恢复连拍项目、任务记录与素材。
     *
     * 项目与记录先按模型读一遍再写：备份里的 JSON 是外部文件，里面的素材路径可能指向本机
     * 任何可读文件。读成模型之后，只保留真正落在 `burst_assets` 里的素材，其余引用一并去掉，
     * 这样恢复出来的项目重新提交时只会用到自己带来的图。
     */
    private fun restoreBurst(burst: JSONObject, serverIdMapping: Map<String, String>): BurstRestoreReport {
        val folder = assetsFolder()
        if (!folder.exists()) folder.mkdirs()

        // 素材先落盘：项目要不要保留一项素材，取决于它有没有真的写进来。
        val skippedAssets = mutableListOf<String>()
        val assets = burst.optJSONArray("assets") ?: JSONArray()
        var accepted = 0
        for (i in 0 until assets.length()) {
            val row = assets.optJSONObject(i) ?: continue
            val name = row.optString("name")
            // 只收一层文件名：备份里的路径是它自己的说法，不是这台机器的位置。
            if (name.isBlank() || name.contains('/') || name.contains('\\') || name.contains("..")) continue
            if (accepted >= MAX_BURST_ASSETS) {
                skippedAssets.add(name)
                continue
            }
            val data = row.optString("data")
            // 单张上限与导出预算同档：更大的只可能是被人改过的备份。
            if (data.isEmpty() || data.length > MAX_BURST_ASSET_ENCODED_CHARS) {
                skippedAssets.add(name)
                continue
            }
            val bytes = runCatching { Base64.decode(data, Base64.NO_WRAP) }.getOrNull()
            if (bytes == null || bytes.isEmpty() || bytes.size > BURST_ASSET_BUDGET_BYTES) {
                skippedAssets.add(name)
                continue
            }
            if (!writeAtomically(File(folder, name), bytes)) {
                skippedAssets.add(name)
                continue
            }
            accepted++
        }
        val kept = folder.listFiles()?.filter { it.isFile }?.map { it.name }?.toSet() ?: emptySet()

        val skippedProjects = mutableListOf<String>()
        // 导出时因超出预算没进备份的素材，也要出现在缺失清单里。
        burst.optJSONArray("assetsSkipped")?.let { arr ->
            for (i in 0 until arr.length()) {
                val n = arr.optString(i)
                if (n.isNotBlank()) skippedAssets.add(n)
            }
        }
        writeBurstTree("burst_projects", burst.optJSONArray("projects"), skippedProjects) { text ->
            val project = runCatching { BurstProjectJson.parseProject(text) }.getOrNull() ?: return@writeBurstTree null
            BurstProjectJson.serializeProject(BurstRestoreRules.scrubOwnedAssets(project, folder, kept))
        }
        writeBurstTree("burst_tasks", burst.optJSONArray("tasks"), skippedProjects) { text ->
            val snapshot = runCatching { BurstProjectJson.parseSnapshot(text) }.getOrNull() ?: return@writeBurstTree null
            // A task that was running on the other phone is not running here: nothing local can
            // follow it, and leaving it "running" would keep the background watch alive forever.
            val restored = BurstRestoreRules.normalizeImportedTask(snapshot)
            BurstProjectJson.serializeSnapshot(
                BurstRestoreRules.remapServers(
                    restored.copy(snapshot = restored.snapshot?.let {
                        BurstRestoreRules.scrubOwnedAssets(it, folder, kept)
                    }),
                    serverIdMapping
                )
            )
        }
        writeBurstTree("burst_series", burst.optJSONArray("series"), skippedProjects) { text ->
            val list = runCatching { BurstSeriesJson.parseAll(text) }.getOrNull() ?: return@writeBurstTree null
            val scrubbed = list.map { BurstRestoreRules.scrubSeriesAssets(it, folder, kept) }
            BurstSeriesJson.serializeAll(scrubbed)
        }
        // 恢复完项目文件后重建列表（索引不随备份走）：新恢复出来的项目才会出现在项目中心。
        sh.hnet.comfychair.burst.storage.BurstProjectStore(context).let { it.invalidateSummaries(); it.listSummaries() }

        return BurstRestoreReport(
            skippedAssets = skippedAssets.distinct(),
            skippedProjects = skippedProjects.distinct()
        )
    }

    /**
     * 一个项目里只留本机确实有的素材，其余引用（公共素材、分段自带图、手动尾帧、封面）一并去掉。
     * [transform] 返回 null 表示这一份读不动，不写。
     */
    private fun writeBurstTree(
        folder: String,
        rows: JSONArray?,
        skipped: MutableList<String>,
        transform: (String) -> String?
    ) {
        if (rows == null) return
        val root = File(context.filesDir, folder)
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val path = row.optString("path")
            val text = row.optString("text")
            if (path.isBlank() || text.isBlank()) continue
            if (path.contains("..") || path.startsWith("/") || path.startsWith("\\")) continue
            if (!path.endsWith(".json")) continue
            val rewritten = transform(text) ?: run {
                skipped.add(File(path).name)
                continue
            }
            if (!writeAtomically(File(root, path), rewritten.toByteArray(Charsets.UTF_8))) {
                skipped.add(File(path).name)
            }
        }
    }

    /**
     * 先写同目录的临时文件再改名。恢复中途没电或存储写满时，磁盘上留下的是上一份完整文件，
     * 而不是写了一半的 JSON。
     */
    private fun writeAtomically(target: File, bytes: ByteArray): Boolean {
        val dir = target.parentFile ?: return false
        if (!dir.exists() && !dir.mkdirs()) return false
        val temp = File(dir, "${target.name}.import.tmp")
        return try {
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                temp.delete()
                false
            } else true
        } catch (e: Exception) {
            DebugLogger.w(TAG, "Could not write ${target.name}: ${Obfuscator.error(e)}")
            temp.delete()
            false
        }
    }

    private val h3ExtensionPrefNames = listOf(
        "PromptProviders",
        "PromptTemplates",
        "h3_studio_draft",
        "h3_presets",
        "h3_choices",
        "TagComposerPrefs_nsfw",
        "TagComposerPrefs_sfw",
        "story_composer_state_nsfw",
        "story_composer_state_sfw",
        "media_cache_policy"
    )

    private fun readH3Extensions(): JSONObject = JSONObject().apply {
        for (prefName in h3ExtensionPrefNames) {
            val prefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
            val all = prefs.all
            if (all.isEmpty()) continue
            val obj = JSONObject()
            for ((k, v) in all) {
                when (v) {
                    is String -> obj.put(k, JSONObject().put("t", "s").put("v", v))
                    is Boolean -> obj.put(k, JSONObject().put("t", "b").put("v", v))
                    is Int -> obj.put(k, JSONObject().put("t", "i").put("v", v))
                    is Long -> obj.put(k, JSONObject().put("t", "l").put("v", v))
                    is Float -> obj.put(k, JSONObject().put("t", "f").put("v", v.toDouble()))
                    is Set<*> -> {
                        val arr = JSONArray()
                        v.filterIsInstance<String>().sorted().forEach { arr.put(it) }
                        obj.put(k, JSONObject().put("t", "set").put("v", arr))
                    }
                }
            }
            put(prefName, obj)
        }
    }

    private fun restoreH3Extensions(ext: JSONObject) {
        for (prefName in h3ExtensionPrefNames) {
            // Accept preference aliases written by earlier backup builds, but always restore
            // into the real stores used by the current app.
            val legacyName = when (prefName) {
                "PromptProviders" -> "PromptProviderPrefs"
                "PromptTemplates" -> "PromptTemplatesPrefs"
                else -> null
            }
            val obj = ext.optJSONObject(prefName) ?: legacyName?.let { ext.optJSONObject(it) } ?: continue
            val editor = context.getSharedPreferences(prefName, Context.MODE_PRIVATE).edit()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                // 提示词供应商的密钥和地址绑定记录不随备份恢复：本机的密钥不在备份里，
                // 把绑定换成备份里的新地址，旧密钥就会被发到那台新服务器去。
                if (prefName == "PromptProviders" && k.startsWith("key_endpoint_")) continue
                val entry = obj.optJSONObject(k) ?: continue
                when (entry.optString("t")) {
                    "s" -> editor.putString(k, entry.optString("v"))
                    "b" -> editor.putBoolean(k, entry.optBoolean("v"))
                    "i" -> editor.putInt(k, entry.optInt("v"))
                    "l" -> editor.putLong(k, entry.optLong("v"))
                    "f" -> editor.putFloat(k, entry.optDouble("v").toFloat())
                    "set" -> {
                        val arr = entry.optJSONArray("v") ?: JSONArray()
                        val set = mutableSetOf<String>()
                        for (i in 0 until arr.length()) {
                            set.add(arr.optString(i))
                        }
                        editor.putStringSet(k, set)
                    }
                }
            }
            editor.apply()
        }
    }
}
