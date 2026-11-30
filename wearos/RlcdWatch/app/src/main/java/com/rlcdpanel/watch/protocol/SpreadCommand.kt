package com.rlcdpanel.watch.protocol

/**
 * Console command `SPREAD`: no argument for the default window of 6 hours, else `SPREAD <H>` with H 7 to 24.
 * `SPREAD QUICK` reads the 12 five-minute means of the last hour (USB power only); the screens keep it as the window
 * [QUICK_HOURS].
 */
object SpreadCommand {
    const val LINE = "SPREAD"
    const val DEFAULT_HOURS = 6
    const val MAX_HOURS = 24

    /** Windows of the picker. */
    val PICKER_HOURS: List<Int> = listOf(DEFAULT_HOURS, 12, MAX_HOURS)

    /** Window value of the screens for `SPREAD QUICK`; it is no argument of [line]. */
    const val QUICK_HOURS = 0
    const val QUICK_LINE = "SPREAD QUICK"

    /** Samples that `SPREAD QUICK` needs in every sensor (one hour of five-minute means). */
    const val QUICK_SAMPLES = 12L

    const val NEEDS_USB_TEXT = "Needs USB power"
    const val QUICK_OLD_FIRMWARE_TEXT = "Update the panel firmware for Quick"

    const val OLD_FIRMWARE_TEXT = "Update the panel firmware for longer windows"

    /** Throws [IllegalArgumentException] for hours outside 6 to 24 (the firmware answers `ERR BAD_ARG`). */
    fun line(hours: Int): String {
        require(hours in DEFAULT_HOURS..MAX_HOURS) { "hours $hours outside $DEFAULT_HOURS to $MAX_HOURS" }
        return if (hours == DEFAULT_HOURS) LINE else "$LINE $hours"
    }

    /** The command of a screen window: [QUICK_LINE] for [QUICK_HOURS], else [line]. */
    fun lineFor(hours: Int): String = if (hours == QUICK_HOURS) QUICK_LINE else line(hours)

    fun isQuick(hours: Int): Boolean = hours == QUICK_HOURS

    fun windowText(hours: Int): String = if (isQuick(hours)) "Window 1 h (Quick)" else "Window $hours h"

    /** False only for battery power (`POWER src=BAT`): the panel fills the Quick samples on USB power only. */
    fun quickAvailable(powerSource: String?): Boolean = powerSource != "BAT"

    /** True when `SPREAD QUICK` got `ERR BAD_ARG`: a panel firmware without the argument. */
    fun isOldFirmwareQuick(statusLine: String): Boolean = isBadArg(statusLine)

    private fun isBadArg(statusLine: String): Boolean =
        statusLine.trim().let { it == "ERR BAD_ARG" || it.startsWith("ERR BAD_ARG ") }

    /** True when a window above 6 h got `ERR BAD_ARG`: a panel firmware without `SPREAD <H>`. */
    fun isOldFirmware(hours: Int, statusLine: String): Boolean =
        hours > DEFAULT_HOURS && isBadArg(statusLine)
}
