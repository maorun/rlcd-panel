package com.rlcdpanel.phone.protocol

/** Crash summary of the last core dump: the task, the program counter, the exception cause and the backtrace. */
data class CrashRecord(
    val task: String,
    val pc: Long,
    val cause: Long,
    val backtrace: List<Long>
) {
    /** `<task> pc 400d1234 cause 29` */
    val summary: String get() = "${task.ifEmpty { "(unnamed)" }} pc ${CrashReply.hex(pc)} cause $cause"

    /** Backtrace addresses, comma separated; `--` for an empty backtrace. */
    val backtraceText: String get() = if (backtrace.isEmpty()) "--" else backtrace.joinToString(", ") { CrashReply.hex(it) }
}

/** Result of one `CRASH` command. */
sealed class CrashOutcome {
    /** `CRASH NONE`: the panel holds no core dump. */
    object None : CrashOutcome()
    data class Found(val record: CrashRecord) : CrashOutcome()
    /** The command failed or the reply is unusable. [message] is a short text. */
    data class Failed(val message: String) : CrashOutcome()
}

/**
 * Reply of the console commands `CRASH` and `CRASH CLEAR` (`SerialConsoleRunner::showCrash`, `crashClear`).
 * `CRASH` gives `CRASH task=<name> pc=<8 hex> cause=<N> bt=<8 hex, ...>` or `CRASH NONE` plus the `CRC32` line.
 * `CRASH CLEAR` gives `OK CRASH CLEAR` or `ERR ...`.
 */
object CrashReply {
    const val COMMAND = "CRASH"
    const val CLEAR_COMMAND = "CRASH CLEAR"
    const val MAX_BACKTRACE = 16
    const val READ_ONLY_TEXT = "Set ble_console=2 to apply"

    private val HEX8 = Regex("^[0-9a-f]{8}$")
    private val DECIMAL = Regex("^[0-9]{1,10}$")

    fun hex(value: Long): String = String.format(java.util.Locale.ROOT, "%08x", value)

    /**
     * [lines] hold the frame lines before the `CRC32` line. Returns null for `CRASH NONE`.
     * A missing or extra line, a bad field, a hex value that is not 8 lower-case digits, a cause above 4294967295
     * and a backtrace above [MAX_BACKTRACE] values throw [ParseException].
     */
    fun parse(lines: List<String>): CrashRecord? {
        val line = lines.singleOrNull { it.startsWith("CRASH ") || it == "CRASH" } ?: throw ParseException(lines.firstOrNull() ?: "CRASH")
        if (lines.size != 1) throw ParseException(line)
        if (line == "CRASH NONE") return null
        val tokens = line.split(' ')
        if (tokens.size != 5 || tokens[0] != "CRASH") throw ParseException(line)
        fun value(index: Int, key: String): String {
            val token = tokens[index]
            if (!token.startsWith("$key=")) throw ParseException(line)
            return token.substring(key.length + 1)
        }
        val task = value(1, "task") // an empty task name is possible: the firmware prints the name as it is
        val pc = value(2, "pc").takeIf { HEX8.matches(it) }?.toLong(16) ?: throw ParseException(line)
        val cause = value(3, "cause").takeIf { DECIMAL.matches(it) }?.toLong()?.takeIf { it <= 0xFFFFFFFFL } ?: throw ParseException(line)
        val bt = value(4, "bt")
        val backtrace = if (bt.isEmpty()) emptyList() else bt.split(',').map {
            it.takeIf { HEX8.matches(it) }?.toLong(16) ?: throw ParseException(line)
        }
        if (backtrace.size > MAX_BACKTRACE) throw ParseException(line)
        return CrashRecord(task, pc, cause, backtrace)
    }

    /** Maps the reply of `CRASH` to an outcome. A frame that does not parse, an `ERR` line and a corrupt reply give [CrashOutcome.Failed]. */
    fun outcome(reply: ConsoleReply): CrashOutcome = when (reply) {
        is ConsoleReply.Frame -> try {
            parse(reply.lines)?.let { CrashOutcome.Found(it) } ?: CrashOutcome.None
        } catch (e: ParseException) {
            CrashOutcome.Failed("Antwort nicht lesbar: ${e.line.take(80)}")
        }
        is ConsoleReply.Status -> CrashOutcome.Failed(errorText(reply.line))
        is ConsoleReply.Corrupt -> CrashOutcome.Failed("Antwort unvollständig oder beschädigt")
    }

    /** Short text for the reply of `CRASH CLEAR`. */
    fun clearText(reply: ConsoleReply): String = when (reply) {
        is ConsoleReply.Status ->
            if (reply.line.trim() == "OK CRASH CLEAR") "Absturzdaten gelöscht" else errorText(reply.line)
        is ConsoleReply.Frame -> "Panel meldet: ${reply.lines.firstOrNull().orEmpty().take(80)}"
        is ConsoleReply.Corrupt -> "Antwort unvollständig oder beschädigt"
    }

    /** True when [reply] is `OK CRASH CLEAR`. */
    fun cleared(reply: ConsoleReply): Boolean = reply is ConsoleReply.Status && reply.line.trim() == "OK CRASH CLEAR"

    private fun errorText(rawLine: String): String {
        val line = rawLine.trim()
        return when {
            line.startsWith("ERR READ_ONLY") -> READ_ONLY_TEXT
            line.startsWith("ERR ERASE_FAILED") -> "Panel konnte die Absturzdaten nicht löschen"
            line.startsWith("ERR READ_FAILED") -> "Absturzdaten nicht lesbar (beschädigt)"
            else -> "Panel meldet: ${line.take(80)}"
        }
    }

    /** Lines for the diagnostics report: `Crash: none`, the summary and the backtrace, or `Crash: <missing>`. */
    fun reportLines(outcome: CrashOutcome?, missing: String): List<String> = when (outcome) {
        null -> listOf("Crash: $missing")
        CrashOutcome.None -> listOf("Crash: none")
        is CrashOutcome.Found -> listOf("Crash: ${outcome.record.summary}", "Backtrace: ${outcome.record.backtraceText}")
        is CrashOutcome.Failed -> listOf("Crash: ${outcome.message}")
    }
}
