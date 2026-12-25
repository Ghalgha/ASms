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
import kotlin.random.Random

class MainActivity : ComponentActivity() {
    private var pendingNumbers = emptyArray<String>()
    private var pendingWords = emptyArray<String>()
    private var pendingMin = 60L
    private var pendingMax = 120L
    private var pendingWordCount = 5

    private val smsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startSchedule(pendingNumbers, pendingWords, pendingMin, pendingMax, pendingWordCount)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DictionarySmsScreen(
                onStart = { numbers, words, min, max, count ->
                    pendingNumbers = numbers
                    pendingWords = words
                    pendingMin = min
                    pendingMax = max
                    pendingWordCount = count
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
                        startSchedule(numbers, words, min, max, count)
                    } else {
                        smsPermission.launch(Manifest.permission.SEND_SMS)
                    }
                },
                onStop = {
                    WorkManager.getInstance(this).cancelUniqueWork("asms-send")
                    getSharedPreferences("asms_log", MODE_PRIVATE).edit()
                        .putString("last_status", "Расписание остановлено").apply()
                },
                getHistory = {
                    val prefs = getSharedPreferences("asms_log", MODE_PRIVATE)
                    val status = prefs.getString("last_status", "Нет данных").orEmpty()
                    val history = prefs.getString("history", "").orEmpty()
                    "Статус: $status\n\nИстория отправок:\n" +
                        if (history.isBlank()) "Записей пока нет." else history
                }
            )
        }
    }

    private fun startSchedule(numbers: Array<String>, words: Array<String>, min: Long, max: Long, count: Int) {
        val delay = if (min == max) min else Random.nextLong(min, max + 1)
        getSharedPreferences("asms_log", MODE_PRIVATE).edit()
            .putString("last_status", "Запущено. Первая отправка примерно через $delay сек.").apply()
        val request = OneTimeWorkRequestBuilder<SmsWorker>()
            .setInputData(workDataOf(
                "numbers" to numbers,
                "words" to words,
                "minSeconds" to min,
                "maxSeconds" to max,
                "wordCount" to count,
                "recipientIndex" to 0
            ))
            .setInitialDelay(delay, TimeUnit.SECONDS)
            .addTag("asms")
            .build()
        WorkManager.getInstance(this).enqueueUniqueWork("asms-send", ExistingWorkPolicy.REPLACE, request)
    }
}

@Composable
private fun DictionarySmsScreen(
    onStart: (Array<String>, Array<String>, Long, Long, Int) -> Unit,
    onStop: () -> Unit,
    getHistory: () -> String
) {
    var numbersText by remember { mutableStateOf("") }
    var wordsText by remember { mutableStateOf("") }
    var minSeconds by remember { mutableStateOf("60") }
    var maxSeconds by remember { mutableStateOf("120") }
    var wordCount by remember { mutableStateOf("5") }
    var status by remember { mutableStateOf("Не запущено") }
    var consentConfirmed by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(getHistory()) }
    var confirm by remember { mutableStateOf(false) }
    var parsedNumbers by remember { mutableStateOf(emptyArray<String>()) }
    var parsedWords by remember { mutableStateOf(emptyArray<String>()) }

    MaterialTheme {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("ASms", style = MaterialTheme.typography.headlineLarge)
            OutlinedTextField(
                value = numbersText, onValueChange = { numbersText = it },
                modifier = Modifier.fillMaxWidth(), minLines = 2,
                label = { Text("Номера получателей — по одному в строке") },
                placeholder = { Text("+358401234567\n+358409876543") }
            )
            OutlinedTextField(
                value = wordsText, onValueChange = { wordsText = it },
                modifier = Modifier.fillMaxWidth(), minLines = 4,
                label = { Text("Словарь — по одному слову или фразе в строке") }
            )
            OutlinedTextField(
                value = wordCount, onValueChange = { wordCount = it.filter(Char::isDigit) },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Количество случайных слов в SMS") }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = minSeconds, onValueChange = { minSeconds = it.filter(Char::isDigit) },
                    modifier = Modifier.weight(1f), singleLine = true,
                    label = { Text("От, секунд") }
                )
                OutlinedTextField(
                    value = maxSeconds, onValueChange = { maxSeconds = it.filter(Char::isDigit) },
                    modifier = Modifier.weight(1f), singleLine = true,
                    label = { Text("До, секунд") }
                )
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Checkbox(
                    checked = consentConfirmed,
                    onCheckedChange = { consentConfirmed = it }
                )
                Text("Все указанные получатели согласились получать эти SMS.")
            }
            Button(onClick = {
                val numbers = numbersText.lines().map(String::trim).filter(String::isNotBlank).distinct()
                val words = wordsText.lines().map(String::trim).filter(String::isNotBlank)
                val min = minSeconds.toLongOrNull()
                val max = maxSeconds.toLongOrNull()
                val count = wordCount.toIntOrNull()
                when {
                    !consentConfirmed -> status = "Подтвердите согласие всех получателей."
                    numbers.isEmpty() || numbers.any { !it.matches(Regex("^\\+?[0-9][0-9 ()-]{5,19}$")) } ->
                        status = "Проверьте список телефонных номеров."
                    numbers.size > 10 -> status = "В этой версии допускается не более 10 номеров."
                    words.size < 2 -> status = "Добавьте в словарь не менее двух слов или фраз."
                    min == null || max == null || min < 60 || max < min || max > 86400 ->
                        status = "Интервал: от 60 секунд до 24 часов; верхняя граница не меньше нижней."
                    count == null || count !in 2..20 -> status = "Количество слов должно быть от 2 до 20."
                    else -> {
                        parsedNumbers = numbers.toTypedArray()
                        parsedWords = words.toTypedArray()
                        confirm = true
                    }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Запустить") }
            OutlinedButton(onClick = {
                onStop()
                status = "Расписание остановлено."
            }, modifier = Modifier.fillMaxWidth()) { Text("Остановить") }
            Text(status, style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(
                onClick = { history = getHistory() },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Обновить историю") }
            Text("История отправок", style = MaterialTheme.typography.titleMedium)
            Text(history, style = MaterialTheme.typography.bodySmall)
            Text(
                "Приложение отправляет сообщения только вручную указанным получателям, давшим согласие. " +
                    "Минимальная пауза — 60 секунд. Android может задерживать фоновые задачи, поэтому точность до секунды не гарантируется. " +
                    "Отправка выполняется по одному номеру за раз; текст для каждого сообщения генерируется из словаря.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Подтвердить запуск") },
            text = { Text(
                "Запустить повторную отправку случайных SMS на ${parsedNumbers.size} номер(а). " +
                    "Случайный интервал: $minSeconds–$maxSeconds сек., слов в сообщении: $wordCount. " +
                    "Продолжать, пока вы не нажмёте «Остановить»?"
            ) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onStart(parsedNumbers, parsedWords, minSeconds.toLong(), maxSeconds.toLong(), wordCount.toInt())
                    status = "Расписание запущено."
                }) { Text("Подтвердить") }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text("Отмена") }
            }
        )
    }
}
