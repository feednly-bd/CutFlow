package com.example.model

import kotlinx.serialization.Serializable

/** Horizontal alignment of a text layer's lines inside its own box (shared by preview and export). */
@Serializable
enum class TextAlignMode(val label: String) {
    LEFT("Left"), CENTER("Center"), RIGHT("Right"), JUSTIFY("Justify")
}
