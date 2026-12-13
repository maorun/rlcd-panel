package com.rlcdpanel.phone.protocol

import java.util.Calendar

/**
 * Daily quiet hours window matching the firmware `QuietHoursWindow` in `audio_alert.h`,
 * plus pure notification/vibration suppression rules for OS Do Not Disturb and ringer modes.
 */
object QuietHours {
    const val DEFAULT_START_HOUR = 22
    const val DEFAULT_END_HOUR = 7

    /** Matches `NotificationManager.INTERRUPTION_FILTER_ALL` (1). */
    const val INTERRUPTION_FILTER_ALL = 1

    /** Matches `NotificationManager.INTERRUPTION_FILTER_UNKNOWN` (0). */
    const val INTERRUPTION_FILTER_UNKNOWN = 0

    /** Matches `AudioManager.RINGER_MODE_SILENT` (0). */
    const val RINGER_MODE_SILENT = 0

    /**
     * Returns true when [hour] (0..23) falls inside the half-open `[startHour, endHour)` window.
     * Crossing midnight (for example 22..7) is supported. `startHour == endHour` or any
     * out-of-range hour disables quiet hours and returns false.
     */
    fun isActive(hour: Int, startHour: Int, endHour: Int): Boolean {
        if (hour !in 0..23 || startHour !in 0..23 || endHour !in 0..23) return false
        if (startHour == endHour) return false
        return if (startHour < endHour) {
            hour in startHour until endHour
        } else {
            hour >= startHour || hour < endHour
        }
    }

    /** Evaluates quiet hours using the local hour of [calendar]. */
    fun isActive(calendar: Calendar, startHour: Int, endHour: Int): Boolean =
        isActive(calendar.get(Calendar.HOUR_OF_DAY), startHour, endHour)

    /** Evaluates quiet hours from [config] (`quiet_hours_start_hour` .. `quiet_hours_end_hour`). */
    fun isActive(config: PanelConfig, hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Boolean =
        isActive(hour, config.quietHoursStartHour, config.quietHoursEndHour)

    /** Returns true when Android Do Not Disturb (priority, none, or alarms) is active. */
    fun isDndActive(interruptionFilter: Int): Boolean =
        interruptionFilter != INTERRUPTION_FILTER_ALL && interruptionFilter != INTERRUPTION_FILTER_UNKNOWN

    /** Returns true when alert/notice notifications should be suppressed. */
    fun shouldSuppressNotification(interruptionFilter: Int, quietHoursActive: Boolean): Boolean =
        isDndActive(interruptionFilter) || quietHoursActive

    /** Returns true when direct alert/notice vibrations should be suppressed. */
    fun shouldSuppressVibration(
        interruptionFilter: Int,
        ringerMode: Int,
        quietHoursActive: Boolean
    ): Boolean = isDndActive(interruptionFilter) || ringerMode == RINGER_MODE_SILENT || quietHoursActive
}
