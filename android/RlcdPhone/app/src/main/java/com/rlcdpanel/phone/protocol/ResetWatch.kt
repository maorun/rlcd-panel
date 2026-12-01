package com.rlcdpanel.phone.protocol

/**
 * Pure state machine that reports a rise of the abnormal reset count of the `STATUS` line `RESET`.
 *
 * [update] takes the `RESET` state of one `STATUS` read. The first read only stores the count. A later read
 * returns the notice text when the count is higher than the count of the read before. An equal count and a lower
 * count give no notice. A null line or a null count (`abnormal=--`) gives no notice and keeps the stored count.
 */
class ResetWatch {

    private var previous: Int? = null

    fun update(reset: ResetState?): String? {
        val count = reset?.abnormalCount ?: return null
        val before = previous
        previous = count
        if (before == null || count <= before) return null
        return message(reset.reason)
    }

    companion object {
        const val NOTIFICATION_ID = 2800

        fun message(reason: String): String = "Panel restarted after $reason"
    }
}
