package com.example.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.StudioPanelElevated
import com.example.ui.theme.StudioTextPrimary

/** A small "working" pill: spinner + what is being done. Shown while the editor processes something. */
@Composable
fun ProcessingPill(label: String, modifier: Modifier = Modifier) {
    Surface(
        color = StudioPanelElevated,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = CyanPrimary
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                color = StudioTextPrimary,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

/**
 * Full-screen "working" layer shown while the editor processes something (audio extraction, import, export prep ...).
 * It sits on top of everything and consumes every touch, so the timeline, tools and buttons below cannot be used
 * until the work is done. The spinner and label are centred on screen. Draws nothing when [label] is null.
 */
@Composable
fun ProcessingOverlay(label: String?, modifier: Modifier = Modifier) {
    if (label == null) return
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = StudioPanelElevated,
            shape = RoundedCornerShape(18.dp),
            shadowElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 26.dp, vertical = 22.dp).widthIn(min = 180.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(32.dp),
                    strokeWidth = 3.dp,
                    color = CyanPrimary
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = label,
                    color = StudioTextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
