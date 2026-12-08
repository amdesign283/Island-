package com.ahmed.island

import android.graphics.drawable.Drawable

/**
 * icon: "prev" | "play" | "pause" | "next" draws a round glyph button, null = text pill.
 * tint: 0 normal, 1 green (answer), 2 red (decline / hang up).
 */
data class IslandAction(
    val label: String,
    val keepOpen: Boolean = false,
    val icon: String? = null,
    val tint: Int = 0,
    val action: () -> Unit
)

data class IslandItem(
    val title: String,
    val text: String = "",
    val icon: Drawable? = null,
    val emoji: String = "",
    val rightText: String? = null,
    val rightColor: Int = 0,
    val chronoBase: Long? = null,      // SystemClock.elapsedRealtime() based
    val onTap: (() -> Unit)? = null,
    val actions: List<IslandAction> = emptyList(),
    val durationMs: Long = 5000,
    val autoExpand: Boolean = false,
    val circleIcon: Boolean = false,   // album art is round
    val inbox: Boolean = false,        // keep in the "unread" list after it disappears
    val progress: Int = -1             // 0..100 draws a progress ring around the icon
)

/** A persistent "live activity" (call, music, charging, timer, mic...). */
data class IslandActivity(
    val key: String,
    val priority: Int,
    val item: IslandItem
)
