package com.ahmed.island

import android.graphics.drawable.Drawable

data class IslandAction(
    val label: String,
    val keepOpen: Boolean = false,
    val action: () -> Unit
)

data class IslandItem(
    val title: String,
    val text: String = "",
    val icon: Drawable? = null,
    val emoji: String = "",
    val rightText: String? = null,
    val chronoBase: Long? = null,      // SystemClock.elapsedRealtime() based
    val onTap: (() -> Unit)? = null,
    val actions: List<IslandAction> = emptyList(),
    val durationMs: Long = 5000,
    val autoExpand: Boolean = false
)

/** A persistent "live activity" (call, music, charging, timer, mic...). */
data class IslandActivity(
    val key: String,
    val priority: Int,
    val item: IslandItem
)
