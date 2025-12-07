package com.medmon.wear.presentation.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.android.gms.wearable.Wearable
import com.medmon.wear.R
import com.medmon.wear.presentation.model.ImuWindow
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

class ImuCollectorService : Service(), SensorEventListener {

    companion object {
        const val ACTION_START = "com.medmon.wear.ACTION_START_IMU"
        const val ACTION_STOP = "com.medmon.wear.ACTION_STOP_IMU"

        private const val NOTIFICATION_CHANNEL_ID = "imu_collection_channel"
        private const val NOTIFICATION_ID = 1

        //conversão rad/s -> deg/s
        private const val RAD_TO_DEG = (180f / Math.PI.toFloat())
    }

    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var gyroscope: Sensor? = null

//    private val accBuffer = mutableListOf<FloatArray>()
//    private val gyrBuffer = mutableListOf<FloatArray>()
    private val windowBuffer = mutableListOf<FloatArray>()
    private var latestAcc = floatArrayOf(0f,0f,0f)
    private var latestGyr = floatArrayOf(0f,0f,0f)
    private var windowId: Int = 0
    private val sessionId: String = "S_WEAR_TEMP" // depois a gente sincroniza isso com o mobile

    override fun onCreate() {
        super.onCreate()
        Log.d("ImuCollectorService", "onCreate")

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startCollecting()
            ACTION_STOP -> stopCollecting()
        }
        // Se o sistema matar o serviço, não precisa recriar automaticamente
        return START_NOT_STICKY
    }

    private fun startCollecting() {
        Log.d("ImuCollectorService", "startCollecting")
        windowBuffer.clear()
        windowId = 0
        latestAcc = floatArrayOf(0f, 0f, 0f)
        latestGyr = floatArrayOf(0f, 0f, 0f)

        // Foreground notification
        val notification = buildNotification()
        startForeground(NOTIFICATION_ID, notification)

        accelerometer?.also {
            sensorManager.registerListener(this, it, 10_000) // ~100 Hz
        }
        gyroscope?.also {
            sensorManager.registerListener(this, it, 10_000)
        }
    }

    private fun stopCollecting() {
        Log.d("ImuCollectorService", "stopCollecting")

        sensorManager.unregisterListener(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d("ImuCollectorService", "onDestroy")
        sensorManager.unregisterListener(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(event: android.hardware.SensorEvent?) {
        if (event == null) return

        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                // Atualiza último ACC
                latestAcc = event.values.clone()

                // Cria uma linha com ACC + último GYR conhecido (já em deg/s)
                val row = floatArrayOf(
                    latestAcc[0], latestAcc[1], latestAcc[2],
                    latestGyr[0], latestGyr[1], latestGyr[2]
                )

                windowBuffer.add(row)
            }
            Sensor.TYPE_GYROSCOPE -> {
                // Converte rad/s -> deg/s
                latestGyr = floatArrayOf(
                    event.values[0] * RAD_TO_DEG,
                    event.values[1] * RAD_TO_DEG,
                    event.values[2] * RAD_TO_DEG
                )
            }
        }

        // Quando tivermos 75 linhas, montamos a janela
        if (windowBuffer.size >= 75) {
            val dataList = mutableListOf<List<Float>>()
            for (i in 0 until 75) {
                val r = windowBuffer[i]
                dataList.add(
                    listOf(
                        r[0], r[1], r[2],
                        r[3], r[4], r[5]
                    )
                )
            }

            // Remove as 75 primeiras linhas do buffer
            repeat(75) {
                windowBuffer.removeAt(0)
            }

            val imuWindow = ImuWindow(
                session_id = sessionId,
                window_id = windowId,
                fs = 100,
                n_samples = 75,
                timestamp = Instant.now().toString(),
                data = dataList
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
                if (nodes.isEmpty()) {
                    Log.w("ImuCollectorService", "No connected nodes to send IMU")
                }
                nodes.forEach { node ->
                    messageClient.sendMessage(
                        node.id,
                        "/imu/window",
                        json.toString().toByteArray()
                    )
                }
            }
            .addOnFailureListener { e ->
                Log.e("ImuCollectorService", "Error sending IMU: ${e.message}", e)
            }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "IMU Collection"
            val descriptionText = "Collecting IMU data for medication monitoring"
            val importance = NotificationManager.IMPORTANCE_LOW
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID, name, importance
            ).apply {
                description = descriptionText
            }

            val notificationManager: NotificationManager =
                getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("IMU collection active")
            .setContentText("Collecting accelerometer and gyroscope data")
            .setSmallIcon(R.drawable.ic_launcher_foreground) // usa o ícone padrão
            .setOngoing(true)
            .build()
    }
}
