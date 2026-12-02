package sh.hnet.comfychair.storage

import android.content.Context
import sh.hnet.comfychair.workflow.H3Plan

/**
 * The H3 mode the user assigned to a workflow, by workflow id.
 *
 * Needed in two places: importing a workflow whose file can't be settled on its own (several H3 cores,
 * so the app can't tell which branch runs) and the workspace prompt that asks which mode such a file
 * is. Kept outside the workflow so it survives a restart and needs no rewrite of the user's file.
 */
object H3ModeOverrideStore {
    private const val PREFS = "h3_mode_overrides"

    fun load(context: Context): Map<String, H3Plan.Mode> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val out = mutableMapOf<String, H3Plan.Mode>()
        prefs.all.forEach { (key, value) ->
            val raw = value as? String ?: return@forEach
            runCatching { H3Plan.Mode.valueOf(raw) }.getOrNull()?.let { out[key] = it }
        }
        return out
    }

    fun save(context: Context, workflowId: String, mode: H3Plan.Mode) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(workflowId, mode.name).apply()
    }

    fun remove(context: Context, workflowId: String) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(workflowId).apply()
    }
}
