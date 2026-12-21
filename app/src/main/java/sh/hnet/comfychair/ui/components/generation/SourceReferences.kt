package sh.hnet.comfychair.ui.components.generation

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import sh.hnet.comfychair.R
import sh.hnet.comfychair.ui.components.StripItemBounds
import sh.hnet.comfychair.ui.components.centeringDelta
import sh.hnet.comfychair.ui.components.mediaOrigin
import sh.hnet.comfychair.ui.components.shared.TooltipIconButton
import sh.hnet.comfychair.ui.components.thumbnailRing
import sh.hnet.comfychair.viewmodel.ReferenceImage

private val RefStripHeight = 64.dp
private val RefThumbSize = 44.dp
private val RefThumbGap = 6.dp
private val RefThumbCorner = 10.dp
private val RefThumbShape = RoundedCornerShape(RefThumbCorner)
private val RefMinHeightForStrip = 216.dp

/** What can be done with the references of an Editing workflow; indexes count the references from 0. */
class ReferenceActions(
    val onAdd: () -> Unit,
    val onReplace: (index: Int) -> Unit,
    val onRemove: (index: Int) -> Unit,
    val onMove: (index: Int, by: Int) -> Unit
)

/**
 * The source of an Editing workflow with its reference images, shown as the results of a job are: a pager with the
 * source first and the references after it in the order they fill the workflow's slots, a page counter, and a strip of
 * numbered thumbnails under it (1 the source, as the model numbers the images) ending with an add button while the
 * workflow takes another reference. The tools follow the page shown: the source's ([sourceTools]) or the reference's
 * (move earlier or later, replace, remove).
 *
 * Only the small thumbnails stay in memory; a reference's full image is read through [loadReference] when its page is
 * shown and handed to [onOpen] when it is tapped.
 *
 * @param pagerState Page 0 the source, then the references; kept by the screen, which also scrolls it when one is added
 * @param showTools False while the source and the result swap
 * @param originKey The pager's place for the viewer's flight (the strip stays where it is)
 * @param onOpen Opens the viewer on the full image of the page tapped
 * @param source The source page (the image, or the picker without one)
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SourceWithReferences(
    pagerState: PagerState,
    sourceImage: Bitmap?,
    references: List<ReferenceImage>,
    canAdd: Boolean,
    showTools: Boolean,
    actions: ReferenceActions,
    originKey: String,
    loadReference: suspend (index: Int) -> Bitmap?,
    onPickSource: () -> Unit,
    onOpen: (Bitmap) -> Unit,
    sourceTools: @Composable BoxScope.() -> Unit,
    source: @Composable BoxScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val current = pagerState.currentPage
    val sourceThumb = remember(sourceImage) { sourceImage?.asImageBitmap() }
    val thumbs = remember(references) { references.map { it.thumbnail.asImageBitmap() } }
    val openLabel = stringResource(R.string.content_description_open_in_viewer)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val showStrip = showTools && maxHeight >= RefMinHeightForStrip
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 0,
                    userScrollEnabled = references.isNotEmpty(),
                    modifier = Modifier.fillMaxSize().mediaOrigin(originKey, corner = 28.dp)
                ) { page ->
                    if (page == 0) {
                        Box(Modifier.fillMaxSize()) { source() }
                    } else {
                        val reference = references.getOrNull(page - 1)
                        ReferencePage(
                            index = page - 1,
                            key = reference?.token ?: page,
                            load = loadReference,
                            description = stringResource(R.string.content_description_reference_image_n, page),
                            onClickLabel = openLabel,
                            onOpen = onOpen
                        )
                    }
                }
                if (showTools && references.isNotEmpty()) {
                    PageCounter(current, references.size + 1, Modifier.align(Alignment.TopCenter).padding(12.dp))
                }
                if (showTools) {
                    val shown = current.coerceAtMost(references.size)
                    if (shown == 0) {
                        Box(Modifier.fillMaxSize()) { sourceTools() }
                    } else {
                        ReferenceToolbar(shown - 1, references.size, actions) { pagerState.currentPage - 1 }
                    }
                }
            }

            AnimatedVisibility(
                visible = showStrip,
                enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec(), expandFrom = Alignment.Bottom) +
                        fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec(), shrinkTowards = Alignment.Bottom) +
                        fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())
            ) {
                ReferenceStrip(
                    current = current,
                    sourceThumb = sourceThumb,
                    thumbs = thumbs,
                    keys = references.map { it.token },
                    canAdd = canAdd,
                    enabled = showTools,
                    onSourceClick = { if (sourceThumb == null) onPickSource() else scope.launch { pagerState.animateScrollToPage(0) } },
                    onSelect = { page -> scope.launch { pagerState.animateScrollToPage(page) } },
                    onAdd = actions.onAdd
                )
            }
        }
    }
}

@Composable
private fun ReferencePage(
    index: Int,
    key: Any,
    load: suspend (Int) -> Bitmap?,
    description: String,
    onClickLabel: String,
    onOpen: (Bitmap) -> Unit
) {
    val image by produceState<Bitmap?>(null, index, key) { value = load(index) }
    val shown = image
    Box(
        Modifier
            .fillMaxSize()
            .clickable(enabled = shown != null, onClickLabel = onClickLabel) { shown?.let(onOpen) },
        contentAlignment = Alignment.Center
    ) {
        if (shown != null) {
            Image(
                bitmap = shown.asImageBitmap(),
                contentDescription = description,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Image,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
    }
}

@Composable
private fun PageCounter(current: Int, count: Int, modifier: Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = CircleShape,
        modifier = modifier
    ) {
        Box(Modifier.height(28.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.label_result_counter, current + 1, count),
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

/**
 * Numbered thumbnails of the source and the references along the bottom edge: 1 the source, 2 on for the references,
 * then the add button while the workflow takes another.
 */
@Composable
private fun ReferenceStrip(
    current: Int,
    sourceThumb: ImageBitmap?,
    thumbs: List<ImageBitmap>,
    keys: List<Any>,
    canAdd: Boolean,
    enabled: Boolean,
    onSourceClick: () -> Unit,
    onSelect: (page: Int) -> Unit,
    onAdd: () -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(current) { listState.centerPage(current) }

    Box(
        Modifier
            .fillMaxWidth()
            .height(RefStripHeight)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .alpha(if (enabled) 1f else 0.38f)
    ) {
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = RefThumbGap),
            horizontalArrangement = Arrangement.spacedBy(RefThumbGap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            userScrollEnabled = enabled,
            modifier = Modifier.fillMaxSize().selectableGroup()
        ) {
            item(key = "source") {
                NumberedThumbnail(
                    image = sourceThumb,
                    number = 1,
                    selected = current == 0,
                    enabled = enabled,
                    description = stringResource(R.string.content_description_source_image),
                    placeholderIcon = Icons.Default.AddPhotoAlternate,
                    onClick = onSourceClick
                )
            }
            // By place: the same picture may be added twice
            itemsIndexed(thumbs, key = { i, _ -> "reference $i" }) { i, image ->
                NumberedThumbnail(
                    image = image,
                    number = i + 2,
                    selected = current == i + 1,
                    enabled = enabled,
                    description = stringResource(R.string.content_description_reference_image_n, i + 1),
                    placeholderIcon = Icons.Default.Image,
                    onClick = { onSelect(i + 1) }
                )
            }
            if (canAdd) {
                item(key = "add") {
                    NumberedThumbnail(
                        image = null,
                        number = null,
                        selected = false,
                        enabled = enabled,
                        description = stringResource(R.string.content_description_add_reference, thumbs.size + 1),
                        placeholderIcon = Icons.Default.Add,
                        onClick = onAdd
                    )
                }
            }
        }
    }
}

/** A thumbnail of the strip with the image's number in the prompt (1 the source, 2 on the references). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NumberedThumbnail(
    image: ImageBitmap?,
    number: Int?,
    selected: Boolean,
    enabled: Boolean,
    description: String,
    placeholderIcon: ImageVector,
    onClick: () -> Unit
) {
    val ringWidth by animateDpAsState(if (selected) 2.dp else 0.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "refRing")
    Box(
        Modifier
            .size(RefThumbSize)
            .thumbnailRing(RefThumbCorner, MaterialTheme.colorScheme.onSurface) { ringWidth }
            .clip(RefThumbShape)
            .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        if (image != null) {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    placeholderIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        if (number != null) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.align(Alignment.BottomStart).padding(3.dp)
            ) {
                Text(
                    text = number.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }
}

/** Tools for the reference shown: move it earlier or later among the references, replace it, remove it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BoxScope.ReferenceToolbar(index: Int, count: Int, actions: ReferenceActions, shown: () -> Int) {
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
        // As the source toolbar
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
            toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        // The place acted on is the one on screen when tapped, not the one drawn: a tap may come before a move shows
        TooltipIconButton(
            Icons.Rounded.ChevronLeft,
            stringResource(R.string.content_description_move_reference_left),
            { actions.onMove(shown(), -1) },
            enabled = index > 0
        )
        TooltipIconButton(
            Icons.Rounded.ChevronRight,
            stringResource(R.string.content_description_move_reference_right),
            { actions.onMove(shown(), 1) },
            enabled = index < count - 1
        )
        TooltipIconButton(
            Icons.Rounded.AddPhotoAlternate,
            stringResource(R.string.content_description_replace_reference),
            { actions.onReplace(shown()) }
        )
        TooltipIconButton(
            Icons.Rounded.HideImage,
            stringResource(R.string.content_description_remove_reference),
            { actions.onRemove(shown()) }
        )
    }
}

/** Scroll that puts the middle of a strip item in the middle of the viewport (the list clamps it at both ends). */
private suspend fun LazyListState.centerPage(index: Int) {
    if (index !in 0 until layoutInfo.totalItemsCount) return
    fun bounds() = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.let { StripItemBounds(it.offset, it.size) }
    val item = bounds() ?: run {
        scrollToItem(index)
        bounds()
    } ?: return
    val info = layoutInfo
    animateScrollBy(centeringDelta(item, info.viewportStartOffset, info.viewportEndOffset).toFloat())
}
