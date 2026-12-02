package sh.hnet.comfychair.workflow

import androidx.annotation.StringRes
import sh.hnet.comfychair.R
import sh.hnet.comfychair.WorkflowType

/**
 * What an import dialog offers as "workflow type".
 *
 * The six ordinary types are unchanged. The four H3 entries exist because an H3 file cannot be placed by
 * its type alone: the same file may run as text-to-video, image-to-video, first/last frame or reference,
 * and the app otherwise has to guess from the graph. Choosing one says which branch is meant, and puts
 * the workflow in the H3 library.
 */
enum class ImportTarget(
    val type: WorkflowType,
    /** Set on H3 entries only; null for the ordinary six. */
    val h3Mode: H3WorkflowAdapter.Mode?,
    @StringRes val labelRes: Int
) {
    TTI(WorkflowType.TTI, null, R.string.workflow_section_tti),
    ITI_INPAINTING(WorkflowType.ITI_INPAINTING, null, R.string.workflow_section_iti_inpainting),
    ITI_EDITING(WorkflowType.ITI_EDITING, null, R.string.workflow_section_iti_editing),
    TTV(WorkflowType.TTV, null, R.string.workflow_section_ttv),
    ITV(WorkflowType.ITV, null, R.string.workflow_section_itv),
    V2V(WorkflowType.V2V, null, R.string.workflow_section_v2v),
    H3_FRAMES(WorkflowType.TTV, H3WorkflowAdapter.Mode.T2V, R.string.import_type_h3_frames),
    H3_R2V(WorkflowType.ITV, H3WorkflowAdapter.Mode.R2V, R.string.import_type_h3_r2v);

    val isH3: Boolean get() = h3Mode != null

    companion object {
        /** Dropdown order: the ordinary six, then the H3 two. */
        val all: List<ImportTarget> = entries.toList()

        /** The H3 entry a recognised mode means, or null when the file isn't H3. */
        fun ofMode(mode: H3WorkflowAdapter.Mode?): ImportTarget? = when (mode) {
            H3WorkflowAdapter.Mode.R2V -> H3_R2V
            H3WorkflowAdapter.Mode.T2V,
            H3WorkflowAdapter.Mode.I2V,
            H3WorkflowAdapter.Mode.FL2V -> H3_FRAMES
            else -> null
        }

        /** The plain entry for a generation type (no H3). */
        fun ofType(type: WorkflowType): ImportTarget? =
            all.firstOrNull { it.h3Mode == null && it.type == type }
    }
}
