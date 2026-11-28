package com.rlcdpanel.phone.protocol

import com.rlcdpanel.phone.finder.SlotAssignment

/** Commands of the slot editor: define a slot, clear a slot, toggle `slot_auto_assign`. */
object SlotConfig {
    /** A checked command list or the reason why the input is refused. */
    sealed class Plan {
        data class Commands(val commands: List<String>) : Plan()
        data class Invalid(val reason: String) : Plan()
    }

    /** Error text for a name, null when [name] is empty or valid (`A-Z`, `0-9`, `-`, at most 12 characters). */
    fun nameError(name: String): String? {
        val value = name.uppercase()
        return when {
            value.length > SlotAssignment.MAX_NAME_CHARS -> "Name: höchstens ${SlotAssignment.MAX_NAME_CHARS} Zeichen"
            !value.all { it in 'A'..'Z' || it in '0'..'9' || it == '-' } -> "Name: nur A-Z, 0-9 und -"
            else -> null
        }
    }

    /**
     * `SET slotN_mac=<MAC>` then `SET slotN_name=<NAME>`. The name is upper-cased. A key whose value equals the cached
     * [config] is not sent; nothing changed gives an empty command list. An empty MAC with a name sends the
     * name only (`slotN_name` needs no fixed MAC) and first clears a stored fixed MAC. An empty MAC and an empty name
     * clear the fixed MAC. An empty name with a MAC leaves the stored name as it is, because the firmware rejects an
     * empty name (`ERR BAD_VALUE`).
     * [config] is the cached panel config for the duplicate check.
     */
    fun define(slot: Int, mac: String, name: String, config: PanelConfig): Plan {
        if (slot !in SlotAssignment.SLOTS) return Plan.Invalid("Slot $slot gibt es nicht")
        if (mac.isEmpty()) {
            if (name.isEmpty()) return clear(slot)
            nameError(name)?.let { return Plan.Invalid(it) }
            val nameCommands =
                if (name.equals(config.slotName(slot), ignoreCase = true)) emptyList()
                else listOf("SET slot${slot}_name=${name.uppercase()}")
            // An erased MAC field clears the fixed MAC that the slot holds.
            return Plan.Commands(
                if (config.slotMac(slot) != null) listOf("SET slot${slot}_mac=") + nameCommands else nameCommands
            )
        }
        if (!SlotAssignment.isValidMac(mac)) return Plan.Invalid("MAC: Format AA:BB:CC:DD:EE:FF")
        nameError(name)?.let { return Plan.Invalid(it) }
        SlotAssignment.warning(slot, mac, config)?.let { return Plan.Invalid(it) }
        val batch = SlotAssignment.batch(slot, mac, name) ?: return Plan.Invalid("Befehl zu lang")
        // Send only the keys that differ from the cached config, so a rename leaves the fixed MAC alone.
        val macChanged = config.slotMac(slot) != mac.uppercase()
        val nameChanged = name.isNotEmpty() && !name.equals(config.slotName(slot), ignoreCase = true)
        return Plan.Commands(batch.filter { if (it.startsWith("SET slot${slot}_mac=")) macChanged else nameChanged })
    }

    /**
     * An empty `SET slotN_mac=` clears the fixed MAC. `SLOT CLEAR <N>` is no choice here: it answers
     * `ERR FIXED_MAC` for a slot with a fixed MAC, which is the slot the user wants to clear. The name stays,
     * because the firmware accepts no empty `slotN_name`; in the mobile apps it shows as the fallback tile name.
     */
    fun clear(slot: Int): Plan =
        if (slot !in SlotAssignment.SLOTS) Plan.Invalid("Slot $slot gibt es nicht")
        else Plan.Commands(listOf("SET slot${slot}_mac="))

    /**
     * `SET slotN_mac=<MAC>` for a rejected (`UNASSIGNED`) sensor. A slot that holds a fixed MAC is refused, so a tap
     * never overwrites another sensor; a disabled slot is refused (the firmware would reject the MAC as `DISABLED`); a MAC that another slot holds is refused as in [define]. No name is sent.
     */
    fun assignRejected(slot: Int, mac: String, config: PanelConfig): Plan {
        if (slot !in SlotAssignment.SLOTS) return Plan.Invalid("Slot $slot gibt es nicht")
        if (config.slotMac(slot) != null) return Plan.Invalid("Slot $slot hat schon eine feste MAC")
        if (!config.slotEnabled(slot)) return Plan.Invalid("Slot $slot ist deaktiviert")
        return define(slot, mac, "", config)
    }

    /** Slots without a fixed MAC: the slots that `SLOT CLEAR` accepts. */
    fun freeableSlots(config: PanelConfig): List<Int> = SlotAssignment.SLOTS.filter { config.slotMac(it) == null }

    /** `SLOT CLEAR <N>` for a `FULL` reject. The firmware answers `ERR FIXED_MAC` for a fixed MAC slot, so the plan refuses it first. */
    fun clearRejected(slot: Int, config: PanelConfig): Plan = when {
        slot !in SlotAssignment.SLOTS -> Plan.Invalid("Slot $slot gibt es nicht")
        config.slotMac(slot) != null -> Plan.Invalid("Slot $slot hat eine feste MAC")
        else -> Plan.Commands(listOf("SLOT CLEAR $slot"))
    }

    /** `SET slotN_enabled=<0|1>` enables or disables (hides) slot [slot]; empty list for a slot that does not exist. */
    fun setEnabled(slot: Int, enabled: Boolean): List<String> =
        if (slot !in SlotAssignment.SLOTS) emptyList()
        else listOf("SET slot${slot}_enabled=${if (enabled) 1 else 0}")

    /**
     * `SLOT SWAP <A> <B>` swaps the readings and histories of two slots on the panel. The firmware refuses a slot
     * with a fixed MAC (`ERR FIXED_MAC`) and a disabled slot (`ERR SLOT_OFF`), so the plan refuses them before the send.
     */
    fun swap(a: Int, b: Int, config: PanelConfig): Plan {
        if (a !in SlotAssignment.SLOTS || b !in SlotAssignment.SLOTS) return Plan.Invalid("Slot gibt es nicht")
        if (a == b) return Plan.Invalid("Zwei verschiedene Slots wählen")
        for (slot in listOf(a, b)) {
            if (config.slotMac(slot) != null) return Plan.Invalid("Slot $slot hat eine feste MAC")
            if (!config.slotEnabled(slot)) return Plan.Invalid("Slot $slot ist deaktiviert")
        }
        return Plan.Commands(listOf("SLOT SWAP $a $b"))
    }

    /** True for `OK SLOT SWAP <A> <B>`: the app then sends `STATUS`. */
    fun swapSucceeded(line: String): Boolean = line.startsWith("OK SLOT SWAP ")

    /** Result text of a `SLOT SWAP` reply line. */
    fun swapResultText(line: String): String = when {
        swapSucceeded(line) -> "Slots getauscht"
        line.startsWith("ERR FIXED_MAC") -> "Ein Slot hat eine feste MAC und lässt sich nicht tauschen"
        line.startsWith("ERR SLOT_OFF") -> "Ein Slot ist deaktiviert"
        line.startsWith("ERR READ_ONLY") -> SlotAssignment.READ_ONLY_TEXT
        else -> line.take(80)
    }

    /** The keys that `SLOT REPLACE` writes back to the default (key suffix, default text). */
    private val REPLACE_DEFAULTS = listOf("temp_offset_c" to "0.0", "rh_offset_pct" to "0.0", "rh_gain" to "1.00")

    /**
     * `SLOT REPLACE <N> <MAC>` binds a new sensor to slot [slot] and keeps the room data. The plan refuses a bad slot
     * or MAC, a disabled slot (the new sensor would never show) and a MAC that another slot holds (the firmware answers
     * `ERR DUPLICATE_MAC`; the own MAC of the slot is no duplicate). The MAC is upper-cased.
     */
    fun replace(slot: Int, mac: String, config: PanelConfig): Plan {
        if (slot !in SlotAssignment.SLOTS) return Plan.Invalid("Slot $slot gibt es nicht")
        if (!SlotAssignment.isValidMac(mac)) return Plan.Invalid("MAC: Format AA:BB:CC:DD:EE:FF")
        if (!config.slotEnabled(slot)) return Plan.Invalid("Slot $slot ist deaktiviert")
        SlotAssignment.warning(slot, mac, config)?.let { return Plan.Invalid(it) }
        return Plan.Commands(listOf("SLOT REPLACE $slot ${mac.uppercase()}"))
    }

    /** Confirmation text of the replace dialog: names each offset and the gain that go back to the default. */
    fun replaceConfirmText(slot: Int, mac: String, config: PanelConfig): String {
        val lines = REPLACE_DEFAULTS.map { (suffix, default) ->
            val key = "slot${slot}_$suffix"
            val current = config.values[key]?.let { " (jetzt $it)" } ?: ""
            "$key$current geht zurück auf $default"
        }
        return "Slot $slot übernimmt den Sensor ${mac.uppercase()}.\n" + lines.joinToString("\n") +
            "\nName, 24-Stunden-Kurven und Wochentage bleiben."
    }

    /** True for `OK SLOT REPLACE <N>`: the app then sends `STATUS` and `CONFIG`. */
    fun replaceSucceeded(line: String): Boolean = line.startsWith("OK SLOT REPLACE")

    /** Result text of a `SLOT REPLACE` reply line. */
    fun replaceResultText(line: String): String = when {
        replaceSucceeded(line) -> "Sensor ersetzt"
        line.startsWith("ERR DUPLICATE_MAC") -> "Ein anderer Slot hat diese MAC schon"
        line.startsWith("ERR NO_CARD") -> "Das Panel findet keine MicroSD-Karte"
        line.startsWith("ERR WRITE_FAILED") -> "Das Panel konnte config.ini nicht schreiben"
        line.startsWith("ERR TOO_LARGE") -> "config.ini würde zu groß"
        line.startsWith("ERR BAD_ARG") -> "Das Panel lehnt Slot oder MAC ab"
        line.startsWith("ERR READ_ONLY") -> SlotAssignment.READ_ONLY_TEXT
        else -> line.take(80)
    }

    /** Stored `outdoor_slot` (0 is off); 0 for a missing, malformed or out-of-range value. */
    fun outdoorSlot(config: PanelConfig): Int =
        config.values["outdoor_slot"]?.trim()?.toIntOrNull()?.takeIf { it in 0..SlotAssignment.SLOTS.last } ?: 0

    /**
     * `SET outdoor_slot=<N>` (0 to 10, 0 is off). The list is empty when [slot] equals the cached [config] value.
     * @throws IllegalArgumentException for a slot outside 0 to 10.
     */
    fun setOutdoorSlot(slot: Int, config: PanelConfig): List<String> {
        require(slot in 0..SlotAssignment.SLOTS.last) { "outdoor_slot $slot outside 0..${SlotAssignment.SLOTS.last}" }
        return if (slot == outdoorSlot(config)) emptyList() else listOf("SET outdoor_slot=$slot")
    }

    fun autoAssign(on: Boolean): List<String> = listOf("SET slot_auto_assign=${if (on) 1 else 0}")
}
