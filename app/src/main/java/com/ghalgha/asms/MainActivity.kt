package com.ghalgha.asms

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Bundle
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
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

data class SimOption(val subscriptionId: Int, val label: String)

class MainActivity : ComponentActivity() {
    private var pendingNumbers = emptyArray<String>()
    private var pendingWords = emptyArray<String>()
    private var pendingMin = 60L
    private var pendingMax = 120L
    private var pendingWordCount = 5
    private var pendingSubscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID

    private val smsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startSchedule(pendingNumbers, pendingWords, pendingMin, pendingMax, pendingWordCount, pendingSubscriptionId)
    }

    private val phonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // The UI reload button refreshes the SIM list after the permission dialog.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var sims by remember { mutableStateOf(loadSims()) }
            var selectedSimId by remember {
                mutableIntStateOf(sims.firstOrNull()?.subscriptionId ?: SubscriptionManager.INVALID_SUBSCRIPTION_ID)
            }
            DictionarySmsScreen(
                sims = sims,
                selectedSimId = selectedSimId,
                onSelectSim = { selectedSimId = it },
                onReloadSims = {
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                        sims = loadSims()
                        if (sims.none { it.subscriptionId == selectedSimId }) {
                            selectedSimId = sims.firstOrNull()?.subscriptionId ?: SubscriptionManager.INVALID_SUBSCRIPTION_ID
                        }
                    } else {
                        phonePermission.launch(Manifest.permission.READ_PHONE_STATE)
                    }
                },
                onStart = { numbers, words, min, max, count, subscriptionId ->
                    pendingNumbers = numbers
                    pendingWords = words
                    pendingMin = min
                    pendingMax = max
                    pendingWordCount = count
                    pendingSubscriptionId = subscriptionId
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
                        startSchedule(numbers, words, min, max, count, subscriptionId)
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

    @SuppressLint("MissingPermission")
    private fun loadSims(): List<SimOption> {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return emptyList()
        return try {
            val manager = getSystemService(SubscriptionManager::class.java)
            manager.activeSubscriptionInfoList.orEmpty().map { info: SubscriptionInfo ->
                val slot = info.simSlotIndex + 1
                SimOption(info.subscriptionId, "SIM $slot — ${info.carrierName ?: info.displayName}")
            }
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    private fun startSchedule(numbers: Array<String>, words: Array<String>, min: Long, max: Long, count: Int, subscriptionId: Int) {
        if (subscriptionId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            getSharedPreferences("asms_log", MODE_PRIVATE).edit()
                .putString("last_status", "Не выбрана активная SIM-карта.").apply()
            return
        }
        val delay = if (min == max) min else Random.nextLong(min, max + 1)
        getSharedPreferences("asms_log", MODE_PRIVATE).edit()
            .putString("last_status", "Запущено через выбранную SIM. Первая отправка примерно через $delay сек.").apply()
        val request = OneTimeWorkRequestBuilder<SmsWorker>()
            .setInputData(workDataOf(
                "numbers" to numbers,
                "words" to words,
                "minSeconds" to min,
                "maxSeconds" to max,
                "wordCount" to count,
                "recipientIndex" to 0,
                "subscriptionId" to subscriptionId
            ))
            .setInitialDelay(delay, TimeUnit.SECONDS)
            .addTag("asms")
            .build()
        WorkManager.getInstance(this).enqueueUniqueWork("asms-send", ExistingWorkPolicy.REPLACE, request)
    }
}

@Composable
private fun DictionarySmsScreen(
    sims: List<SimOption>,
    selectedSimId: Int,
    onSelectSim: (Int) -> Unit,
    onReloadSims: () -> Unit,
    onStart: (Array<String>, Array<String>, Long, Long, Int, Int) -> Unit,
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
    var simMenuExpanded by remember { mutableStateOf(false) }
    var parsedNumbers by remember { mutableStateOf(emptyArray<String>()) }
    var parsedWords by remember { mutableStateOf(emptyArray<String>()) }

    MaterialTheme {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("ASms", style = MaterialTheme.typography.headlineLarge)
            Text("SIM-карта для отправки", style = MaterialTheme.typography.titleMedium)
            Box {
                OutlinedButton(onClick = { simMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(sims.firstOrNull { it.subscriptionId == selectedSimId }?.label ?: "SIM не выбрана")
                }
                DropdownMenu(expanded = simMenuExpanded, onDismissRequest = { simMenuExpanded = false }) {
                    sims.forEach { sim ->
                        DropdownMenuItem(
                            text = { Text(sim.label) },
                            onClick = { onSelectSim(sim.subscriptionId); simMenuExpanded = false }
                        )
                    }
                }
            }
            OutlinedButton(onClick = onReloadSims, modifier = Modifier.fillMaxWidth()) { Text("Обновить список SIM") }
            if (sims.isEmpty()) {
                Text("Активные SIM не обнаружены. Разрешите доступ к состоянию телефона и обновите список. Для отправки SMS нужна активная SIM с поддержкой SMS.")
            }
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
                Checkbox(checked = consentConfirmed, onCheckedChange = { consentConfirmed = it })
                Text("Все указанные получатели согласились получать эти SMS.")
            }
            Button(onClick = {
                val numbers = numbersText.lines().map(String::trim).filter(String::isNotBlank).distinct()
                val words = wordsText.lines().map(String::trim).filter(String::isNotBlank)
                val min = minSeconds.toLongOrNull()
                val max = maxSeconds.toLongOrNull()
                val count = wordCount.toIntOrNull()
                when {
                    sims.none { it.subscriptionId == selectedSimId } -> status = "Выберите активную SIM-карту."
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
            OutlinedButton(onClick = { history = getHistory() }, modifier = Modifier.fillMaxWidth()) { Text("Обновить историю") }
            Text("История отправок", style = MaterialTheme.typography.titleMedium)
            Text(history, style = MaterialTheme.typography.bodySmall)
            Text(
                "Приложение отправляет сообщения только вручную указанным получателям, давшим согласие. " +
                    "Выбранная SIM используется для всей очереди. Минимальная пауза — 60 секунд. Android может задерживать фоновые задачи. " +
                    "В истории отдельно отображаются подтверждение отправки оператору и подтверждение доставки, если оператор его предоставляет.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Подтвердить запуск") },
            text = { Text(
                "Отправлять SMS через ${sims.first { it.subscriptionId == selectedSimId }.label} на ${parsedNumbers.size} номер(а). " +
                    "Случайный интервал: $minSeconds–$maxSeconds сек., слов в сообщении: $wordCount. Продолжать до остановки?"
            ) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onStart(parsedNumbers, parsedWords, minSeconds.toLong(), maxSeconds.toLong(), wordCount.toInt(), selectedSimId)
                    status = "Расписание запущено."
                }) { Text("Подтвердить") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } }
        )
    }
}
