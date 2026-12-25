package com.ghalgha.asms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64

object SmsCounters {
    private const val PREFIX = "recipient_"

    @Synchronized
    fun reset(context: Context, numbers: Array<String>) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val editor = prefs.edit()
        numbers.forEach { number ->
            val key = PREFIX + Base64.encodeToString(number.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)
            editor.putInt("${key}_success", 0)
                .putInt("${key}_failure", 0)
                .putString("${key}_number", number)
        }
        editor.apply()
    }

    @Synchronized
    fun record(context: Context, number: String, success: Boolean) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val key = PREFIX + Base64.encodeToString(number.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)
        val counter = if (success) "${key}_success" else "${key}_failure"
        prefs.edit()
            .putString("${key}_number", number)
            .putInt(counter, prefs.getInt(counter, 0) + 1)
            .apply()
    }

    fun summary(context: Context): String {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val numbers = prefs.all.keys
            .filter { it.startsWith(PREFIX) && it.endsWith("_number") }
            .mapNotNull { prefs.getString(it, null) }
            .distinct()
            .sorted()
        if (numbers.isEmpty()) return "Статистика пока отсутствует."
        return numbers.joinToString("\n") { number ->
            val key = PREFIX + Base64.encodeToString(number.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)
            "$number — успешно: ${prefs.getInt("${key}_success", 0)}, неудачно: ${prefs.getInt("${key}_failure", 0)}"
        }
    }
}

class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "com.ghalgha.asms.SMS_SENT") return

        val recipient = intent.getStringExtra("recipient") ?: return
        val success = resultCode == Activity.RESULT_OK
        SmsCounters.record(context, recipient, success)

        val description = if (success) "Отправлено оператору" else "Ошибка отправки (код $resultCode)"
        context.getSharedPreferences("asms_log", Context.MODE_PRIVATE).edit()
            .putString("last_status", "$description для $recipient.")
            .apply()
    }
}
