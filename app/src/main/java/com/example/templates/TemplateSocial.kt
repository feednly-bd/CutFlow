package com.example.templates

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

/**
 * Social state of the template feed (like / save / follow / share / comments).
 *
 * The server counts are the shared truth when the Worker has the social endpoints; this device also
 * keeps the viewer's own choices so every button works for guests, offline, and before the Worker is
 * redeployed. A local choice only ever adjusts the displayed count by the difference from what the
 * server already knows about this viewer, so nothing is counted twice after a sync + refresh.
 */

/** A comment written on this device. [synced] = the server accepted it. */
@Serializable
data class LocalTemplateComment(
    val id: String,
    val authorName: String = "",
    val body: String = "",
    val createdAt: Long = 0L,
    val synced: Boolean = false
)

/** This device's choices for one template. null = no local choice, use the server's flag. */
@Serializable
data class TemplateSocialState(
    val liked: Boolean? = null,
    val saved: Boolean? = null,
    /** Shares made from this device since the server count was [shareBase]. */
    val extraShares: Int = 0,
    val shareBase: Int = 0,
    val localComments: List<LocalTemplateComment> = emptyList()
)

/**
 * Feed count formatting, as in the reference design: 175, 1,141, 18.4K, 1.2M.
 * Below 10,000 the exact grouped number is shown; from 10,000 up, one decimal compact.
 */
fun formatTemplateCount(n: Int): String {
    val v = n.coerceAtLeast(0)
    return when {
        v >= 1_000_000 -> compact(v / 1_000_000f, "M")
        v >= 10_000 -> compact(v / 1_000f, "K")
        else -> String.format(Locale.US, "%,d", v)
    }
}

private fun compact(v: Float, suffix: String): String {
    val s = String.format(Locale.US, "%.1f", v)
    return (if (s.endsWith(".0")) s.dropLast(2) else s) + suffix
}

/**
 * Displayed count for a toggle (like/save): the server count already includes this viewer when
 * [serverFlag] is true, so only the difference made by the local choice is added or removed.
 */
fun toggledCount(serverCount: Int, serverFlag: Boolean, localFlag: Boolean?): Int {
    val mine = localFlag ?: serverFlag
    val delta = (if (mine) 1 else 0) - (if (serverFlag) 1 else 0)
    return (serverCount + delta).coerceAtLeast(0)
}

/** Displayed share count: never below what this device already shared on top of [TemplateSocialState.shareBase]. */
fun shareCount(serverShares: Int, state: TemplateSocialState?): Int =
    maxOf(serverShares, (state?.shareBase ?: 0) + (state?.extraShares ?: 0)).coerceAtLeast(0)

/**
 * Comments to show: the server list plus this device's comments the server list does not contain yet.
 * Once the server list has loaded, a synced local comment is represented by the server copy.
 */
fun mergedComments(
    server: List<TemplateComment>,
    local: List<LocalTemplateComment>,
    serverLoaded: Boolean
): List<TemplateComment> {
    val serverIds = server.map { it.id }.toSet()
    val extra = local.filter { c ->
        c.id !in serverIds && !(serverLoaded && c.synced)
    }.map { TemplateComment(it.id, it.authorName, it.body, it.createdAt) }
    return (server + extra).sortedBy { it.createdAt }
}

/** How many local comments are not yet inside the server's comment count. */
fun localCommentDelta(
    server: List<TemplateComment>,
    local: List<LocalTemplateComment>,
    serverLoaded: Boolean
): Int {
    val serverIds = server.map { it.id }.toSet()
    return local.count { c -> c.id !in serverIds && !(serverLoaded && c.synced) && !c.synced }
}

/** Author key for follow state: the stable id when the server sends it, else the display name. */
fun authorKeyOf(item: TemplateSummary): String =
    item.authorId.ifBlank { "name:" + item.authorName.trim().lowercase() }

/** Persists [TemplateSocialState] per template and follow choices per author, on this device. */
class TemplateSocialStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun loadAll(): Map<String, TemplateSocialState> =
        prefs.all.entries.mapNotNull { (key, value) ->
            if (!key.startsWith(TEMPLATE_PREFIX) || value !is String) null
            else runCatching {
                key.removePrefix(TEMPLATE_PREFIX) to json.decodeFromString<TemplateSocialState>(value)
            }.getOrNull()
        }.toMap()

    fun save(templateId: String, state: TemplateSocialState) {
        prefs.edit().putString(TEMPLATE_PREFIX + templateId, json.encodeToString(state)).apply()
    }

    fun loadFollows(): Map<String, Boolean> {
        val raw = prefs.getString(KEY_FOLLOWS, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, Boolean>>(raw) }.getOrDefault(emptyMap())
    }

    fun saveFollows(follows: Map<String, Boolean>) {
        prefs.edit().putString(KEY_FOLLOWS, json.encodeToString(follows)).apply()
    }

    private companion object {
        const val PREFS = "template_social"
        const val TEMPLATE_PREFIX = "tpl:"
        const val KEY_FOLLOWS = "follows"
    }
}
