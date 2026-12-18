package com.example.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val KeyframeGold = Color(0xFFFFD54F)

/**
 * Keyframe icon: a diamond with a small badge.
 * - Plus (+)  -> tapping adds a keyframe at the playhead.
 * - Minus (-) -> a keyframe is selected (the playhead sits on it); tapping removes it.
 */
@Composable
fun KeyframeIcon(
    keyframeSelected: Boolean,
    enabled: Boolean,
    size: Dp = 24.dp,
    tint: Color = Color.White,
    modifier: Modifier = Modifier
) {
    val diamondColor = when {
        !enabled -> tint.copy(alpha = 0.35f)
        keyframeSelected -> KeyframeGold
        else -> tint
    }
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(size * 0.46f)
                .rotate(45f)
                .background(if (keyframeSelected && enabled) diamondColor else Color.Transparent)
                .border(1.6.dp, diamondColor)
        )
        if (enabled) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.5f)
                    .background(if (keyframeSelected) Color(0xFFFF5252) else KeyframeGold, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (keyframeSelected) Icons.Rounded.Remove else Icons.Rounded.Add,
                    contentDescription = if (keyframeSelected) "Remove keyframe" else "Add keyframe",
                    tint = Color.Black,
                    modifier = Modifier.size(size * 0.4f)
                )
            }
        }
    }
}
