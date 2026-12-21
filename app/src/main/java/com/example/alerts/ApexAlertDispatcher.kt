package com.example.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Dispatches opt-in, throttled local Android Notification alerts for actionable signals,
 * daily drawdown kill-switch halts, and guard/filter warnings. Never auto-trades.
 */
class ApexAlertDispatcher(private val context: Context) {

    companion object {
        const val ALERTS_CHANNEL_ID = "apexpulse_alerts_channel"
        private const val COOLDOWN_MS = 25_000L
        private var lastAlertId = 8100

        /**
         * Returns true strictly when transitioning into a new rejected filter code.
         * Never re-notifies for repeated identical codes or when clearing back to PASSED.
         */
        fun shouldNotifyFilterTransition(previousCode: String, nextCode: String): Boolean {
            if (nextCode == "PASSED" || nextCode == "WARMING_UP") return false
            return !previousCode.equals(nextCode, ignoreCase = true)
        }
    }

    @Volatile
    private var lastSignalAlertMs = 0L

    @Volatile
    private var lastFilterAlertMs = 0L

    @Volatile
    private var lastFilterStateCode: String = "PASSED"

    init {
        ensureChannel()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                ALERTS_CHANNEL_ID,
                "ApexPulse সিগন্যাল অ্যালার্ট",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "অ্যাকশনেবল সিগন্যাল, কিল-সুইচ এবং ফিল্টার ব্লক নোটিফিকেশন"
            }
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    fun sendSignalAlert(pair: String, direction: String, payoutPercent: Int?, reason: String) {
        val now = System.currentTimeMillis()
        if (now - lastSignalAlertMs < COOLDOWN_MS) return
        lastSignalAlertMs = now
        val title = "ApexPulse সিগন্যাল: $direction ($pair)"
        val body = "${payoutPercent?.let { "Payout $it% • " } ?: ""}$reason"
        postNotification(title, body)
    }

    fun sendKillSwitchAlert(reason: String) {
        postNotification("ApexPulse কিল-সুইচ সক্রিয়", reason)
    }

    /**
     * Resets the tracked filter transition state back to PASSED when filters clear.
     */
    fun recordFilterStatePassed() {
        lastFilterStateCode = "PASSED"
    }

    /**
     * Sends a filter-block notification strictly on state transitions only
     * (never repeats identical notifications across consecutive frames).
     */
    fun sendFilterWarningAlert(code: String, reason: String) {
        val previous = lastFilterStateCode
        if (!shouldNotifyFilterTransition(previous, code)) return
        lastFilterStateCode = code
        lastFilterAlertMs = System.currentTimeMillis()
        postNotification("ফিল্টার ব্লক: $code", reason)
    }

    fun sendTestAlert() {
        postNotification(
            "ApexPulse টেস্ট অ্যালার্ট",
            "লোকাল নোটিফিকেশন সিস্টেম সঠিকভাবে চালু আছে।"
        )
    }

    private fun postNotification(title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, ALERTS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_apexpulse)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        try {
            val id = (++lastAlertId)
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently at runtime; fail safely without crashing
        }
    }
}
