package com.ghalgha.asms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class SmsWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val numbers = inputData.getStringArray("numbers") ?: return Result.failure()
        val words = inputData.getStringArray("words") ?: return Result.failure()
        val minSeconds = inputData.getLong("minSeconds", 60).coerceAtLeast(60)
        val maxSeconds = inputData.getLong("maxSeconds", 120).coerceAtLeast(minSeconds)
        val wordCount = inputData.getInt("wordCount", 5).coerceIn(2, 20)
        val index = inputData.getInt("recipientIndex", 0)

        if (numbers.isEmpty() || numbers.size > 10 || numbers.any { !it.matches(Regex("^\\+?[0-9][0-9 ()-]{5,19}$")) } ||
            words.size < 2 || index !in numbers.indices || minSeconds < 60 || maxSeconds < minSeconds || maxSeconds > 86400
        ) return Result.failure()

        if (isStopped) return Result.failure()
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            applicationContext.getSharedPreferences("asms_log", Context.MODE_PRIVATE).edit()
                .putString("last_status", "Нет разрешения SEND_SMS. Расписание остановлено.").apply()
            return Result.failure()
        }

        val prefs = applicationContext.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val recipient = numbers[index]
        val message = (1..wordCount).joinToString(" ") { words.random() }

        try {
            val manager = applicationContext.getSystemService(SmsManager::class.java)
            val parts = manager.divideMessage(message)
            if (parts.size > 1) {
                manager.sendMultipartTextMessage(recipient, null, parts, null, null)
            } else {
                manager.sendTextMessage(recipient, null, message, null, null)
            }
            val oldLog = prefs.getString("history", "").orEmpty().lines().filter(String::isNotBlank)
            val entry = "$timestamp | $recipient | $message | Передано Android; доставка не подтверждена."
            prefs.edit()
                .putString("history", (listOf(entry) + oldLog).take(100).joinToString("\n"))
                .putString("last_status", "SMS для $recipient передано Android; доставка не подтверждена.")
                .apply()
        } catch (error: Exception) {
            val oldLog = prefs.getString("history", "").orEmpty().lines().filter(String::isNotBlank)
            val entry = "$timestamp | $recipient | $message | Ошибка: ${error.message ?: "неизвестная ошибка"}"
            prefs.edit()
                .putString("history", (listOf(entry) + oldLog).take(100).joinToString("\\n"))
                .putString("last_status", "Ошибка отправки для $recipient. Цикл остановлен.")
                .apply()
            return Result.failure()
        }

        if (isStopped) return Result.success()

        val nextIndex = (index + 1) % numbers.size
        val delay = if (minSeconds == maxSeconds) minSeconds else Random.nextLong(minSeconds, maxSeconds + 1)
        val next = OneTimeWorkRequestBuilder<SmsWorker>()
            .setInputData(workDataOf(
                "numbers" to numbers,
                "words" to words,
                "minSeconds" to minSeconds,
                "maxSeconds" to maxSeconds,
                "wordCount" to wordCount,
                "recipientIndex" to nextIndex
            ))
            .setInitialDelay(delay, TimeUnit.SECONDS)
            .addTag("asms")
            .build()
        if (!isStopped) {
            WorkManager.getInstance(applicationContext).enqueueUniqueWork("asms-send", ExistingWorkPolicy.APPEND, next)
        }
        return Result.success()
    }
}
