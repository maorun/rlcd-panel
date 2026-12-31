package com.rlcdpanel.phone.protocol

/**
 * Rule for the panel cell field. The USB-only firmware sends the cell percentage 255 (unknown) in each frame;
 * the field is then hidden instead of showing `--`. It shows again on the first known value.
 */
object CellVisibility {
    const val WINDOW_MILLIS = 24L * 60 * 60 * 1000

    /**
     * True when the current frame has a cell value, or when a known value arrived within the last 24 hours
     * ([lastKnownMillis] is the receive time of the newest known value, or null for none).
     */
    fun isVisible(currentCell: Int?, lastKnownMillis: Long?, nowMillis: Long): Boolean {
        if (currentCell != null) return true
        return lastKnownMillis != null && nowMillis - lastKnownMillis <= WINDOW_MILLIS
    }
}
