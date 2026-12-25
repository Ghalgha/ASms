package com.ghalgha.asms

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private var pendingNumber = ""
    private var pendingMessage = ""
    private var pendingInterval = 60L

    private val smsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startSchedule(pendingNumber, pendingMessage, pendingInterval)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SimpleSmsScreen(
            onStart = { number, message, interval ->
                pendingNumber = number
                pendingMessage = message
                pendingInterval = interval
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
                    startSchedule(number, message, interval)
                } else {
                    smsPermission.launch(Manifest.permission.SEND_SMS)
                }
            },
            onStop = {
                WorkManager.getInstance(this).cancelUniqueWork("asms-send")
                getSharedPreferences("asms_log", MODE_PRIVATE).edit()
                    .putString("last_status", "Расписание остановлено").apply()
            }
        ) }
    }

    private fun startSchedule(number: String, message: String, interval: Long) {
        getSharedPreferences("asms_log", MODE_PRIVATE).edit()
            .putString("last_status", "Запущено. Первая отправка примерно через $interval мин.")
            .apply()
        val request = OneTimeWorkRequestBuilder<SmsWorker>()
            .setInputData(workDataOf("number" to number, "message" to message, "interval" to interval))
            .setInitialDelay(interval, TimeUnit.MINUTES)
            .addTag("asms")
            .build()
        WorkManager.getInstance(this).enqueueUniqueWork("asms-send", ExistingWorkPolicy.REPLACE, request)
    }
}

@Composable
private fun SimpleSmsScreen(
    onStart: (String, String, Long) -> Unit,
    onStop: () -> Unit
) {
    var number by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var interval by remember { mutableStateOf("60") }
    var status by remember { mutableStateOf("Не запущено") }
    var confirm by remember { mutableStateOf(false) }

    MaterialTheme {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("ASms", style = MaterialTheme.typography.headlineLarge)
            OutlinedTextField(
                value = number, onValueChange = { number = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Номер телефона") },
                placeholder = { Text("+358401234567") }
            )
            OutlinedTextField(
                value = message, onValueChange = { message = it },
                modifier = Modifier.fillMaxWidth(), minLines = 3,
                label = { Text("Текст SMS") }
            )
            OutlinedTextField(
                value = interval, onValueChange = { interval = it.filter(Char::isDigit) },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Интервал в минутах (от 15)") }
            )
            Button(
                onClick = {
                    val minutes = interval.toLongOrNull()
                    when {
                        !number.matches(Regex("^\\+?[0-9][0-9 ()-]{5,19}$")) -> status = "Введите корректный номер."
                        message.isBlank() -> status = "Введите текст сообщения."
                        minutes == null || minutes < 15 -> status = "Минимальный интервал — 15 минут."
                        else -> confirm = true
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Запустить") }
            OutlinedButton(onClick = {
                onStop()
                status = "Расписание остановлено."
            }, modifier = Modifier.fillMaxWidth()) { Text("Остановить") }
            Text(status, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Первая отправка произойдёт после указанной задержки. Android может сдвигать время фоновой работы. " +
                    "Используйте номер только с согласия получателя; оператор может взимать плату за SMS.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Подтвердить запуск") },
            text = { Text("Отправлять указанное SMS на номер $number каждые $interval минут?") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onStart(number.trim(), message, interval.toLong())
                    status = "Расписание запущено."
                }) { Text("Подтвердить") }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text("Отмена") }
            }
        )
    }
}
