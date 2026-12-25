package com.ghalgha.asms

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class SmsWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val numbers = inputData.getStringArray("numbers") ?: return Result.failure()
        val words = inputData.getStringArray("words") ?: return Result.failure()
        val minSeconds = inputData.getLong("minSeconds", 60)
        val maxSeconds = inputData.getLong("maxSeconds", 120)
        val wordCount = inputData.getInt("wordCount", 5)
        val index = inputData.getInt("recipientIndex", 0)
        val subscriptionId = inputData.getInt("subscriptionId", SubscriptionManager.INVALID_SUBSCRIPTION_ID)

        if (numbers.isEmpty() || numbers.size > 10 || numbers.any { !it.matches(Regex("^\\+?[0-9][0-9 ()-]{5,19}$")) } ||
            words.size < 2 || words.any(String::isBlank) || index !in numbers.indices || wordCount !in 2..20 ||
            minSeconds < 60 || maxSeconds < minSeconds || maxSeconds > 86400 ||
            subscriptionId == SubscriptionManager.INVALID_SUBSCRIPTION_ID
        ) return Result.failure()

        if (isStopped) return Result.failure()
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            setStatus("Нет разрешения SEND_SMS. Расписание остановлено.")
            return Result.failure()
        }

        val prefs = applicationContext.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val recipient = numbers[index]
        val message = (1..wordCount).joinToString(" ") { words.random() }

        try {
            @Suppress("DEPRECATION")
            val manager = SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
            val parts = manager.divideMessage(message)
            val sentIntents = ArrayList<PendingIntent>()
            val deliveryIntents = ArrayList<PendingIntent>()
            parts.forEachIndexed { partIndex, _ ->
                val requestBase = (System.currentTimeMillis() % Int.MAX_VALUE).toInt() + partIndex * 2
                sentIntents.add(statusPendingIntent(
                    "com.ghalgha.asms.SMS_SENT", requestBase, recipient, timestamp, partIndex + 1, parts.size
                ))
                deliveryIntents.add(statusPendingIntent(
                    "com.ghalgha.asms.SMS_DELIVERED", requestBase + 1, recipient, timestamp, partIndex + 1, parts.size
                ))
            }

            if (parts.size > 1) {
                manager.sendMultipartTextMessage(recipient, null, parts, sentIntents, deliveryIntents)
            } else {
                manager.sendTextMessage(recipient, null, message, sentIntents.first(), deliveryIntents.first())
            }
            val oldLog = prefs.getString("history", "").orEmpty().lines().filter(String::isNotBlank)
            val entry = "$timestamp | $recipient | $message | Запрос передан Android; ожидается подтверждение."
            prefs.edit()
                .putString("history", (listOf(entry) + oldLog).take(100).joinToString("\n"))
                .putString("last_status", "Запрос SMS для $recipient передан выбранной SIM; ожидается подтверждение.")
                .apply()
        } catch (error: Exception) {
            val oldLog = prefs.getString("history", "").orEmpty().lines().filter(String::isNotBlank)
            val entry = "$timestamp | $recipient | $message | Ошибка: ${error.message ?: "неизвестная ошибка"}"
            prefs.edit()
                .putString("history", (listOf(entry) + oldLog).take(100).joinToString("\n"))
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
                "recipientIndex" to nextIndex,
                "subscriptionId" to subscriptionId
            ))
            .setInitialDelay(delay, TimeUnit.SECONDS)
            .addTag("asms")
            .build()
        if (!isStopped) {
            WorkManager.getInstance(applicationContext).enqueueUniqueWork("asms-send", ExistingWorkPolicy.APPEND, next)
        }
        return Result.success()
    }

    private fun statusPendingIntent(action: String, requestCode: Int, recipient: String, timestamp: String, part: Int, total: Int): PendingIntent {
        val intent = Intent(applicationContext, SmsStatusReceiver::class.java).apply {
            this.action = action
            putExtra("recipient", recipient)
            putExtra("timestamp", timestamp)
            putExtra("part", part)
            putExtra("total", total)
        }
        return PendingIntent.getBroadcast(
            applicationContext, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun setStatus(value: String) {
        applicationContext.getSharedPreferences("asms_log", Context.MODE_PRIVATE).edit()
            .putString("last_status", value).apply()
    }
}
