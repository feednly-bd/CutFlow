package com.example.templates

import com.example.model.EditorProject
import com.example.model.VideoEffectPreset
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** One media slot of a template: how long it runs on the timeline and what kind of media it expects. */
@Serializable
data class TemplateSlot(
    val ms: Long = 0L,
    val video: Boolean = true,
    val overlay: Boolean = false,
    /** true = Disabled: the user cannot replace it, its media is stored inside the template itself. */
    val locked: Boolean = false
)

/** How many of everything the creator used (built by the server from the stored edit structure). */
@Serializable
data class TemplateCounts(
    val clips: Int = 0,
    val overlays: Int = 0,
    val texts: Int = 0,
    val stickers: Int = 0,
    val audioTracks: Int = 0,
    val animations: Int = 0,
    val transitions: Int = 0,
    val effects: Int = 0,
    val effectLayers: Int = 0,
    val detailRegions: Int = 0,
    val keyframes: Int = 0,
    /** Clip slots the creator set to Disabled (fixed, shipped inside the template). */
    val lockedClips: Int = 0
)

/** One effect that is used in the template and how many times. [name] is a [VideoEffectPreset] name. */
@Serializable
data class TemplateEffectUse(val name: String, val count: Int = 1) {
    val label: String get() = runCatching { VideoEffectPreset.valueOf(name).label }.getOrDefault(name)
}

/**
 * Everything known about HOW the exported video was edited, stored as data next to the MP4: totals, the effects
 * used, and (only in the single-template response) [elements], one entry per clip / overlay / text / sticker /
 * effect / music track with its position, timing and settings.
 */
@Serializable
data class TemplateEditInfo(
    val counts: TemplateCounts = TemplateCounts(),
    val effects: List<TemplateEffectUse> = emptyList(),
    val elements: List<JsonObject> = emptyList()
) {
    val isEmpty: Boolean get() = counts.clips == 0

    /** e.g. "2 overlays · 3 effects · 4 animations"; parts that are zero are left out. */
    fun summaryLine(): String = buildList {
        fun add(n: Int, one: String, many: String) { if (n > 0) add("$n ${if (n == 1) one else many}") }
        add(counts.overlays, "overlay", "overlays")
        add(counts.texts, "text", "texts")
        add(counts.effects, "effect", "effects")
        add(counts.animations, "animation", "animations")
    }.joinToString(" · ")
}

/** One entry of the template feed (loaded from the Cloudflare D1 database). */
@Serializable
data class TemplateSummary(
    val id: String,
    val title: String,
    val description: String = "",
    val authorName: String = "",
    val authorPicture: String? = null,
    /** Stable author id for follow state; empty on templates published before it was sent. */
    val authorId: String = "",
    /** Only true when the server marks the author verified; never assumed by the app. */
    val authorVerified: Boolean = false,
    val aspect: String = "9:16",
    val durationMs: Long = 0L,
    val slotCount: Int = 1,
    val uses: Int = 0,
    // Social counts from the server (0 on older servers / templates without any yet).
    val likes: Int = 0,
    val comments: Int = 0,
    val saves: Int = 0,
    val shares: Int = 0,
    /** The signed-in viewer's own state, as the server knows it. */
    val likedByMe: Boolean = false,
    val savedByMe: Boolean = false,
    val followingAuthor: Boolean = false,
    val videoUrl: String,
    val thumbUrl: String? = null,
    val mine: Boolean = false,
    /** Pixel size of the creator's exported video: the feed shows it with exactly this shape. */
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    /** One entry per clip slot, in the order they are filled (main clips first, then overlays). */
    val slots: List<TemplateSlot> = emptyList(),
    /** How the video was edited (totals + effects); empty for templates published before this existed. */
    val info: TemplateEditInfo = TemplateEditInfo()
)

@Serializable
data class FeedPage(
    val items: List<TemplateSummary> = emptyList(),
    val nextCursor: String? = null
)

data class FeedState(
    val items: List<TemplateSummary> = emptyList(),
    val loading: Boolean = false,
    val loadedOnce: Boolean = false,
    val endReached: Boolean = false,
    val error: String? = null
)

data class UploadState(
    val active: Boolean = false,
    val stage: String = "",
    val progress: Float = 0f,
    val error: String? = null,
    val finished: Boolean = false
)

/** A media file that has to travel with the template (a Disabled clip, a sticker picture, a picture background). */
data class TemplateAsset(val index: Int, val source: String)

/**
 * State of the publish dialog. The template file itself is built when Publish is tapped, because it depends on which
 * clips the creator left Enabled in "Add Media Slots".
 */
data class PendingTemplateFile(
    val building: Boolean = true,
    val file: java.io.File? = null,
    val project: EditorProject? = null,
    val error: String? = null,
    /** One entry per clip slot (main clips first, then overlays): true = Enabled (users replace it), false = Disabled. */
    val enabled: List<Boolean> = emptyList(),
    /** What the system chose by itself: every overlay that uses a Blend effect is Disabled. */
    val autoEnabled: List<Boolean> = emptyList()
) {
    val ready: Boolean get() = !building && project != null && error == null
}

/** The template downloaded for the clip picker: summary + its template file's content, ready to be filled. */
data class PreparedTemplate(
    val item: TemplateSummary,
    val recipe: EditorProject,
    val slots: List<TemplateSlot>
) {
    /** Slots the user fills (Enabled ones), in fill order. Disabled slots come from the template itself. */
    val userSlots: List<TemplateSlot> get() = slots.filter { !it.locked }
    /** Index (in [slots]) of every Enabled slot, in the same order as [userSlots]. */
    val userSlotIndexes: List<Int> get() = slots.indices.filter { !slots[it].locked }
}

/** One picked media for a slot of a template. */
data class SlotPick(val uri: android.net.Uri, val isVideo: Boolean, val durationMs: Long = 0L)

/** One comment on a template (from the server, or written on this device before it syncs). */
@Serializable
data class TemplateComment(
    val id: String,
    val authorName: String = "",
    val body: String = "",
    val createdAt: Long = 0L
)
