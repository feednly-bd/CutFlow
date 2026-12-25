package com.example.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.EditorTool
import com.example.model.SelectionTarget
import com.example.model.TimelineSection
import com.example.model.ToolbarSection
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.*
import com.example.viewmodel.ToolbarScrollMemory

/** One slot of the root toolbar: it either opens a toolbar section or a project tool (Canvas, Background). */
private data class RootItem(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val section: ToolbarSection? = null,
    val tool: EditorTool? = null
) { val tag: String get() = if (section != null) "section_${section.name.lowercase()}" else "tool_${tool!!.name.lowercase()}" }

/** Root toolbar, in the required order: Edit, Overlay, Audio, Text, Effects, Filters, Stickers, Canvas, Background. */
private val ROOT_ITEMS: List<RootItem> = listOf(
    RootItem("edit", "Edit", Icons.Outlined.Movie, section = ToolbarSection.MAIN),
    RootItem("overlay", "Overlay", Icons.Outlined.Layers, section = ToolbarSection.OVERLAY),
    RootItem("audio", "Audio", Icons.Outlined.MusicNote, section = ToolbarSection.AUDIO),
    RootItem("text", "Text", Icons.Rounded.Title, section = ToolbarSection.TEXT),
    RootItem("effects", "Effects", Icons.Outlined.AutoAwesome, section = ToolbarSection.EFFECT),
    RootItem("visualizer", "Visualizer", Icons.Outlined.GraphicEq, section = ToolbarSection.VISUALIZER),
    RootItem("filters", "Filters", Icons.Outlined.FilterVintage, section = ToolbarSection.FILTER),
    RootItem("stickers", "Stickers", Icons.Outlined.EmojiEmotions, section = ToolbarSection.STICKER),
    // Freeze (3 s still of the frame under the playhead) and Capture (canvas picture -> gallery) act at once.
    RootItem("freeze", "Freeze", Icons.Outlined.AcUnit, tool = EditorTool.FREEZE),
    RootItem("capture", "Capture", Icons.Outlined.CameraAlt, tool = EditorTool.CAPTURE),
    RootItem("canvas", "Canvas", Icons.Outlined.AspectRatio, tool = EditorTool.CANVAS),
    RootItem("background", "Background", Icons.Outlined.Wallpaper, tool = EditorTool.BACKGROUND)
)

/** What the toolbar is showing. Exactly one of these at a time, never a mix. */
sealed interface ToolbarMode {
    /** The section picker. */
    data object Root : ToolbarMode
    /** Only the tools of one timeline section (nothing selected). */
    data class Section(val section: ToolbarSection) : ToolbarMode
    /** Only the tools of the selected layer's type. */
    data class Layer(val selection: SelectionTarget) : ToolbarMode
}

/**
 * Which toolbar to show. A selected layer shows its own tools, except while Effects / Filters is open
 * (those keep their own toolbar). With nothing selected: the open section's tools, or the section picker.
 */
fun toolbarModeFor(selection: SelectionTarget, openSection: ToolbarSection?): ToolbarMode = when {
    openSection != null && openSection.ownsToolbarWhileSelected -> ToolbarMode.Section(openSection)
    selection !is SelectionTarget.None -> ToolbarMode.Layer(selection)
    openSection != null -> ToolbarMode.Section(openSection)
    else -> ToolbarMode.Root
}

/**
 * Where the "<" button leads, in ONE click. Returns (selection, openSection).
 *
 * A selected layer goes back to its section toolbar only when that toolbar
 * actually shows something (Audio's tools, Overlay/Text's centred "+").
 * The Edit (main timeline) and Stickers section toolbars contain nothing
 * but the "<" button itself, so landing there looked like the first click
 * only made the tools disappear and a second click was needed to go back.
 * Those sections are skipped: layer -> root directly.
 */
fun toolbarBackTarget(selection: SelectionTarget, openSection: ToolbarSection?): Pair<SelectionTarget, ToolbarSection?> =
    if (toolbarModeFor(selection, openSection) is ToolbarMode.Layer &&
        openSection != null &&
        openSection != ToolbarSection.MAIN &&
        openSection != ToolbarSection.STICKER
    ) SelectionTarget.None to openSection
    else SelectionTarget.None to null

/**
 * Which section stays open after the selection is cleared (tap outside the
 * timeline, tapping the selected item again, ...). The Edit (main timeline) and
 * Stickers section toolbars contain nothing but the "<" button, so staying in
 * them after deselecting left an EMPTY bottom toolbar instead of returning to
 * the previous (root) state. Those sections close to the root on deselect;
 * sections whose toolbar shows something (Audio tools, Overlay/Text "+",
 * Effects/Filters tools) stay open, as before.
 */
fun sectionAfterDeselect(openSection: ToolbarSection?): ToolbarSection? =
    if (openSection == ToolbarSection.MAIN || openSection == ToolbarSection.STICKER) null
    else openSection

/** The workspace as it must be DRAWN for the current selection. */
data class EffectiveWorkspace(
    val openSection: ToolbarSection?,
    val inMainWorkspace: Boolean,
    val section: TimelineSection
)

/**
 * Deselecting in Edit/Stickers returns to the root workspace. This must be
 * derived during composition, in the SAME frame as the deselection: the
 * state vars behind it are only synced afterwards (LaunchedEffect), and for
 * that one intermediate frame the empty Edit/Stickers toolbar vanished
 * entirely (height 0), the timeline expanded into its place and the
 * playhead jumped — then the root toolbar returned and everything jumped
 * back. Drawing from this derived value makes the transition atomic: the
 * root toolbar, the main workspace lanes and the playhead never move.
 */
fun effectiveWorkspace(
    selection: SelectionTarget,
    selectedEffectId: String?,
    openSection: ToolbarSection?,
    inMainWorkspace: Boolean,
    section: TimelineSection
): EffectiveWorkspace =
    if (selection is SelectionTarget.None && selectedEffectId == null &&
        openSection != null && sectionAfterDeselect(openSection) == null
    ) EffectiveWorkspace(null, true, TimelineSection.VIDEO)
    else EffectiveWorkspace(openSection, inMainWorkspace, section)

/**
 * The Edit (main timeline) and Stickers section toolbars held nothing but the
 * "<" button — an empty bar with no purpose. It is removed completely: in
 * those sections with nothing selected, NO bottom toolbar is shown at all.
 * Selecting a clip / sticker brings its tools up, deselecting returns to the
 * root toolbar (see sectionAfterDeselect), and system Back returns to root.
 */
/** The bottom toolbar slot is ALWAYS this tall (plus the navigation-bar inset),
 * in every mode and in every transient frame between modes: if the slot ever
 * collapsed to height 0, the timeline above it would expand into its place
 * for that frame and the playhead would jump / vanish / return. */
const val TOOLBAR_HEIGHT_DP = 66

fun isEmptySectionToolbar(mode: ToolbarMode): Boolean =
    mode is ToolbarMode.Section &&
        (mode.section == ToolbarSection.MAIN || mode.section == ToolbarSection.STICKER)

/** Which remembered scroll position a toolbar uses. Each toolbar scrolls on its own. */
fun toolbarScrollKey(mode: ToolbarMode): String = when (mode) {
    ToolbarMode.Root -> "root"
    is ToolbarMode.Section -> "section_${mode.section.name}"
    is ToolbarMode.Layer -> "layer_${mode.selection.layerType?.name}"
}

/** Label shown under a tool in the toolbar. The Audio section uses the short names Extract / Sounds / Record. */
private fun toolbarLabel(tool: EditorTool, mode: ToolbarMode, isRecording: Boolean): String = when {
    tool == EditorTool.RECORD -> if (isRecording) "Stop" else "Record"
    tool == EditorTool.EXTRACT_AUDIO && mode is ToolbarMode.Section -> "Extract"
    else -> tool.label
}

/** A toolbar option that acts on the selected effect (effects are selected by id, not through [SelectionTarget]). */
data class ToolbarAction(
    val tag: String,
    val label: String,
    val icon: ImageVector,
    val danger: Boolean = false,
    val onClick: () -> Unit
)

/** One icon + name slot. No highlight and no background: plain and clean. */
@Composable
private fun ToolbarSlot(
    icon: ImageVector,
    label: String,
    tag: String,
    tint: Color = StudioTextPrimary,
    labelColor: Color = StudioTextSecondary,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .widthIn(min = 60.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Contextual bottom toolbar. Every timeline has its OWN toolbar, nothing is shared between them:
 * - Root: the section picker (Edit, Overlay, Audio, Text, Effects, Filters, Stickers, Canvas, Background).
 * - Edit (main timeline): only "<" (straight back). Adding clips is the "+" at the end of the main timeline.
 * - Overlay / Text: "<" + one centered "+" with its name (no highlight, no background).
 * - Audio: "<" + Extract, Sounds, Record.
 * - Stickers: opens its own panel directly; the toolbar only has "<".
 * - Layer: "<" + ONLY the tools of the selected layer type.
 * - Selected effect: "<" + [effectActions], in this same bar with the same slots.
 */
@Composable
fun LayerToolbar(
    selection: SelectionTarget,
    openSection: ToolbarSection?,
    onBack: () -> Unit,
    onToolClick: (EditorTool) -> Unit,
    onSectionClick: (ToolbarSection) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    isRecording: Boolean = false,
    scrollMemory: ToolbarScrollMemory = remember { ToolbarScrollMemory() },
    effectActions: List<ToolbarAction>? = null
) {
    val mode = toolbarModeFor(selection, openSection)
    // The empty Edit/Stickers section toolbar shows no tools. It still RESERVES
    // the full toolbar height: returning nothing here made the slot height 0,
    // the timeline expanded into it for that frame and the toolbar/playhead
    // jumped. (The drawn workspace normally lands on the root toolbar in the
    // same frame as a deselect — see effectiveWorkspace — this reserved slot
    // is the guarantee for any other transient/stale state, e.g. a selected
    // effect id whose label no longer resolves.)
    if (effectActions == null && isEmptySectionToolbar(mode)) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .background(StudioSurface)
                .navigationBarsPadding()
                .height(TOOLBAR_HEIGHT_DP.dp)
                .testTag("toolbar_reserved_slot")
        )
        return
    }
    val tools: List<EditorTool> = when (mode) {
        ToolbarMode.Root -> emptyList()
        is ToolbarMode.Section -> mode.section.tools
        is ToolbarMode.Layer -> EditorTool.toolsFor(mode.selection.layerType)
    }
    val showBackButton = effectActions != null || mode !is ToolbarMode.Root
    val section = (mode as? ToolbarMode.Section)?.section
    val centeredAdd = section == ToolbarSection.OVERLAY || section == ToolbarSection.TEXT
    val centeredTools = section == ToolbarSection.AUDIO

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(StudioSurface)
            .navigationBarsPadding()
            .height(TOOLBAR_HEIGHT_DP.dp)
            .padding(horizontal = 8.dp)
    ) {
        when {
            effectActions != null -> LazyRow(
                state = scrollMemory.stateFor("effect"),
                modifier = Modifier.fillMaxSize().padding(start = 46.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 4.dp)
            ) {
                items(effectActions, key = { it.tag }) { a ->
                    ToolbarSlot(
                        icon = a.icon,
                        label = a.label,
                        tag = a.tag,
                        tint = if (a.danger) CoralDanger else StudioTextPrimary,
                        labelColor = if (a.danger) CoralDanger else StudioTextSecondary,
                        onClick = a.onClick
                    )
                }
            }
            // Overlay / Text: a single "+" with its name in the middle of the toolbar.
            centeredAdd && section != null -> Box(Modifier.align(Alignment.Center).fillMaxHeight()) {
                ToolbarSlot(
                    icon = Icons.Rounded.Add,
                    label = section.label,
                    tag = "toolbar_add_button",
                    onClick = onAdd
                )
            }
            // Audio: Extract, Sounds, Record in the middle.
            centeredTools -> Row(
                modifier = Modifier.align(Alignment.Center).fillMaxHeight(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tools.forEach { tool ->
                    val recording = tool == EditorTool.RECORD && isRecording
                    ToolbarSlot(
                        icon = if (recording) Icons.Rounded.Stop else iconForTool(tool),
                        label = toolbarLabel(tool, mode, isRecording),
                        tag = "tool_${tool.name.lowercase()}",
                        tint = if (recording) CoralDanger else StudioTextPrimary,
                        labelColor = if (recording) CoralDanger else StudioTextSecondary,
                        onClick = { onToolClick(tool) }
                    )
                }
            }
            else -> LazyRow(
                state = scrollMemory.stateFor(toolbarScrollKey(mode)),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = if (showBackButton) 46.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 4.dp)
            ) {
                if (mode is ToolbarMode.Root) {
                    // Freeze acts on a clip: with no clip selected it is not offered at all.
                    val clipSelected = selection is SelectionTarget.MainClip || selection is SelectionTarget.Pip
                    items(ROOT_ITEMS.filter { it.tool != EditorTool.FREEZE || clipSelected }, key = { it.key }) { item ->
                        ToolbarSlot(
                            icon = item.icon,
                            label = item.label,
                            tag = item.tag,
                            onClick = {
                                item.section?.let(onSectionClick)
                                item.tool?.let(onToolClick)
                            }
                        )
                    }
                }
                items(tools, key = { it.name }) { tool ->
                    val isDanger = tool == EditorTool.DELETE
                    ToolbarSlot(
                        icon = iconForTool(tool),
                        label = toolbarLabel(tool, mode, isRecording),
                        tag = "tool_${tool.name.lowercase()}",
                        tint = if (isDanger) CoralDanger else StudioTextPrimary,
                        labelColor = if (isDanger) CoralDanger else StudioTextSecondary,
                        onClick = { onToolClick(tool) }
                    )
                }
            }
        }

        // chevron_left: always the far-left item, goes straight back (no extra options).
        if (showBackButton) {
            Surface(
                onClick = onBack,
                shape = RoundedCornerShape(10.dp),
                color = StudioPanelElevated,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(42.dp)
                    .height(48.dp)
                    .testTag("toolbar_back_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowLeft, // chevron_left
                        contentDescription = "Back",
                        tint = StudioTextPrimary
                    )
                }
            }
        }
    }
}

fun iconForTool(tool: EditorTool): ImageVector = when (tool) {
    EditorTool.CANVAS -> Icons.Outlined.AspectRatio
    EditorTool.AUDIO -> Icons.Outlined.MusicNote
    EditorTool.TEXT -> Icons.Rounded.Title
    EditorTool.STICKER -> Icons.Outlined.EmojiEmotions
    EditorTool.PIP -> Icons.Outlined.Layers
    EditorTool.EFFECT -> Icons.Outlined.AutoAwesome
    EditorTool.VISUALIZER -> Icons.Outlined.GraphicEq
    EditorTool.FILTER -> Icons.Outlined.FilterVintage
    EditorTool.BACKGROUND -> Icons.Outlined.Wallpaper
    EditorTool.CAPTURE -> Icons.Outlined.CameraAlt
    EditorTool.EDIT_TEXT -> Icons.Outlined.Edit
    EditorTool.TEXT_STYLE -> Icons.Outlined.FormatBold
    EditorTool.TEXT_SHADOW -> Icons.Outlined.FilterNone
    EditorTool.TEXT_BACKGROUND -> Icons.Outlined.FormatColorFill
    EditorTool.TEXT_EFFECT -> Icons.Outlined.Bolt
    EditorTool.EFFECT_ANIMATIONS -> Icons.Outlined.Animation
    EditorTool.TEXT_TEMPLATE -> Icons.Outlined.AutoAwesome
    EditorTool.TEXT_ALIGN -> Icons.Outlined.FormatAlignCenter
    EditorTool.TEXT_FONT -> Icons.Outlined.FontDownload
    EditorTool.TEXT_TRACKING -> Icons.Outlined.MyLocation
    EditorTool.CHANGE_STICKER -> Icons.Outlined.Style
    EditorTool.SPLIT -> Icons.Rounded.ContentCut
    EditorTool.PRECUT -> Icons.Outlined.ContentCut
    EditorTool.COVER -> Icons.Outlined.Image
    EditorTool.VOLUME -> Icons.AutoMirrored.Rounded.VolumeUp
    EditorTool.SPEED -> Icons.Outlined.Speed
    EditorTool.ANIMATION -> Icons.Outlined.Animation
    EditorTool.TRANSITION -> Icons.Outlined.Transform
    EditorTool.ENHANCE -> Icons.Outlined.Tune
    EditorTool.STABILIZER -> Icons.Outlined.Vibration
    EditorTool.CROP -> Icons.Outlined.Crop
    EditorTool.ROTATE -> Icons.Outlined.RotateRight
    EditorTool.OPACITY -> Icons.Outlined.Opacity
    EditorTool.BLEND -> Icons.Outlined.InvertColors
    EditorTool.FIT_FILL -> Icons.Outlined.FitScreen
    EditorTool.CUTOUT -> Icons.Outlined.PersonRemove
    EditorTool.MASK -> Icons.Outlined.Contrast
    EditorTool.SWITCH -> Icons.Outlined.SwapHoriz
    EditorTool.REPLACE -> Icons.Outlined.SwapCalls
    EditorTool.DUPLICATE -> Icons.Outlined.ContentCopy
    EditorTool.COPY -> Icons.Outlined.LibraryAdd
    EditorTool.KEYFRAME -> Icons.Outlined.Timeline
    EditorTool.FREEZE -> Icons.Outlined.AcUnit
    EditorTool.REVERSE -> Icons.Outlined.Replay
    EditorTool.VOICE_ENHANCE -> Icons.Outlined.GraphicEq
    EditorTool.VOICE_EFFECT -> Icons.Outlined.RecordVoiceOver
    EditorTool.DELETE -> Icons.Outlined.DeleteOutline
    EditorTool.TRANSFORM -> Icons.Outlined.OpenWith
    EditorTool.AUTO_REFRAME -> Icons.Outlined.CropFree
    EditorTool.EXTRACT_AUDIO -> Icons.Outlined.LibraryMusic
    EditorTool.ISOLATE_VOICE -> Icons.Outlined.Mic
    EditorTool.REDUCE_NOISE -> Icons.Outlined.MicOff
    EditorTool.SOUNDS -> Icons.Outlined.MusicNote
    EditorTool.RECORD -> Icons.Rounded.Mic
    EditorTool.EDIT_AUDIO -> Icons.Outlined.GraphicEq
}

fun iconForSection(section: TimelineSection): ImageVector = when (section) {
    TimelineSection.VIDEO -> Icons.Outlined.Movie
    TimelineSection.OVERLAY -> Icons.Outlined.Layers
    TimelineSection.AUDIO -> Icons.Outlined.MusicNote
    TimelineSection.TEXT -> Icons.Rounded.Title
    TimelineSection.STICKER -> Icons.Outlined.EmojiEmotions
    TimelineSection.EFFECT -> Icons.Outlined.AutoAwesome
    TimelineSection.FILTER -> Icons.Outlined.FilterVintage
    TimelineSection.VISUALIZER -> Icons.Outlined.GraphicEq
}
