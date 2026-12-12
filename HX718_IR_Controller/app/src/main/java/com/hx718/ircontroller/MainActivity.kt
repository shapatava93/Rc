package com.hx718.ircontroller

import android.content.Context
import android.hardware.ConsumerIrManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private var irManager: ConsumerIrManager? = null
    private var hasIr = false

    private val handler = Handler(Looper.getMainLooper())
    private val sendIntervalMs = 120L

    // Control state (Syma S107G 4-byte 38kHz style)
    private var throttle = 0       // 0..127
    private var yaw = 63           // 0..127 (63 = center)
    private var pitch = 63         // 0..127 (63 = center)
    private var trim = 63          // 0..127 (63 = center)
    private var channelBit = 0     // 0 = Ch A, 1 = Ch B

    private lateinit var tvStatus: TextView
    private lateinit var tvTelemetry: TextView
    private lateinit var joystickThrottle: JoystickView
    private lateinit var joystickDirection: JoystickView

    private val transmitRunnable = object : Runnable {
        override fun run() {
            if (hasIr && (throttle > 0 || yaw != 63 || pitch != 63)) {
                sendSymaS107Frame(yaw, pitch, throttle, trim, channelBit)
            }
            handler.postDelayed(this, sendIntervalMs)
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

        tvStatus.text = if (hasIr) {
            "IR Blaster: მზადაა (38 kHz)"
        } else {
            "IR Blaster: ვერ მოიძებნა ამ მოწყობილობაზე"
        }

        joystickThrottle.isThrottleMode = true
        joystickThrottle.onMoveListener = { _, yNorm ->
            throttle = (yNorm * 127f).roundToInt().coerceIn(0, 127)
            updateTelemetry()
        }

        joystickDirection.isThrottleMode = false
        joystickDirection.onMoveListener = { xNorm, yNorm ->
            // Map [-1, 1] -> [0, 127] with center 63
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
            if (hasIr) {
                sendSymaS107Frame(yaw, pitch, 0, trim, channelBit)
            }
            updateTelemetry()
        }

        updateTelemetry()
    }

    override fun onResume() {
        super.onResume()
        handler.post(transmitRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(transmitRunnable)
    }

    private fun updateTelemetry() {
        val chName = if (channelBit == 0) "A" else "B"
        tvTelemetry.text = "CH: $chName | გაზი: $throttle | წინ/უკან: $pitch | ბრუნვა: $yaw | ტრიმი: $trim"
    }

    /**
     * Syma S107G 4-byte 38kHz IR protocol:
     * Header: 2000us ON, 2000us OFF
     * Bit 0:  300us ON, 300us OFF
     * Bit 1:  300us ON, 700us OFF
     * Footer: 300us ON
     */
    private fun sendSymaS107Frame(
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

        // Header
        pattern[idx++] = 2000
        pattern[idx++] = 2000

        // 32 data bits (MSB first)
        for (b in bytes) {
            for (bit in 7 downTo 0) {
                val isOne = ((b shr bit) and 1) == 1
                pattern[idx++] = 300
                pattern[idx++] = if (isOne) 700 else 300
            }
        }

        // Stop pulse
        pattern[idx] = 300

        try {
            irManager?.transmit(38000, pattern)
        } catch (_: Exception) {
            // Ignore transient IR hardware errors
        }
    }
}
