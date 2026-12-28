package com.ghalgha.asms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64

object SmsCounters {
    private const val PREFIX = "recipient_"

    private fun key(number: String) =
        PREFIX + Base64.encodeToString(number.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)

    @Synchronized
    fun reset(context: Context, numbers: Array<String>) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val edit = prefs.edit()
        numbers.forEach { number ->
            val k = key(number)
            edit.putInt("${k}_sent", 0).putInt("${k}_pending", 0)
                .putInt("${k}_success", 0).putInt("${k}_failure", 0)
                .putString("${k}_number", number)
        }
        edit.apply()
    }

    @Synchronized
    fun recordImmediateFailure(context: Context, number: String) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val k = key(number)
        prefs.edit().putString("${k}_number", number)
            .putInt("${k}_failure", prefs.getInt("${k}_failure", 0) + 1).apply()
    }

    @Synchronized
    fun onSent(context: Context, number: String, id: String, success: Boolean) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val message = "message_$id"
        if (prefs.getBoolean("${message}_terminal", false)) return
        if (!success) {
            finish(context, number, message, false, "Ошибка передачи SMS оператору")
            return
        }
        if (prefs.getBoolean("${message}_sent_recorded", false)) return
        val k = key(number)
        prefs.edit().putString("${k}_number", number)
            .putInt("${k}_sent", prefs.getInt("${k}_sent", 0) + 1)
            .putInt("${k}_pending", prefs.getInt("${k}_pending", 0) + 1)
            .putBoolean("${message}_sent_recorded", true).apply()
        if (prefs.contains("${message}_delivery_result")) {
            finish(context, number, message, prefs.getBoolean("${message}_delivery_result", false),
                if (prefs.getBoolean("${message}_delivery_result", false)) "SMS доставлено получателю $number" else "Ошибка доставки SMS получателю $number")
        } else {
            setStatus(context, "SMS для $number передано оператору; ожидается подтверждение доставки.")
        }
    }

    @Synchronized
    fun onDelivered(context: Context, number: String, id: String, success: Boolean) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val message = "message_$id"
        if (prefs.getBoolean("${message}_terminal", false)) return
        if (!prefs.getBoolean("${message}_sent_recorded", false)) {
            prefs.edit().putBoolean("${message}_delivery_result", success).apply()
            return
        }
        finish(context, number, message, success,
            if (success) "SMS доставлено получателю $number" else "Ошибка доставки SMS получателю $number")
    }

    @Synchronized
    private fun finish(context: Context, number: String, message: String, delivered: Boolean, status: String) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        if (prefs.getBoolean("${message}_terminal", false)) return
        val k = key(number)
        val edit = prefs.edit().putString("${k}_number", number)
            .putBoolean("${message}_terminal", true)
        if (prefs.getBoolean("${message}_sent_recorded", false)) {
            edit.putInt("${k}_pending", (prefs.getInt("${k}_pending", 0) - 1).coerceAtLeast(0))
        }
        val counter = if (delivered) "${k}_success" else "${k}_failure"
        edit.putInt(counter, prefs.getInt(counter, 0) + 1).apply()
        setStatus(context, status)
    }

    fun summary(context: Context): String {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val numbers = prefs.all.keys.filter { it.startsWith(PREFIX) && it.endsWith("_number") }
            .mapNotNull { prefs.getString(it, null) }.distinct().sorted()
        if (numbers.isEmpty()) return "Статистика пока отсутствует."
        return numbers.joinToString("\n") { number ->
            val k = key(number)
            "$number — доставлено: ${prefs.getInt("${k}_success", 0)}, передано оператору: ${prefs.getInt("${k}_sent", 0)}, ожидает доставки: ${prefs.getInt("${k}_pending", 0)}, ошибки: ${prefs.getInt("${k}_failure", 0)}"
        }
    }

    private fun setStatus(context: Context, value: String) {
        context.getSharedPreferences("asms_log", Context.MODE_PRIVATE).edit()
            .putString("last_status", value).apply()
    }
}

class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val number = intent.getStringExtra("recipient") ?: return
        val id = intent.getStringExtra("messageId") ?: return
        val success = resultCode == Activity.RESULT_OK
        when (intent.action) {
            "com.ghalgha.asms.SMS_SENT" -> SmsCounters.onSent(context, number, id, success)
            "com.ghalgha.asms.SMS_DELIVERED" -> SmsCounters.onDelivered(context, number, id, success)
        }
    }
}
