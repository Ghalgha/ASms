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
import java.util.concurrent.TimeUnit

class SmsWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            return Result.failure()
        }

        val recipients = inputData.getString("recipients").orEmpty().lines().map(String::trim).filter(String::isNotBlank).distinct()
        val words = inputData.getString("words").orEmpty().lines().map(String::trim).filter(String::isNotBlank)
        val count = inputData.getInt("count", 5).coerceIn(3, 10)
        val interval = inputData.getLong("interval", 60).coerceAtLeast(60)
        if (recipients.isEmpty() || words.size < 3) return Result.failure()

        val prefs = applicationContext.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val log = prefs.getString("history", "").orEmpty().lines().filter(String::isNotBlank).toMutableList()
        val manager = applicationContext.getSystemService(SmsManager::class.java)

        recipients.forEach { number ->
            try {
                val message = words.shuffled().take(count).joinToString(" ")
                manager.sendTextMessage(number, null, message, null, null)
                log.add(0, "$now | $number | $message | вызов отправки передан Android; доставка не подтверждена")
            } catch (error: Exception) {
                log.add(0, "$now | $number | ошибка: ${error.message}")
            }
        }
        prefs.edit().putString("history", log.take(200).joinToString("\n")).apply()

        val next = OneTimeWorkRequestBuilder<SmsWorker>()
            .setInputData(workDataOf("recipients" to recipients.joinToString("\n"), "words" to words.joinToString("\n"), "count" to count, "interval" to interval))
            .setInitialDelay(interval, TimeUnit.MINUTES)
            .addTag("asms")
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork("asms-send", ExistingWorkPolicy.APPEND, next)
        return Result.success()
    }
}
