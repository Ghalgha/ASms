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
    private var pendingRecipients = ""
    private var pendingWords = ""
    private var pendingCount = 5
    private var pendingInterval = 60L

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) enqueueJob(pendingRecipients, pendingWords, pendingCount, pendingInterval)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ASmsScreen(
                onStart = { recipients, words, count, interval ->
                    pendingRecipients = recipients
                    pendingWords = words
                    pendingCount = count
                    pendingInterval = interval
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
                        enqueueJob(recipients, words, count, interval)
                    } else permission.launch(Manifest.permission.SEND_SMS)
                },
                onStop = { WorkManager.getInstance(this).cancelUniqueWork("asms-send") }
            )
        }
    }

    private fun enqueueJob(recipients: String, words: String, count: Int, interval: Long) {
        val request = OneTimeWorkRequestBuilder<SmsWorker>()
            .setInputData(workDataOf("recipients" to recipients, "words" to words, "count" to count, "interval" to interval))
            .setInitialDelay(interval, TimeUnit.MINUTES)
            .addTag("asms")
            .build()
        WorkManager.getInstance(this).enqueueUniqueWork("asms-send", ExistingWorkPolicy.REPLACE, request)
    }
}

@Composable
private fun ASmsScreen(onStart: (String, String, Int, Long) -> Unit, onStop: () -> Unit) {
    var recipients by remember { mutableStateOf("") }
    var words by remember { mutableStateOf("привет\nкак\nдела\nсегодня\nхорошо\nвстреча\nпогода") }
    var count by remember { mutableStateOf("5") }
    var interval by remember { mutableStateOf("60") }
    var status by remember { mutableStateOf("Готово к настройке") }

    MaterialTheme {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text("ASms", style = MaterialTheme.typography.headlineLarge)
            Text("SMS со случайными словами", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(18.dp))
            Text("Номера получателей — по одному на строку")
            OutlinedTextField(recipients, { recipients = it }, Modifier.fillMaxWidth(), minLines = 2,
                placeholder = { Text("+358401234567") })
            Spacer(Modifier.height(12.dp))
            Text("Словарь — по одному слову на строку")
            OutlinedTextField(words, { words = it }, Modifier.fillMaxWidth(), minLines = 5)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(count, { count = it }, label = { Text("Количество слов (3–10)") })
            OutlinedTextField(interval, { interval = it }, label = { Text("Интервал в минутах (минимум 60)") })
            Spacer(Modifier.height(16.dp))
            Button(onClick = {
                val numbers = recipients.lines().map(String::trim).filter(String::isNotBlank).distinct()
                val dictionary = words.lines().map(String::trim).filter(String::isNotBlank)
                val n = count.toIntOrNull()?.coerceIn(3, 10) ?: 5
                val delay = interval.toLongOrNull()?.coerceAtLeast(60) ?: 60
                if (numbers.isEmpty() || dictionary.size < 3) {
                    status = "Укажите хотя бы один номер и минимум три слова."
                } else {
                    onStart(numbers.joinToString("\n"), dictionary.joinToString("\n"), n, delay)
                    status = "Задание запланировано. Android запросит разрешение на SMS."
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Запустить") }
            OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Text("Остановить") }
            Spacer(Modifier.height(12.dp))
            Text(status)
            Spacer(Modifier.height(12.dp))
            Text("Отправляйте сообщения только адресатам, согласившимся их получать. Отправка выполняется не чаще одного раза в час.")
        }
    }
}
