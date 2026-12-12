package com.hx718.ircontroller

import android.content.Context
import android.hardware.ConsumerIrManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.widget.Button
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private data class IrPreset(
        val name: String,
        val carrierHz: Int,
        val headerMark: Int,
        val headerSpace: Int,
        val bitMark: Int,
        val zeroSpace: Int,
        val oneSpace: Int,
        val periodMs: Long,
        val lsbFirst: Boolean
    )

    private val presets = listOf(
        IrPreset("P1: 38kHz Exact (120ms)", 38000, 2040, 2000, 380, 220, 600, 120L, false),
        IrPreset("P2: 38kHz Exact (180ms)", 38000, 2040, 2000, 380, 220, 600, 180L, false),
        IrPreset("P3: 57kHz (180ms)", 57000, 2040, 2000, 380, 220, 600, 180L, false),
        IrPreset("P4: 38kHz LSB (120ms)", 38000, 2000, 2000, 300, 300, 700, 120L, true),
        IrPreset("P5: 38kHz Fast (80ms)", 38000, 2000, 2000, 300, 300, 700, 80L, false)
    )

    private var irManager: ConsumerIrManager? = null
    private var hasIr = false

    private var irThread: HandlerThread? = null
    private var irHandler: Handler? = null

    @Volatile private var presetIndex = 0
    @Volatile private var throttle = 0
    @Volatile private var yaw = 63
    @Volatile private var pitch = 63
    @Volatile private var trim = 63
    @Volatile private var channelBit = 0

    private lateinit var tvStatus: TextView
    private lateinit var tvTelemetry: TextView
    private lateinit var joystickThrottle: JoystickView
    private lateinit var joystickDirection: JoystickView

    private val transmitRunnable = object : Runnable {
        override fun run() {
            val startMs = SystemClock.elapsedRealtime()
            val preset = presets[presetIndex]
            if (hasIr) {
                sendIrFrame(preset, yaw, pitch, throttle, trim, channelBit)
            }
            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            val nextDelayMs = (preset.periodMs - elapsedMs).coerceAtLeast(20L)
            irHandler?.postDelayed(this, nextDelayMs)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvTelemetry = findViewById(R.id.tvTelemetry)
        joystickThrottle = findViewById(R.id.joystickThrottle)
        joystickDirection = findViewById(R.id.joystickDirection)
        val rgChannel = findViewById<RadioGroup>(R.id.rgChannel)
        val sbTrim = findViewById<SeekBar>(R.id.sbTrim)
        val btnStop = findViewById<Button>(R.id.btnEmergencyStop)

        irManager = getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager
        hasIr = irManager?.hasIrEmitter() == true

        updateStatusText()
        tvStatus.setOnClickListener {
            presetIndex = (presetIndex + 1) % presets.size
            updateStatusText()
        }

        joystickThrottle.isThrottleMode = true
        joystickThrottle.onMoveListener = { _, yNorm ->
            throttle = (yNorm * 127f).roundToInt().coerceIn(0, 127)
            updateTelemetry()
        }

        joystickDirection.isThrottleMode = false
        joystickDirection.onMoveListener = { xNorm, yNorm ->
            yaw = (63 + xNorm * 63f).roundToInt().coerceIn(0, 127)
            pitch = (63 + yNorm * 63f).roundToInt().coerceIn(0, 127)
            updateTelemetry()
        }

        rgChannel.setOnCheckedChangeListener { _, checkedId ->
            channelBit = if (checkedId == R.id.rbChannelB) 1 else 0
            updateTelemetry()
        }

        sbTrim.max = 127
        sbTrim.progress = 63
        sbTrim.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                trim = progress.coerceIn(0, 127)
                updateTelemetry()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnStop.setOnClickListener {
            throttle = 0
            yaw = 63
            pitch = 63
            joystickThrottle.setZeroThrottle()
            val preset = presets[presetIndex]
            if (hasIr) {
                irHandler?.post {
                    sendIrFrame(preset, yaw, pitch, 0, trim, channelBit)
                }
            }
            updateTelemetry()
        }

        updateTelemetry()
    }

    override fun onResume() {
        super.onResume()
        val thread = HandlerThread("IRTransmitter").apply { start() }
        irThread = thread
        val handler = Handler(thread.looper)
        irHandler = handler
        handler.post(transmitRunnable)
    }

    override fun onPause() {
        super.onPause()
        irHandler?.removeCallbacksAndMessages(null)
        irThread?.quitSafely()
        irThread = null
        irHandler = null
    }

    private fun updateStatusText() {
        tvStatus.text = if (hasIr) {
            "IR: ${presets[presetIndex].name} (შეეხე შესაცვლელად)"
        } else {
            "IR Blaster: ვერ მოიძებნა | ${presets[presetIndex].name}"
        }
    }

    private fun updateTelemetry() {
        val chName = if (channelBit == 0) "A" else "B"
        tvTelemetry.text = "CH: $chName | გაზი: $throttle | წინ/უკან: $pitch | ბრუნვა: $yaw | ტრიმი: $trim"
    }

    private fun sendIrFrame(
        preset: IrPreset,
        yawVal: Int,
        pitchVal: Int,
        throttleVal: Int,
        trimVal: Int,
        channel: Int
    ) {
        val byte0 = yawVal and 0x7F
        val byte1 = pitchVal and 0x7F
        val byte2 = ((channel and 0x01) shl 7) or (throttleVal and 0x7F)
        val byte3 = trimVal and 0x7F

        val bytes = intArrayOf(byte0, byte1, byte2, byte3)
        val pattern = IntArray(2 + 32 * 2 + 1)
        var idx = 0

        pattern[idx++] = preset.headerMark
        pattern[idx++] = preset.headerSpace

        for (b in bytes) {
            if (preset.lsbFirst) {
                for (bit in 0..7) {
                    val isOne = ((b shr bit) and 1) == 1
                    pattern[idx++] = preset.bitMark
                    pattern[idx++] = if (isOne) preset.oneSpace else preset.zeroSpace
                }
            } else {
                for (bit in 7 downTo 0) {
                    val isOne = ((b shr bit) and 1) == 1
                    pattern[idx++] = preset.bitMark
                    pattern[idx++] = if (isOne) preset.oneSpace else preset.zeroSpace
                }
            }
        }

        pattern[idx] = preset.bitMark

        try {
            irManager?.transmit(preset.carrierHz, pattern)
        } catch (_: Exception) {
        }
    }
}
