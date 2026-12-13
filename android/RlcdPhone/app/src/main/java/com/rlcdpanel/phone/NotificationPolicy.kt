package com.rlcdpanel.phone

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import com.rlcdpanel.phone.protocol.PanelConfig
import com.rlcdpanel.phone.protocol.QuietHours

/**
 * Evaluates Android Do Not Disturb, ringer mode, and panel quiet hours before posting
 * alert notifications or triggering direct vibrations.
 */
object NotificationPolicy {
    fun shouldSuppressNotification(context: Context, config: PanelConfig = PanelConfig.load(context)): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val filter = manager?.currentInterruptionFilter ?: QuietHours.INTERRUPTION_FILTER_ALL
        return QuietHours.shouldSuppressNotification(filter, QuietHours.isActive(config))
    }

    fun shouldSuppressVibration(context: Context, config: PanelConfig = PanelConfig.load(context)): Boolean {
        val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val filter = notifManager?.currentInterruptionFilter ?: QuietHours.INTERRUPTION_FILTER_ALL
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        return QuietHours.shouldSuppressVibration(filter, ringerMode, QuietHours.isActive(config))
    }
}
