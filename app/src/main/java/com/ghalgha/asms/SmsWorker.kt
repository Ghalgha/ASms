package com.ghalgha.asms

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.ArrayList
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import java.util.UUID

class SmsWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val numbers = inputData.getStringArray("numbers") ?: return Result.failure()
        val minSeconds = inputData.getLong("minSeconds", 1)
        val maxSeconds = inputData.getLong("maxSeconds", 120)
        val index = inputData.getInt("recipientIndex", 0)
        val subscriptionId = inputData.getInt("subscriptionId", SubscriptionManager.INVALID_SUBSCRIPTION_ID)

        if (numbers.isEmpty() || numbers.size > 10 || numbers.any { !it.matches(Regex("^\\+?[0-9][0-9 ()-]{5,19}$")) } ||
            index !in numbers.indices || minSeconds < 1 || maxSeconds < minSeconds ||
            subscriptionId == SubscriptionManager.INVALID_SUBSCRIPTION_ID
        ) return Result.failure()

        if (isStopped) return Result.failure()
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            setStatus("Нет разрешения SEND_SMS. Расписание остановлено.")
            return Result.failure()
        }

        val prefs = applicationContext.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val recipient = numbers[index]
        val message = SmsTextGenerator.generate()
        val characterCount = message.codePointCount(0, message.length)
        if (characterCount !in 3..68) {
            setStatus("Генератор создал текст недопустимой длины ($characterCount). Отправка остановлена.")
            return Result.failure()
        }

        try {
            @Suppress("DEPRECATION")
            val manager = SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
            val parts = manager.divideMessage(message)
            val messageId = UUID.randomUUID().toString()
            val sentIntents = ArrayList<PendingIntent>()
            val deliveryIntents = ArrayList<PendingIntent>()
            parts.forEachIndexed { partIndex, _ ->
                sentIntents.add(statusPendingIntent("com.ghalgha.asms.SMS_SENT", messageId, partIndex, parts.size, recipient))
                deliveryIntents.add(statusPendingIntent("com.ghalgha.asms.SMS_DELIVERED", messageId, partIndex, parts.size, recipient))
            }

            if (parts.size > 1) {
                manager.sendMultipartTextMessage(recipient, null, parts, sentIntents, deliveryIntents)
            } else {
                manager.sendTextMessage(recipient, null, message, sentIntents.first(), deliveryIntents.first())
            }
            prefs.edit()
                .putString("last_status", "SMS для $recipient передано Android; ожидается результат отправки.")
                .apply()
        } catch (error: Exception) {
            SmsCounters.recordImmediateFailure(applicationContext, recipient)
            prefs.edit()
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
                "minSeconds" to minSeconds,
                "maxSeconds" to maxSeconds,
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

    private fun statusPendingIntent(
        action: String,
        messageId: String,
        partIndex: Int,
        partCount: Int,
        recipient: String
    ): PendingIntent {
        val requestCode = messageId.hashCode() * 31 + partIndex * 2 +
            if (action == "com.ghalgha.asms.SMS_DELIVERED") 1 else 0
        val intent = Intent(applicationContext, SmsStatusReceiver::class.java).apply {
            this.action = action
            data = Uri.parse("asms://$action/$messageId/$partIndex")
            putExtra("recipient", recipient)
            putExtra("messageId", messageId)
            putExtra("partCount", partCount)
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
