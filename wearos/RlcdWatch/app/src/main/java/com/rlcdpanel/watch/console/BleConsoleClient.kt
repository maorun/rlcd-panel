package com.rlcdpanel.watch.console

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import com.rlcdpanel.watch.protocol.ConsoleReply
import com.rlcdpanel.watch.protocol.HelpReply
import com.rlcdpanel.watch.protocol.ParseException
import com.rlcdpanel.watch.protocol.ConsoleWire
import com.rlcdpanel.watch.protocol.ReplyAssembler
import com.rlcdpanel.watch.protocol.ReplyError
import java.util.UUID

/** Nordic UART UUIDs of the panel console (`BleConsoleUuids` of the firmware). */
object ConsoleUuids {
    val SERVICE: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
    val RX: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
    val TX: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
}

/**
 * One-shot client for the panel console: scans for the console service, opens one GATT connection for one command,
 * requests MTU 185, subscribes to the TX notifications, writes the command plus LF in chunks of `MTU - 3` bytes on
 * the RX characteristic, waits for the reply (10 s in total) and disconnects. The app sends a command only after a
 * tap of the user (`CONFIG` on the watch). The caller holds the
 * `BLUETOOTH_CONNECT` and `BLUETOOTH_SCAN` permissions (SDK 31 and later; the watch asks for them in `MainActivity`).
 */
@SuppressLint("MissingPermission")
class BleConsoleClient(private val context: Context, private val readSession: Boolean = false) {
    private val main = Handler(Looper.getMainLooper())
    private var scanner: android.bluetooth.le.BluetoothLeScanner? = null
    @Volatile private var gatt: BluetoothGatt? = null
    private var rxChar: BluetoothGattCharacteristic? = null
    private var assembler = ReplyAssembler()
    private var onResult: ((ConsoleReply) -> Unit)? = null
    @Volatile private var running = false
    private var pendingWrites: ArrayDeque<ByteArray> = ArrayDeque()
    @Volatile private var mtu = ConsoleWire.DEFAULT_MTU
    private val session = BleConsoleSessionQueue()

    private val timeoutTask = Runnable { finish(assembler.timeout()) }
    private var lastFinishUptimeMillis: Long? = null
    /** True once the scan of the running command has started. A cancel during the cooldown leaves the stamp as it is. */
    private var scanStarted = false
    private val startTask = Runnable { startScan() }

    val isRunning: Boolean get() = running

    /** `HELP` reply of the session; `null` before it ran, after a failed read and after [cancel]. */
    val help: HelpReply? get() = session.help

    /** `ble_console` level (0 to 2) of the session; `null` before it ran and after a failed read. */
    val bleConsoleLevel: Int? get() = session.bleConsoleLevel

    /** Runs on the main thread after each session start, with the new [help] and [bleConsoleLevel]. */
    var onSession: ((HelpReply?, Int?) -> Unit)? = null

    /**
     * Starts one [command]. With [readSession] the first command of a session sends `HELP` and `CONFIG ble_console`
     * before it over the same GATT connection, so the app knows which actions the active `ble_console` level refuses.
     * One-shot clients (receivers, tiles) keep [readSession] off. A dead link ends the start with its own reply.
     * [callback] runs once on the main thread; a second call while running is ignored.
     */
    fun send(command: String, callback: (ConsoleReply) -> Unit) {
        if (running) return
        if (command.isEmpty() || '\n' in command || '\r' in command) {
            callback(ConsoleReply.Status("ERR BAD_COMMAND"))
            return
        }
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        val leScanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (leScanner == null) {
            callback(ConsoleReply.Status("ERR BLUETOOTH_OFF"))
            return
        }
        session.prepare(command, readSession)
        mtu = ConsoleWire.DEFAULT_MTU
        pendingWrites = ArrayDeque()
        rxChar = null
        running = true
        onResult = callback
        assembler = ReplyAssembler()
        scanner = leScanner
        val wait = cooldownRemaining(SystemClock.uptimeMillis(), lastFinishUptimeMillis)
        if (wait > 0) main.postDelayed(startTask, wait) else startScan()
    }

    /** Starts the scan and the timeout. The timeout starts here, so the cooldown does not use up its time. */
    private fun startScan() {
        val leScanner = scanner ?: return
        scanStarted = true
        main.postDelayed(timeoutTask, TIMEOUT_MS)
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(ConsoleUuids.SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            leScanner.startScan(listOf(filter), settings, scanCallback)
        } catch (e: SecurityException) {
            finish(ConsoleReply.Status("ERR PERMISSION"))
        }
    }

    /** Ends the session: the next command reads `HELP` and `CONFIG ble_console` again (the link was lost or the screen closed). */
    fun endSession() {
        session.endSession()
    }

    /** Aborts a running read without a callback. */
    fun cancel() {
        session.onCancel()
        if (!running) return
        onResult = null
        finish(null)
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!running || gatt != null) return
            runCatching { scanner?.stopScan(this) }
            gatt = result.device.connectGatt(context, false, gattCallback, android.bluetooth.BluetoothDevice.TRANSPORT_LE)
        }

        override fun onScanFailed(errorCode: Int) {
            main.post { finish(ConsoleReply.Status("ERR SCAN_FAILED")) }
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (!isCurrent(g)) return
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (!g.requestMtu(MTU)) g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                main.post { if (isCurrent(g)) finish(assembler.timeout()) }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (!isCurrent(g)) return
            if (status == BluetoothGatt.GATT_SUCCESS) this@BleConsoleClient.mtu = mtu
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (!isCurrent(g)) return
            val tx = g.getService(ConsoleUuids.SERVICE)?.getCharacteristic(ConsoleUuids.TX)
            val cccd = tx?.getDescriptor(ConsoleUuids.CCCD)
            if (status != BluetoothGatt.GATT_SUCCESS || tx == null || cccd == null) {
                main.post { if (isCurrent(g)) finish(ConsoleReply.Status("ERR NO_CONSOLE")) }
                return
            }
            g.setCharacteristicNotification(tx, true)
            writeDescriptor(g, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (!isCurrent(g)) return
            val rx = g.getService(ConsoleUuids.SERVICE)?.getCharacteristic(ConsoleUuids.RX)
            if (status != BluetoothGatt.GATT_SUCCESS || rx == null) {
                main.post { if (isCurrent(g)) finish(ConsoleReply.Status("ERR NO_CONSOLE")) }
                return
            }
            // The queue belongs to the main thread, like send() and the write confirmations.
            main.post {
                if (!isCurrent(g)) return@post
                rxChar = rx
                val cmd = session.currentCommand() ?: return@post
                writeCommand(g, rx, cmd)
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (!isCurrent(g)) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                main.post { if (isCurrent(g)) finish(ConsoleReply.Status("ERR WRITE_FAILED")) }
                return
            }
            main.post { if (isCurrent(g)) writeNext(g, c) }
        }

        @Deprecated("Used below SDK 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (!isCurrent(g)) return
            @Suppress("DEPRECATION")
            deliver(g, c.value ?: return)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (!isCurrent(g)) return
            deliver(g, value)
        }
    }

    /** True while a command runs and [g] is its connection. A callback of an older connection is ignored. */
    private fun isCurrent(g: BluetoothGatt): Boolean = running && gatt === g

    private fun writeCommand(g: BluetoothGatt, rx: BluetoothGattCharacteristic, cmd: String) {
        pendingWrites = ArrayDeque(ConsoleWire.chunks(ConsoleWire.frame(cmd), mtu))
        writeNext(g, rx)
    }

    private fun deliver(g: BluetoothGatt, chunk: ByteArray) {
        main.post {
            if (!isCurrent(g)) return@post
            val reply = assembler.append(chunk) ?: return@post
            val next = session.onReply(reply, onSession)
            val rx = rxChar
            if (next != null && rx != null) {
                assembler = ReplyAssembler()
                main.removeCallbacks(timeoutTask)
                main.postDelayed(timeoutTask, TIMEOUT_MS)
                writeCommand(g, rx, next)
            } else {
                finish(reply)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun writeDescriptor(g: BluetoothGatt, d: BluetoothGattDescriptor, value: ByteArray) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, value)
        } else {
            d.value = value
            g.writeDescriptor(d)
        }
    }

    /** Writes the next chunk; the next call follows the write confirmation. */
    private fun writeNext(g: BluetoothGatt, rx: BluetoothGattCharacteristic) {
        val chunk = pendingWrites.removeFirstOrNull() ?: return
        val written = try {
            writeCharacteristic(g, rx, chunk)
        } catch (e: SecurityException) {
            finish(ConsoleReply.Status("ERR PERMISSION"))
            return
        }
        if (!written) main.post { if (isCurrent(g)) finish(ConsoleReply.Status("ERR WRITE_FAILED")) }
    }

    @Suppress("DEPRECATION")
    private fun writeCharacteristic(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray): Boolean {
        return if (android.os.Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        } else {
            c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            c.value = value
            g.writeCharacteristic(c)
        }
    }

    /** Ends the read once: stops the scan, closes the connection and reports [reply] (null reports nothing). */
    private fun finish(reply: ConsoleReply?) {
        if (!running) return
        running = false
        if (scanStarted) lastFinishUptimeMillis = SystemClock.uptimeMillis()
        scanStarted = false
        main.removeCallbacks(startTask)
        main.removeCallbacks(timeoutTask)
        runCatching { scanner?.stopScan(scanCallback) }
        gatt?.let { runCatching { it.disconnect(); it.close() } }
        gatt = null
        rxChar = null
        val notifySessionFailure = reply != null && session.currentCommand() == HelpReply.LEVEL_COMMAND
        session.onCancel()
        if (notifySessionFailure) onSession?.invoke(null, null)
        val cb = onResult
        onResult = null
        if (reply != null) cb?.invoke(reply)
    }

    companion object {
        const val MTU = 185
        const val TIMEOUT_MS = 10_000L
        /** The panel needs time to restart advertising and Android to close the old GATT connection. */
        const val COOLDOWN_MS = 500L

        /** Milliseconds left of the cooldown after the last command, 0 without a previous command or when it has passed. */
        fun cooldownRemaining(nowMillis: Long, lastFinishMillis: Long?): Long {
            if (lastFinishMillis == null) return 0L
            return (COOLDOWN_MS - (nowMillis - lastFinishMillis)).coerceIn(0L, COOLDOWN_MS)
        }

        /** Text for a reply that is not a [ConsoleReply.Frame]. */
        fun errorText(reply: ConsoleReply): String = when (reply) {
            is ConsoleReply.Frame -> ""
            is ConsoleReply.Status -> when {
                reply.line.startsWith("ERR READ_ONLY") || reply.line.startsWith("ERR NOT_OVER_BLE") ->
                    "Panel lehnt den Befehl ab: ${reply.line.take(80)}"
                else -> "Panel meldet: ${reply.line.take(80)}"
            }
            is ConsoleReply.Corrupt -> when (reply.error) {
                ReplyError.Timeout -> "Keine Antwort in 10 s. Panel an USB und ble_console 1 oder 2?"
                ReplyError.TooLarge -> "Antwort zu groß"
                is ReplyError.BadCrc -> "Prüfsumme der Antwort falsch"
                is ReplyError.MalformedCrcLine -> "CRC-Zeile der Antwort fehlerhaft"
            }
        }
    }
}

/**
 * Queues `HELP` and `CONFIG ble_console` ahead of the first user command over one GATT connection.
 * Keeps all sequential session steps on the same link so slow GATT teardown does not block the next step.
 */
internal class BleConsoleSessionQueue {
    private val commands = ArrayDeque<String>()
    private var sessionRead = false
    private var sessionPending = false

    var help: HelpReply? = null
        private set

    var bleConsoleLevel: Int? = null
        private set

    fun prepare(command: String, readSession: Boolean): List<String> {
        commands.clear()
        if (!readSession || sessionRead || command == HelpReply.COMMAND || command == HelpReply.LEVEL_COMMAND) {
            commands.addLast(command)
            return commands.toList()
        }
        sessionRead = true
        sessionPending = true
        help = null
        bleConsoleLevel = null
        commands.addLast(HelpReply.COMMAND)
        commands.addLast(HelpReply.LEVEL_COMMAND)
        commands.addLast(command)
        return commands.toList()
    }

    fun currentCommand(): String? = commands.firstOrNull()

    /** Advances after [reply]; returns the next command on the same connection or `null` when done. */
    fun onReply(reply: ConsoleReply, onSession: ((HelpReply?, Int?) -> Unit)?): String? {
        val finished = commands.removeFirstOrNull() ?: return null
        if (!sessionPending) return null
        return when (finished) {
            HelpReply.COMMAND -> {
                if (HelpReply.isLinkFailure(reply)) {
                    sessionRead = false
                    sessionPending = false
                    commands.clear()
                    null
                } else {
                    help = (reply as? ConsoleReply.Frame)?.let {
                        try { HelpReply.parse(it.lines) } catch (_: ParseException) { null }
                    }
                    commands.firstOrNull()
                }
            }
            HelpReply.LEVEL_COMMAND -> {
                sessionPending = false
                if (HelpReply.isLinkFailure(reply)) {
                    sessionRead = false
                    help = null
                    bleConsoleLevel = null
                    commands.clear()
                    onSession?.invoke(null, null)
                    null
                } else {
                    bleConsoleLevel = (reply as? ConsoleReply.Frame)?.let { HelpReply.bleConsoleLevel(it.lines) }
                    onSession?.invoke(help, bleConsoleLevel)
                    commands.firstOrNull()
                }
            }
            else -> null
        }
    }

    fun endSession() {
        sessionRead = false
    }

    fun onCancel() {
        commands.clear()
        if (sessionPending) {
            sessionPending = false
            sessionRead = false
            help = null
            bleConsoleLevel = null
        }
    }
}
