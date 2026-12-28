package com.ghalgha.asms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64

object SmsCounters {
    private const val PREFIX = "recipient_"

    private fun recipientKey(number: String): String =
        PREFIX + Base64.encodeToString(number.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)

    @Synchronized
    fun reset(context: Context, numbers: Array<String>) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val editor = prefs.edit()
        numbers.forEach { number ->
            val key = recipientKey(number)
            editor.putInt("${key}_sent", 0)
                .putInt("${key}_pending", 0)
                .putInt("${key}_success", 0)
                .putInt("${key}_failure", 0)
                .putString("${key}_number", number)
        }
        editor.commit()
    }

    @Synchronized
    fun recordImmediateFailure(context: Context, number: String) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val key = recipientKey(number)
        prefs.edit()
            .putString("${key}_number", number)
            .putInt("${key}_failure", prefs.getInt("${key}_failure", 0) + 1)
            .commit()
    }

    @Synchronized
    fun onSentPart(context: Context, number: String, messageId: String, partCount: Int, success: Boolean) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val messageKey = "message_$messageId"
        if (prefs.getBoolean("${messageKey}_terminal", false)) return

        if (!success) {
            finishFailure(context, number, messageKey, "Ошибка передачи SMS оператору")
            return
        }

        val sentDone = prefs.getInt("${messageKey}_sent_done", 0) + 1
        val editor = prefs.edit().putString("${messageKey}_recipient", number)
            .putInt("${messageKey}_parts", partCount)
            .putInt("${messageKey}_sent_done", sentDone)
        if (sentDone >= partCount && !prefs.getBoolean("${messageKey}_sent_recorded", false)) {
            val key = recipientKey(number)
            editor.putInt("${key}_sent", prefs.getInt("${key}_sent", 0) + 1)
                .putInt("${key}_pending", prefs.getInt("${key}_pending", 0) + 1)
                .putString("${key}_number", number)
                .putBoolean("${messageKey}_sent_recorded", true)
        }
        editor.commit()

        val updated = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        if (updated.getBoolean("${messageKey}_sent_recorded", false)) {
            finishIfDeliveryComplete(context, number, messageKey)
        } else {
            setStatus(context, "SMS для $number передано оператору; ожидается подтверждение остальных частей.")
        }
    }

    @Synchronized
    fun onDeliveredPart(context: Context, number: String, messageId: String, partCount: Int, success: Boolean) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        val messageKey = "message_$messageId"
        if (prefs.getBoolean("${messageKey}_terminal", false)) return

        val done = prefs.getInt("${messageKey}_delivery_done", 0) + 1
        val successful = prefs.getInt("${messageKey}_delivery_success", 0) + if (success) 1 else 0
        prefs.edit()
            .putString("${messageKey}_recipient", number)
            .putInt("${messageKey}_parts", partCount)
            .putInt("${messageKey}_delivery_done", done)
            .putInt("${messageKey}_delivery_success", successful)
            .commit()

        if (done >= partCount && prefs.getBoolean("${messageKey}_sent_recorded", false)) {
            finishIfDeliveryComplete(context, number, messageKey)
        }
    }

    @Synchronized
    private fun finishIfDeliveryComplete(context: Context, number: String, messageKey: String) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        if (prefs.getBoolean("${messageKey}_terminal", false)) return
        val parts = prefs.getInt("${messageKey}_parts", 1)
        val deliveryDone = prefs.getInt("${messageKey}_delivery_done", 0)
        if (deliveryDone < parts) {
            setStatus(context, "SMS для $number передано оператору; ожидается отчёт о доставке.")
            return
        }

        val key = recipientKey(number)
        val allDelivered = prefs.getInt("${messageKey}_delivery_success", 0) == parts
        val pending = (prefs.getInt("${key}_pending", 0) - 1).coerceAtLeast(0)
        val editor = prefs.edit()
            .putInt("${key}_pending", pending)
            .putBoolean("${messageKey}_terminal", true)
        if (allDelivered) {
            editor.putInt("${key}_success", prefs.getInt("${key}_success", 0) + 1)
        } else {
            editor.putInt("${key}_failure", prefs.getInt("${key}_failure", 0) + 1)
        }
        editor.commit()
        setStatus(context, if (allDelivered) "SMS доставлено получателю $number." else "Оператор сообщил об ошибке доставки для $number.")
    }

    @Synchronized
    private fun finishFailure(context: Context, number: String, messageKey: String, description: String) {
        val prefs = context.getSharedPreferences("asms_log", Context.MODE_PRIVATE)
        if (prefs.getBoolean("${messageKey}_terminal", false)) return
        val key = recipientKey(number)
        val editor = prefs.edit()
            .putString("${messageKey}_recipient", number)
            .putBoolean("${messageKey}_terminal", true)
            .putInt("${key}_failure", prefs.getInt("${key}_failure", 0) + 1)
            .putString("${key}_number", number)
        if (prefs.getBoolean("${messageKey}_sent_recorded", false)) {
            editor.putInt("${key}_pending", (prefs.getInt("${key}_pending", 0) - 1).coerceAtLeast(0))
        }
        editor.commit()
        setStatus(context, "$description для $number.")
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
            val key = recipientKey(number)
            "$number — доставлено: ${prefs.getInt("${key}_success", 0)}, передано оператору: ${prefs.getInt("${key}_sent", 0)}, ожидает доставки: ${prefs.getInt("${key}_pending", 0)}, ошибки: ${prefs.getInt("${key}_failure", 0)}"
        }
    }

    private fun setStatus(context: Context, value: String) {
        context.getSharedPreferences("asms_log", Context.MODE_PRIVATE).edit()
            .putString("last_status", value).apply()
    }
}

class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val recipient = intent.getStringExtra("recipient") ?: return
        val messageId = intent.getStringExtra("messageId") ?: return
        val partCount = intent.getIntExtra("partCount", 1)
        val partSuccess = resultCode == Activity.RESULT_OK

        when (intent.action) {
            "com.ghalgha.asms.SMS_SENT" ->
                SmsCounters.onSentPart(context, recipient, messageId, partCount, partSuccess)
            "com.ghalgha.asms.SMS_DELIVERED" ->
                SmsCounters.onDeliveredPart(context, recipient, messageId, partCount, partSuccess)
        }
    }
}
