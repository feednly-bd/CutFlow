package com.example.viewmodel

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Remembers the scroll position of every bottom toolbar, one per toolbar (root, each section, each layer
 * type). It lives outside the toolbar composable, so the position survives while a tool panel, a media
 * picker or another bar takes the toolbar's place.
 *
 * Positions go back to the start only through [reset]: when something new is added or something is copied.
 */
class ToolbarScrollMemory {
    private val states = mutableMapOf<String, LazyListState>()

    /** Observed by the toolbar, so a visible toolbar picks up its fresh state right after a [reset]. */
    private var generation by mutableIntStateOf(0)

    fun stateFor(key: String): LazyListState {
        generation // read on purpose: subscribes the caller to reset()
        return states.getOrPut(key) { LazyListState() }
    }

    fun reset() {
        states.clear()
        generation++
    }
}
