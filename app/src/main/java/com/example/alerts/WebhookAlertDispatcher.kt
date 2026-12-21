package com.example.alerts

import com.example.domain.ScannerSettings
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed class WebhookDeliveryResult {
    data class Sent(val targets: List<String>) : WebhookDeliveryResult()
    data class Failed(val reason: String) : WebhookDeliveryResult()
    data object NotConfigured : WebhookDeliveryResult()
}

/**
 * Feature D: Opt-in Telegram Bot & Custom/Discord Webhook Dispatcher.
 * - Executes strictly on Dispatchers.IO with bounded 5s connect/read timeouts.
 * - Zero hardcoded tokens/URLs; reads strictly from user-configured ScannerSettings.
 * - Notification-only: never initiates or automates trades.
 */
object WebhookAlertDispatcher {

    private const val SIGNAL_COOLDOWN_MS = 20_000L

    @Volatile
    private var lastAutoDispatchMs: Long = 0L

    fun isConfigured(settings: ScannerSettings): Boolean {
        val hasTelegram = settings.telegramBotToken.isNotBlank() && settings.telegramChatId.isNotBlank()
        val hasWebhook = settings.customWebhookUrl.trim().startsWith("https://", ignoreCase = true)
        return hasTelegram || hasWebhook
    }

    fun maskSecret(secret: String): String {
        val trimmed = secret.trim()
        if (trimmed.isEmpty()) return "--"
        if (trimmed.length <= 8) return "****"
        return "${trimmed.take(4)}...${trimmed.takeLast(4)}"
    }

    suspend fun dispatchSignalIfAllowed(
        settings: ScannerSettings,
        pair: String,
        direction: String,
        payoutPercent: Int?,
        confluencePercent: Int,
        reason: String
    ): WebhookDeliveryResult {
        if (!settings.webhookEnabled || !isConfigured(settings)) {
            return WebhookDeliveryResult.NotConfigured
        }
        val now = System.currentTimeMillis()
        if (now - lastAutoDispatchMs < SIGNAL_COOLDOWN_MS) {
            return WebhookDeliveryResult.NotConfigured
        }
        lastAutoDispatchMs = now

        val msg = buildString {
            append("ApexPulse Signal: ").append(direction).append(" | ").append(pair)
            payoutPercent?.let { append(" | Payout: ").append(it).append("%") }
            if (confluencePercent > 0) append(" | Confluence: ").append(confluencePercent).append("%")
            append("\n").append(reason)
        }
        return dispatchMessage(settings, msg)
    }

    suspend fun sendTestWebhook(settings: ScannerSettings): WebhookDeliveryResult {
        if (!isConfigured(settings)) return WebhookDeliveryResult.NotConfigured
        return dispatchMessage(
            settings = settings,
            message = "ApexPulse Test Alert: Webhook & Telegram dispatcher is active (Manual-only signal alerts)."
        )
    }

    suspend fun dispatchMessage(
        settings: ScannerSettings,
        message: String
    ): WebhookDeliveryResult = withContext(Dispatchers.IO) {
        val sentTargets = mutableListOf<String>()
        val errors = mutableListOf<String>()

        val botToken = settings.telegramBotToken.trim()
        val chatId = settings.telegramChatId.trim()
        if (botToken.isNotBlank() && chatId.isNotBlank()) {
            val tgUrl = "https://api.telegram.org/bot$botToken/sendMessage"
            val payload = """{"chat_id":${jsonString(chatId)},"text":${jsonString(message)}}"""
            val res = postJson(tgUrl, payload)
            if (res == null) {
                sentTargets.add("Telegram")
            } else {
                errors.add("Telegram: $res")
            }
        }

        val customUrl = settings.customWebhookUrl.trim()
        if (customUrl.isNotBlank()) {
            if (!customUrl.startsWith("https://", ignoreCase = true)) {
                errors.add("Webhook must start with https://")
            } else {
                val payload = """{"username":"ApexPulse Quant","content":${jsonString(message)}}"""
                val res = postJson(customUrl, payload)
                if (res == null) {
                    sentTargets.add("Webhook")
                } else {
                    errors.add("Webhook: $res")
                }
            }
        }

        when {
            sentTargets.isNotEmpty() && errors.isEmpty() -> WebhookDeliveryResult.Sent(sentTargets)
            sentTargets.isNotEmpty() -> WebhookDeliveryResult.Sent(sentTargets)
            errors.isNotEmpty() -> WebhookDeliveryResult.Failed(errors.joinToString(" | "))
            else -> WebhookDeliveryResult.NotConfigured
        }
    }

    private fun postJson(endpointUrl: String, jsonBody: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(endpointUrl)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 5000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(jsonBody)
                writer.flush()
            }
            val code = conn.responseCode
            if (code in 200..299) null else "HTTP $code"
        } catch (e: Exception) {
            e.message ?: "Network error"
        } finally {
            conn?.disconnect()
        }
    }

    private fun jsonString(value: String): String {
        val escaped = buildString(value.length + 8) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }
        return "\"$escaped\""
    }
}
