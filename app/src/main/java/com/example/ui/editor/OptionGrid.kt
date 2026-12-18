@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.ui.editor

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.ui.theme.*

/** Picture used for the live previews in the option tiles: the selected clip / overlay itself. */
data class PreviewSource(val uri: String, val isVideo: Boolean)

@Composable
fun PreviewImage(source: PreviewSource?, modifier: Modifier = Modifier, colorFilter: ColorFilter? = null) {
    Box(modifier.background(Brush.verticalGradient(listOf(Color(0xFF6FA8DC), Color(0xFFE8A87C))))) {
        if (source != null) {
            val request = coil.request.ImageRequest.Builder(LocalContext.current).data(source.uri).size(240)
            if (source.isVideo) request.decoderFactory(coil.decode.VideoFrameDecoder.Factory())
            AsyncImage(request.build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = colorFilter)
        }
    }
}

/** 0..1 loop that drives every animated tile. */
@Composable
fun previewLoop(): State<Float> = rememberInfiniteTransition(label = "preview")
    .animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "t")

/** Search bar + confirm, category tabs, 4-column grid of previewed options. */
@Composable
fun <T> OptionGridPanel(
    searchHint: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    categories: List<Pair<String, (T) -> Boolean>>,
    onSelect: (T) -> Unit,
    onConfirm: () -> Unit,
    enabled: (T) -> Boolean = { true },
    footer: @Composable ColumnScope.() -> Unit = {},
    /** Long press on a tile (used to save it). */
    onLongPress: ((T) -> Unit)? = null,
    /** Corner badge of a tile; null = the usual "Free" tag. */
    badge: (@Composable BoxScope.(T) -> Unit)? = null,
    /** Shown instead of the grid when the current tab has nothing (e.g. an empty Saved tab). */
    emptyText: String = "",
    preview: @Composable (T) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    val shown = options.filter {
        if (query.isBlank()) categories[tab].second(it) else label(it).contains(query.trim(), ignoreCase = true)
    }
    Surface(color = Color(0xFF242424), shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF353535))
                    .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Search, null, tint = Color.Gray, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text(searchHint, color = Color.Gray, fontSize = 13.sp)
                        BasicTextField(query, { query = it }, singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                            cursorBrush = SolidColor(CyanPrimary), modifier = Modifier.fillMaxWidth())
                    }
                }
                IconButton(onConfirm, Modifier.testTag("panel_confirm_button")) {
                    Icon(Icons.Rounded.Check, "Confirm", tint = Color.White)
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                items(categories.indices.toList()) { i ->
                    Column(Modifier.clickable { tab = i; query = "" }.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(categories[i].first, color = if (i == tab) Color.White else Color.Gray, fontSize = 14.sp)
                        Spacer(Modifier.height(5.dp))
                        Box(Modifier.size(28.dp, 2.dp).background(if (i == tab) CyanPrimary else Color.Transparent))
                    }
                }
            }
            HorizontalDivider(color = Color(0xFF3A3A3A))
            LazyVerticalGrid(GridCells.Fixed(4), Modifier.height(230.dp),
                contentPadding = PaddingValues(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (shown.isEmpty() && emptyText.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                            Text(emptyText, color = Color.Gray, fontSize = 13.sp, textAlign = TextAlign.Center)
                        }
                    }
                }
                items(shown) { item ->
                    val on = enabled(item)
                    Column(Modifier.combinedClickable(
                            enabled = on,
                            onClick = { onSelect(item) },
                            onLongClick = onLongPress?.let { lp -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); lp(item) } }
                        ),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                            .border(2.dp, if (item == selected) CyanPrimary else Color.Transparent, RoundedCornerShape(8.dp))) {
                            Box(Modifier.fillMaxSize().clipToBounds()) { preview(item) }
                            if (badge != null) badge(item) else Text("Free", color = Color.Black, fontSize = 9.sp,
                                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                                    .clip(RoundedCornerShape(4.dp)).background(CyanPrimary).padding(horizontal = 4.dp))
                        }
                        Text(label(item), color = if (on) Color.LightGray else Color.DarkGray, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
            }
            footer()
        }
    }
}

/** Looping demo of an entrance animation, used by the transition and animation tiles. */
fun GraphicsLayerScope.demoMotion(name: String, p: Float) {
    val left = 1f - p
    when (name) {
        "FADE" -> alpha = p
        "SLIDE_LEFT" -> translationX = size.width * left
        "SLIDE_RIGHT" -> translationX = -size.width * left
        "SLIDE_UP" -> translationY = size.height * left
        "SLIDE_DOWN" -> translationY = -size.height * left
        "ZOOM_IN" -> { scaleX = 0.3f + 0.7f * p; scaleY = scaleX; alpha = p }
        "ZOOM_OUT" -> { scaleX = 1.7f - 0.7f * p; scaleY = scaleX; alpha = p }
        "SPIN" -> { rotationZ = 360f * left; scaleX = p; scaleY = p }
        "BOUNCE" -> translationY = -size.height * left * kotlin.math.abs(kotlin.math.cos(p * 9.4f))
    }
}
