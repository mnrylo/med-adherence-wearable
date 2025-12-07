package com.medmon.wear.presentation
import android.view.WindowManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.medmon.wear.presentation.service.ImuCollectorService

class MainActivity : ComponentActivity() {

    private var isSessionActive by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            MaterialTheme {
                MainScreen(
                    isSessionActive = isSessionActive,
                    onStart = { startImuService() },
                    onStop = { stopImuService() }
                )
            }
        }
    }

    private fun startImuService() {
        if (isSessionActive) return
        val intent = Intent(this, ImuCollectorService::class.java).apply {
            action = ImuCollectorService.ACTION_START
        }
        startService(intent)
        isSessionActive = true
    }

    private fun stopImuService() {
        if (!isSessionActive) return
        val intent = Intent(this, ImuCollectorService::class.java).apply {
            action = ImuCollectorService.ACTION_STOP
        }
        startService(intent)
        isSessionActive = false
    }
}

@Composable
fun MainScreen(
    isSessionActive: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Medication Monitor (Wear)")
            Text("Session: ${if (isSessionActive) "Active" else "Idle"}")
        }

        // (Opcional: aqui poderia mostrar valores de ACC/GYR se a Activity
        //  recebesse updates do serviço via shared ViewModel/State)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onStart, enabled = !isSessionActive) { Text("Start") }
            Button(onClick = onStop, enabled = isSessionActive) { Text("Stop") }
        }
    }
}
