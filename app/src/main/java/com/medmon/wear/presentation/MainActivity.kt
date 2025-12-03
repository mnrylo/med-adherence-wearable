package com.medmon.wear.presentation

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

// Compose runtime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Compose UI
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// ✅ Wear OS Compose Material
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text

// Google Play Services Wearable
import com.google.android.gms.wearable.Wearable

// Teu modelo
import com.medmon.wear.presentation.model.ImuWindow

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

class MainActivity : ComponentActivity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var gyroscope: Sensor? = null

    private var accValues by mutableStateOf(floatArrayOf(0f, 0f, 0f))
    private var gyrValues by mutableStateOf(floatArrayOf(0f, 0f, 0f))
    private var isSessionActive by mutableStateOf(false)
    private var windowId by mutableStateOf(0)

    private val accBuffer = mutableListOf<FloatArray>()
    private val gyrBuffer = mutableListOf<FloatArray>()

    private val sessionId: String = "S_WEAR_TEMP"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        setContent {
            MaterialTheme {
                MainScreen(
                    isSessionActive = isSessionActive,
                    windowId = windowId,
                    accValues = accValues,
                    gyrValues = gyrValues,
                    onStart = { startCollection() },
                    onStop = { stopCollection() }
                )
            }
        }
    }

    private fun startCollection() {
        if (isSessionActive) return

        accBuffer.clear()
        gyrBuffer.clear()
        windowId = 0

        accelerometer?.also {
            sensorManager.registerListener(this, it, 10_000)
        }

        gyroscope?.also {
            sensorManager.registerListener(this, it, 10_000)
        }

        isSessionActive = true
        Log.d("WearMain", "Session started")
    }

    private fun stopCollection() {
        if (!isSessionActive) return

        sensorManager.unregisterListener(this)
        isSessionActive = false
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isSessionActive || event == null) return

        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                accValues = event.values.clone()
                accBuffer.add(event.values.clone())
            }
            Sensor.TYPE_GYROSCOPE -> {
                gyrValues = event.values.clone()
                gyrBuffer.add(event.values.clone())
            }
        }

        if (accBuffer.size >= 75 && gyrBuffer.size >= 75) {
            val data = mutableListOf<List<Float>>()

            for (i in 0 until 75) {
                val acc = accBuffer[i]
                val gyr = gyrBuffer[i]
                data.add(
                    listOf(
                        acc[0], acc[1], acc[2],
                        gyr[0], gyr[1], gyr[2]
                    )
                )
            }

            repeat(75) {
                accBuffer.removeAt(0)
                gyrBuffer.removeAt(0)
            }

            val imuWindow = ImuWindow(
                session_id = sessionId,
                window_id = windowId,
                fs = 100,
                n_samples = 75,
                timestamp = Instant.now().toString(),
                data = data
            )

            windowId += 1
            sendWindowToPhone(imuWindow)
        }
    }

    private fun sendWindowToPhone(imuWindow: ImuWindow) {
        val json = JSONObject().apply {
            put("session_id", imuWindow.session_id)
            put("window_id", imuWindow.window_id)
            put("fs", imuWindow.fs)
            put("n_samples", imuWindow.n_samples)
            put("timestamp", imuWindow.timestamp)

            val dataArray = JSONArray()
            imuWindow.data.forEach { row ->
                val arr = JSONArray()
                row.forEach { v -> arr.put(v) }
                dataArray.put(arr)
            }
            put("data", dataArray)
        }

        val messageClient = Wearable.getMessageClient(this)
        val nodeClient = Wearable.getNodeClient(this)

        nodeClient.connectedNodes
            .addOnSuccessListener { nodes ->
                nodes.forEach { node ->
                    messageClient.sendMessage(
                        node.id,
                        "/imu/window",
                        json.toString().toByteArray()
                    )
                }
            }
            .addOnFailureListener { e ->
                Log.e("WearMain", "Error sending IMU: ${e.message}", e)
            }
    }

    override fun onDestroy() {
        super.onDestroy()
        sensorManager.unregisterListener(this)
    }
}

@Composable
fun MainScreen(
    isSessionActive: Boolean,
    windowId: Int,
    accValues: FloatArray,
    gyrValues: FloatArray,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Medication Monitor (Wear)")
            Text("Session: ${if (isSessionActive) "Active" else "Idle"}")
            Text("Window ID: $windowId")
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("ACC: ${accValues[0].format(2)}, ${accValues[1].format(2)}, ${accValues[2].format(2)}")
            Text("GYR: ${gyrValues[0].format(2)}, ${gyrValues[1].format(2)}, ${gyrValues[2].format(2)}")
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onStart, enabled = !isSessionActive) { Text("Start") }
            Button(onClick = onStop, enabled = isSessionActive) { Text("Stop") }
        }
    }
}

private fun Float.format(decimals: Int) = "%.${decimals}f".format(this)
