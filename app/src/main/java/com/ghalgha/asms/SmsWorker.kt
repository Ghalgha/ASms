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

class SmsWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val number = inputData.getString("number").orEmpty()
        val message = inputData.getString("message").orEmpty()
        val interval = inputData.getLong("interval", 60).coerceAtLeast(15)

        if (number.isBlank() || message.isBlank()) return Result.failure()
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            applicationContext.getSharedPreferences("asms_log", Context.MODE_PRIVATE).edit()
                .putString("last_status", "Нет разрешения SEND_SMS. Расписание остановлено.")
                .apply()
            return Result.failure()
        }

        val prefs = applicationContext.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        try {
            val manager = applicationContext.getSystemService(SmsManager::class.java)
            val parts = manager.divideMessage(message)
            if (parts.size > 1) {
                manager.sendMultipartTextMessage(number, null, parts, null, null)
            } else {
                manager.sendTextMessage(number, null, message, null, null)
            }
            val oldLog = prefs.getString("history", "").orEmpty().lines().filter(String::isNotBlank)
            val entry = "$timestamp | $number | Вызов отправки передан Android; доставка не подтверждена."
            prefs.edit()
                .putString("history", (listOf(entry) + oldLog).take(100).joinToString("\n"))
                .putString("last_status", "SMS передано Android для отправки. Доставка не подтверждена.")
                .apply()
        } catch (error: Exception) {
            prefs.edit().putString("last_status", "Ошибка отправки: ${error.message}").apply()
        }

        val next = OneTimeWorkRequestBuilder<SmsWorker>()
            .setInputData(workDataOf("number" to number, "message" to message, "interval" to interval))
            .setInitialDelay(interval, TimeUnit.MINUTES)
            .addTag("asms")
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork("asms-send", ExistingWorkPolicy.APPEND, next)
        return Result.success()
    }
}
