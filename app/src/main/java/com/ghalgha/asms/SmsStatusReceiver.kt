package com.ghalgha.asms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val recipient = intent.getStringExtra("recipient") ?: "неизвестный номер"
        val timestamp = intent.getStringExtra("timestamp") ?: ""
        val part = intent.getIntExtra("part", 1)
        val total = intent.getIntExtra("total", 1)
        val isDelivery = intent.action == "com.ghalgha.asms.SMS_DELIVERED"
        val success = resultCode == Activity.RESULT_OK
        val description = when {
            isDelivery && success -> "Доставлено получателю"
            isDelivery -> "Нет подтверждения доставки (код $resultCode)"
            success -> "Отправлено оператору"
            else -> "Ошибка отправки (код $resultCode)"
        }
        val partLabel = if (total > 1) " (часть $part/$total)" else ""
        val event = "$timestamp | $recipient | $description$partLabel"
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val oldLog = prefs.getString("history", "").orEmpty().lines().filter(String::isNotBlank)
        prefs.edit()
            .putString("history", (listOf(event) + oldLog).take(100).joinToString("\n"))
            .putString("last_status", "$description для $recipient$partLabel.")
            .apply()
    }
}
