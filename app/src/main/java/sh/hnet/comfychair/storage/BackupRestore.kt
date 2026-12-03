package sh.hnet.comfychair.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.hnet.comfychair.R
import sh.hnet.comfychair.WorkflowManager
import sh.hnet.comfychair.cache.MediaCache
import sh.hnet.comfychair.cache.MediaStateHolder
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.util.AppError
import sh.hnet.comfychair.util.AppErrors
import sh.hnet.comfychair.util.DebugLogger
import sh.hnet.comfychair.util.Obfuscator

/**
 * Restoring a backup file, the same from Settings and from the welcome wizard: reading the file, checking it, restoring
 * it and bringing the running app up to date (workflows, caches, prompt libraries, connection).
 */
object BackupRestore {
    private const val TAG = "BackupRestore"

    /**
     * 一份备份最多读进来多大。
     *
     * 导出时连拍素材封顶 32 MiB，转成 Base64 也就 43 MiB 上下，加上项目、工作流和设置，
     * 正常备份远小于这个数。超过的只会是被换过内容的文件，读进来也只是把内存和解析时间
     * 白送给它。
     */
    private const val MAX_BACKUP_BYTES = 192L * 1024 * 1024

    /**
     * A backup file read from the device: its text and its name as the file picker shows it.
     * [refusal] is set when the file was not read at all, and says why in a string resource.
     */
    data class BackupFile(val json: String, val displayName: String?, val refusal: Int? = null)

    /** Reads a picked file; null when it can't be opened. */
    suspend fun read(context: Context, uri: Uri): BackupFile? = withContext(Dispatchers.IO) {
        try {
            val name = displayName(context, uri)
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    // 按实际读到的字节数算，不看文件元数据：它可以撒谎。
                    if (total > MAX_BACKUP_BYTES) {
                        DebugLogger.w(TAG, "Backup file is larger than the import ceiling")
                        return@withContext BackupFile("", name, R.string.error_backup_too_large)
                    }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            } ?: return@withContext null
            BackupFile(bytes.toString(Charsets.UTF_8), name)
        } catch (e: Exception) {
            DebugLogger.e(TAG, "Failed to read backup file: ${Obfuscator.error(e)}")
            null
        }
    }

    private fun displayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    /** What the file is and what it would bring back, without writing anything. */
    suspend fun check(context: Context, json: String): BackupCheck =
        withContext(Dispatchers.Default) { BackupManager(context).check(json) }

    /**
     * Restores the backup and brings the running app up to date. A partial restore is reported as an error with the
     * skipped items behind Show; the caller reports success and failures in its own way.
     */
    suspend fun restore(context: Context, json: String): RestoreResult {
        val appContext = context.applicationContext
        val result = withContext(Dispatchers.IO) {
            BackupManager(appContext).restoreBackup(json).also { result ->
                if (result is RestoreResult.Success) {
                    // Restored workflows read in the background (many files); the welcome wizard may restore before
                    // anything loaded them
                    WorkflowManager.initialize(appContext)
                    WorkflowManager.reloadWorkflows()
                }
            }
        }
        if (result is RestoreResult.Success) {
            if (result.serversChanged) {
                // Another set of servers: disconnect (the caches go with the connection)
                ConnectionManager.disconnect()
            } else {
                // Just clear in-memory caches (disk files already cleared by BackupManager)
                MediaCache.clearAll()
                MediaStateHolder.clearAll()
            }
            // Written straight to the preferences: the prompt libraries on the screens refresh
            PromptPresetStorage.notifyChanged()
            reportSkipped(appContext, result)
        }
        return result
    }

    private fun reportSkipped(context: Context, result: RestoreResult.Success) {
        if (!result.partial) return
        val details = buildList {
            if (result.skippedWorkflows.isNotEmpty()) {
                add(context.getString(R.string.label_backup_skipped_workflows, result.skippedWorkflows.joinToString(", ")))
            }
            if (result.skippedPrompts.isNotEmpty()) {
                add(context.getString(R.string.label_backup_skipped_prompts, result.skippedPrompts.joinToString(", ")))
            }
            if (result.skippedBurstAssets.isNotEmpty()) {
                add(context.getString(R.string.label_backup_skipped_burst_assets, result.skippedBurstAssets.joinToString(", ")))
            }
            if (result.skippedBurstProjects.isNotEmpty()) {
                add(context.getString(R.string.label_backup_skipped_burst_projects, result.skippedBurstProjects.joinToString(", ")))
            }
        }
        AppErrors.report(AppError(context.getString(R.string.error_backup_restore_partial), details = details))
    }
}
