package com.example.model

import java.io.File

/**
 * Resolves the source the PREVIEW should decode. A stored proxy is used only while its file still exists and is
 * non-empty; otherwise playback silently falls back to the original media.
 */
object ProxyLink {
    fun resolve(originalUri: String, proxyUri: String?): String {
        if (proxyUri.isNullOrBlank()) return originalUri
        val path = if (proxyUri.startsWith("file:")) proxyUri.removePrefix("file://").removePrefix("file:") else proxyUri
        return if (path != null && File(path).let { it.isFile && it.length() > 0L }) proxyUri else originalUri
    }
}
