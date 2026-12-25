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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
            var refresh by remember { mutableIntStateOf(0) }
            ASmsScreen(
                history = {
                    refresh
                    getSharedPreferences("asms_log", MODE_PRIVATE)
                        .getString("history", "").orEmpty()
                        .lines().filter(String::isNotBlank)
                },
                onStart = { recipients, words, count, interval ->
                    pendingRecipients = recipients
                    pendingWords = words
                    pendingCount = count
                    pendingInterval = interval
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
                        enqueueJob(recipients, words, count, interval)
                    } else permission.launch(Manifest.permission.SEND_SMS)
                },
                onStop = {
                    WorkManager.getInstance(this).cancelUniqueWork("asms-send")
                    getSharedPreferences("asms_log", MODE_PRIVATE).edit()
                        .putString("last_status", "Расписание остановлено").apply()
                    refresh++
                },
                onRefresh = { refresh++ }
            )
        }
    }

    private fun enqueueJob(recipients: String, words: String, count: Int, interval: Long) {
        getSharedPreferences("asms_log", MODE_PRIVATE).edit()
            .putString("last_status", "Активно. Первая отправка через $interval мин.")
            .apply()
        val request = OneTimeWorkRequestBuilder<SmsWorker>()
            .setInputData(workDataOf("recipients" to recipients, "words" to words, "count" to count, "interval" to interval))
            .setInitialDelay(interval, TimeUnit.MINUTES)
            .addTag("asms")
            .build()
        WorkManager.getInstance(this).enqueueUniqueWork("asms-send", ExistingWorkPolicy.REPLACE, request)
    }
}

@Composable
private fun ASmsScreen(
    history: () -> List<String>,
    onStart: (String, String, Int, Long) -> Unit,
    onStop: () -> Unit,
    onRefresh: () -> Unit
) {
    var recipients by remember { mutableStateOf("") }
    var words by remember { mutableStateOf("привет\nкак\nдела\nсегодня\nхорошо\nвстреча\nпогода") }
    var count by remember { mutableStateOf("5") }
    var interval by remember { mutableStateOf("60") }
    var status by remember { mutableStateOf("Готово к настройке") }
    var showConfirm by remember { mutableStateOf(false) }
    var logItems by remember { mutableStateOf(emptyList<String>()) }

    MaterialTheme {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text("ASms", style = MaterialTheme.typography.headlineLarge)
            Text("Автоматическая отправка SMS", style = MaterialTheme.typography.titleMedium)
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
                val dictionary = words.lines().map(String::trim).filter(String::isNotBlank).distinct()
                val n = count.toIntOrNull()
                val delay = interval.toLongOrNull()
                when {
                    numbers.isEmpty() -> status = "Введите хотя бы один номер."
                    numbers.any { !it.matches(Regex("^\\+?[0-9][0-9 ()-]{5,19}$")) } -> status = "Проверьте формат номеров. Используйте международный формат, например +358401234567."
                    dictionary.size < 3 -> status = "Добавьте минимум три разных слова."
                    n == null || n !in 3..10 -> status = "Количество слов должно быть от 3 до 10."
                    delay == null || delay < 60 -> status = "Интервал должен быть не меньше 60 минут."
                    else -> showConfirm = true
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Настроить отправку") }
            OutlinedButton(onClick = { onStop(); status = "Расписание остановлено." }, modifier = Modifier.fillMaxWidth()) { Text("Остановить") }
            Spacer(Modifier.height(12.dp))
            Text(status, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("История отправок", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { logItems = history(); onRefresh() }) { Text("Обновить") }
            }
            if (logItems.isEmpty()) {
                Text("Записей пока нет.", style = MaterialTheme.typography.bodyMedium)
            } else {
                logItems.take(50).forEach { entry ->
                    Text(entry, style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Расписание повторяется автоматически. Используйте только номера адресатов, которые явно согласились получать такие сообщения. Оператор может взимать плату за SMS.")
        }
    }

    if (showConfirm) {
        val numberList = recipients.lines().map(String::trim).filter(String::isNotBlank).distinct()
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("Подтвердите расписание") },
            text = { Text("Будет отправляться одно SMS каждому из ${numberList.size} указанных номеров каждые ${interval} минут. Продолжайте только если все получатели дали согласие.") },
            confirmButton = {
                TextButton(onClick = {
                    showConfirm = false
                    onStart(numberList.joinToString("\n"), words.lines().map(String::trim).filter(String::isNotBlank).distinct().joinToString("\n"), count.toInt(), interval.toLong())
                    status = "Расписание сохранено. Первая отправка не раньше чем через ${interval} минут."
                }) { Text("Подтвердить и запустить") }
            },
            dismissButton = { TextButton(onClick = { showConfirm = false }) { Text("Отмена") } }
        )
    }
}
