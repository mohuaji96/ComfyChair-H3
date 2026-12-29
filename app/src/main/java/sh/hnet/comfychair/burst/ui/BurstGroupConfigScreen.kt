package sh.hnet.comfychair.burst.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.hnet.comfychair.R
import sh.hnet.comfychair.WorkflowManager
import sh.hnet.comfychair.burst.model.BurstChapter
import sh.hnet.comfychair.burst.model.BurstGroupConfig
import sh.hnet.comfychair.burst.model.BurstProject
import sh.hnet.comfychair.burst.model.BurstSeries
import sh.hnet.comfychair.burst.storage.BurstProjectStore

/**
 * 配置页借编辑器画配置区块时带上的说明与回调。
 *
 * 编辑器本身不知道剧集和章节：它只把这份配置当成一个没有分段的项目来改，改完交给 [onChange]。
 */
class BurstGroupConfigMode(
    val title: String,
    val paramsTitle: String,
    val paramsSubtitle: String,
    val loraTitle: String,
    val assetsTitle: String,
    val assetsSubtitle: String,
    val assetsHelp: String,
    /** 章节整体跟随剧集：只显示剧集当前值摘要与素材、音频，其余配置锁住。 */
    val locked: Boolean = false,
    val header: (@Composable () -> Unit)? = null,
    val lockedSummary: (@Composable () -> Unit)? = null,
    val onChange: (BurstProject) -> Unit
)

/**
 * 剧集 / 章节配置整页：直接复用项目编辑器的配置区块，不另做一套界面。
 *
 * - 剧集配置：工作流、默认参数、模型与 LoRA、高级参数、公共素材、公共音频。
 * - 章节配置：顶部一个「跟随剧集配置」总开关；开着时其余配置显示剧集当前值，素材与音频仍可追加；
 *   关掉后就是同一套配置区块，改动成为本章的覆盖。
 */
@Composable
fun BurstGroupConfigScreen(
    series: BurstSeries,
    chapter: BurstChapter?,
    store: BurstProjectStore,
    onBack: () -> Unit,
    onSaveSeries: (BurstSeries) -> Unit,
    onSaveChapter: (BurstSeries, BurstChapter) -> Unit
) {
    if (chapter == null) {
        SeriesGroupConfig(series, store, onBack, onSaveSeries)
    } else {
        ChapterGroupConfig(series, chapter, store, onBack, onSaveChapter)
    }
}

@Composable
private fun SeriesGroupConfig(
    series: BurstSeries,
    store: BurstProjectStore,
    onBack: () -> Unit,
    onSaveSeries: (BurstSeries) -> Unit
) {
    val seriesState = rememberUpdatedState(series)
    val initial = remember(series.id) { BurstGroupConfig.projectOf(series) }
    val name = series.name.ifBlank { stringResource(R.string.h3_burst_series_section) }
    BurstProjectEditorScreen(
        initialProject = initial,
        store = store,
        onBack = onBack,
        onRegisterExitRequest = {},
        onSubmitProject = {},
        groupConfig = BurstGroupConfigMode(
            title = stringResource(R.string.h3_burst_config_series_title, name),
            paramsTitle = stringResource(R.string.h3_burst_cfg_params_title_series),
            paramsSubtitle = stringResource(R.string.h3_burst_cfg_params_sub_series),
            loraTitle = stringResource(R.string.h3_burst_cfg_lora_series),
            assetsTitle = stringResource(R.string.h3_burst_cfg_assets_title_series),
            assetsSubtitle = stringResource(R.string.h3_burst_cfg_assets_sub_series),
            assetsHelp = stringResource(R.string.h3_burst_cfg_assets_help_series),
            onChange = { updated ->
                onSaveSeries(BurstGroupConfig.applyToSeries(seriesState.value, updated))
            }
        )
    )
}

@Composable
private fun ChapterGroupConfig(
    series: BurstSeries,
    chapter: BurstChapter,
    store: BurstProjectStore,
    onBack: () -> Unit,
    onSaveChapter: (BurstSeries, BurstChapter) -> Unit
) {
    val seriesState = rememberUpdatedState(series)
    val chapterId = chapter.id
    val current = series.chapters.firstOrNull { it.id == chapterId } ?: chapter
    val chapterState = rememberUpdatedState(current)
    var follow by remember(series.id, chapterId) { mutableStateOf(BurstGroupConfig.isFollowingSeries(current)) }

    val seriesName = series.name.ifBlank { stringResource(R.string.h3_burst_series_section) }
    val chapterName = current.name.ifBlank { stringResource(R.string.h3_burst_chapter_name) }

    val header: @Composable () -> Unit = {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.h3_burst_cfg_follow_series),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.h3_burst_cfg_follow_series_sub),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = follow,
                    onCheckedChange = { checked ->
                        if (checked) {
                            onSaveChapter(seriesState.value, BurstGroupConfig.follow(chapterState.value))
                            follow = true
                        } else {
                            onSaveChapter(seriesState.value, BurstGroupConfig.unfollow(seriesState.value, chapterState.value))
                            follow = false
                        }
                    }
                )
            }
        }
    }

    val lockedSummary: @Composable () -> Unit = {
        SeriesValuesSummary(series, seriesName)
    }

    key(series.id, chapterId, follow) {
        val initial = remember {
            if (follow) BurstGroupConfig.followingProjectOf(seriesState.value, chapterState.value)
            else BurstGroupConfig.projectOf(seriesState.value, chapterState.value)
        }
        BurstProjectEditorScreen(
            initialProject = initial,
            store = store,
            onBack = onBack,
            onRegisterExitRequest = {},
            onSubmitProject = {},
            groupConfig = BurstGroupConfigMode(
                title = stringResource(R.string.h3_burst_config_chapter_title, chapterName),
                paramsTitle = stringResource(R.string.h3_burst_cfg_params_title_chapter),
                paramsSubtitle = stringResource(R.string.h3_burst_cfg_params_sub_chapter),
                loraTitle = stringResource(R.string.h3_burst_cfg_lora_chapter),
                assetsTitle = stringResource(R.string.h3_burst_cfg_assets_title_chapter),
                assetsSubtitle = stringResource(R.string.h3_burst_cfg_assets_sub_chapter),
                assetsHelp = stringResource(R.string.h3_burst_cfg_assets_help_chapter),
                locked = follow,
                header = header,
                lockedSummary = if (follow) lockedSummary else null,
                onChange = { updated ->
                    if (follow) {
                        onSaveChapter(
                            seriesState.value,
                            BurstGroupConfig.applyAssetsToChapter(chapterState.value, updated)
                        )
                    } else {
                        onSaveChapter(
                            seriesState.value,
                            BurstGroupConfig.applyToChapter(chapterState.value, updated)
                        )
                    }
                }
            )
        )
    }
}

/** 章节跟随剧集时，把剧集当前生效的那套配置摊开给用户看。 */
@Composable
private fun SeriesValuesSummary(series: BurstSeries, seriesName: String) {
    val workflowName = WorkflowManager.getWorkflowById(series.workflowId)?.name
        ?: stringResource(R.string.h3_burst_no_workflow)
    val params = series.defaultParams
    val loraText = if (series.loras.isEmpty()) {
        stringResource(R.string.h3_burst_cfg_models_default)
    } else {
        series.loras.joinToString("、") { it.modelName.ifBlank { "—" } }
    }
    val extrasText = if (series.extras.isEmpty()) {
        stringResource(R.string.h3_burst_cfg_models_default)
    } else {
        stringResource(R.string.h3_burst_cfg_extras_count, series.extras.size)
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = stringResource(R.string.h3_burst_cfg_locked_hint, seriesName),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp
            )
            Spacer(Modifier.height(10.dp))
            SummaryRow(stringResource(R.string.h3_burst_cfg_locked_workflow), workflowName)
            SummaryRow(
                stringResource(R.string.h3_burst_cfg_locked_params),
                stringResource(
                    R.string.h3_burst_cfg_params_summary,
                    params.durationSeconds,
                    params.steps,
                    params.aspect,
                    params.resolution
                )
            )
            SummaryRow(stringResource(R.string.h3_burst_cfg_locked_models), loraText)
            SummaryRow(stringResource(R.string.h3_burst_cfg_locked_extras), extrasText)
            SummaryRow(
                stringResource(R.string.h3_burst_cfg_locked_assets),
                stringResource(R.string.h3_burst_cfg_assets_count, series.publicAssetIds.size)
            )
            SummaryRow(
                stringResource(R.string.h3_burst_cfg_locked_audios),
                stringResource(R.string.h3_burst_cfg_audios_count, series.publicAudioIds.size)
            )
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(96.dp)
            )
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            thickness = 0.5.dp
        )
    }
}
