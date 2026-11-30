package com.rlcdpanel.watch.protocol

/**
 * Pure state machine that reports a rising weak signal bit of the `STATUS` line `LATCH`.
 *
 * [update] takes the `rxlow` mask of one `STATUS` read (bits 0 to 9 are the slots 1 to 10). It returns the slot
 * numbers (1 to 10) whose bit rose since the previous read. The first read only stores the mask. An equal mask,
 * a falling bit and a null mask (an older firmware without the field) give no slot; a null mask keeps the stored mask.
 */
class ReceptionWatch {

    private var previous: Int? = null

    fun update(mask: Int?): List<Int> {
        if (mask == null) return emptyList()
        val before = previous
        previous = mask
        if (before == null) return emptyList()
        val rose = mask and before.inv()
        return (1..SLOT_COUNT).filter { rose shr (it - 1) and 1 == 1 }
    }

    companion object {
        const val SLOT_COUNT = 10
        const val NOTIFICATION_ID_BASE = 2200

        fun message(name: String): String = "Weak signal: $name"

        /** A mean RSSI below this value (in dBm) is weak at any reception rate (same limit as the macOS strip). */
        const val WEAK_MEAN_BELOW_DBM = -90

        /** Advice text for a weak mean RSSI. */
        const val WEAK_MEAN_ADVICE = "Move the sensor nearer"

        /** True when the mean RSSI of the row is below [WEAK_MEAN_BELOW_DBM]; a row without RSSI values gives false. */
        fun hasWeakMean(row: ReceptionRow): Boolean {
            val mean = row.rssiMean ?: return false
            return mean < WEAK_MEAN_BELOW_DBM
        }

        /** `⚠ Move the sensor nearer` for a weak mean, else null. */
        fun weakMeanAdvice(row: ReceptionRow): String? = if (hasWeakMean(row)) "⚠ $WEAK_MEAN_ADVICE" else null

        fun notificationId(slot: Int): Int = NOTIFICATION_ID_BASE + slot
    }
}
