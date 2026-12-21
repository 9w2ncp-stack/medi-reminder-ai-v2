package com.medireminder.app.communication

import android.content.Context
import android.os.Build
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.messaging.FirebaseMessaging
import java.util.UUID

/**
 * Privacy-first communication bridge. Developer announcements are enabled by default;
 * anonymous analytics remains disabled until the user explicitly opts in. Patient and health data are never sent.
 */
class CommunicationManager(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val functions = FirebaseFunctions.getInstance("asia-southeast1")

    fun analyticsConsentGranted() = prefs.getBoolean(KEY_ANALYTICS_CONSENT, false)
    fun notificationsEnabled() = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)

    fun installationId(): String {
        prefs.getString(KEY_INSTALLATION_ID, null)?.takeIf { it.isNotBlank() }?.let { return it }
        return UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_INSTALLATION_ID, it).apply()
        }
    }

    fun setAnalyticsConsent(enabled: Boolean, onComplete: ((Boolean) -> Unit)? = null) {
        prefs.edit().putBoolean(KEY_ANALYTICS_CONSENT, enabled).apply()
        if (!enabled) {
            prefs.edit().putBoolean(KEY_DELETE_PENDING, true).apply()
            deleteAnalyticsInstallation(onComplete)
            return
        }
        sendHeartbeat(onComplete)
    }

    fun applyStoredAnalyticsConsent() {
        if (analyticsConsentGranted()) {
            sendHeartbeat()
        } else if (prefs.getBoolean(KEY_DELETE_PENDING, false)) {
            deleteAnalyticsInstallation()
        }
        if (notificationsEnabled()) {
            setNotificationsEnabled(true)
        } else if (prefs.getBoolean(KEY_NOTIFICATION_DELETE_PENDING, false)) {
            unregisterDevice()
        }
    }

    private fun deleteAnalyticsInstallation(onComplete: ((Boolean) -> Unit)? = null) {
        functions.getHttpsCallable("deleteAnalyticsInstallation").call(
            hashMapOf("installationId" to installationId())
        ).addOnSuccessListener {
            prefs.edit().putBoolean(KEY_DELETE_PENDING, false).apply()
            onComplete?.invoke(true)
        }.addOnFailureListener {
            onComplete?.invoke(false)
        }
    }

    fun sendHeartbeat(onComplete: ((Boolean) -> Unit)? = null) {
        if (!analyticsConsentGranted()) {
            onComplete?.invoke(false)
            return
        }
        val payload = hashMapOf(
            "installationId" to installationId(),
            "appVersion" to appVersion(),
            "androidSdk" to Build.VERSION.SDK_INT
        )
        functions.getHttpsCallable("recordInstallHeartbeat").call(payload)
            .addOnSuccessListener { onComplete?.invoke(true) }
            .addOnFailureListener { onComplete?.invoke(false) }
    }

    fun setNotificationsEnabled(enabled: Boolean, onComplete: ((Boolean) -> Unit)? = null) {
        prefs.edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled).apply()
        if (!enabled) {
            prefs.edit().putBoolean(KEY_NOTIFICATION_DELETE_PENDING, true).apply()
            unregisterDevice(onComplete)
            return
        }
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { token ->
                functions.getHttpsCallable("registerDevice").call(
                    hashMapOf(
                        "installationId" to installationId(),
                        "fcmToken" to token,
                        "appVersion" to appVersion()
                    )
                ).addOnSuccessListener { onComplete?.invoke(true) }
                    .addOnFailureListener { onComplete?.invoke(false) }
            }
            .addOnFailureListener { onComplete?.invoke(false) }
    }

    private fun unregisterDevice(onComplete: ((Boolean) -> Unit)? = null) {
        functions.getHttpsCallable("unregisterDevice").call(
            hashMapOf("installationId" to installationId())
        ).addOnSuccessListener {
            prefs.edit().putBoolean(KEY_NOTIFICATION_DELETE_PENDING, false).apply()
            onComplete?.invoke(true)
        }.addOnFailureListener {
            onComplete?.invoke(false)
        }
    }

    fun refreshMessagingToken(token: String) {
        if (!notificationsEnabled() || token.isBlank()) return
        functions.getHttpsCallable("registerDevice").call(
            hashMapOf(
                "installationId" to installationId(),
                "fcmToken" to token,
                "appVersion" to appVersion()
            )
        )
    }

    private fun appVersion(): String = runCatching {
        val info = if (Build.VERSION.SDK_INT >= 33) {
            appContext.packageManager.getPackageInfo(
                appContext.packageName,
                android.content.pm.PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        }
        info.versionName ?: "unknown"
    }.getOrDefault("unknown")

    companion object {
        private const val PREFS = "mymedivia_communication"
        private const val KEY_ANALYTICS_CONSENT = "analytics_consent"
        private const val KEY_NOTIFICATIONS_ENABLED = "broadcast_notifications_enabled"
        private const val KEY_INSTALLATION_ID = "anonymous_installation_id"
        private const val KEY_DELETE_PENDING = "analytics_delete_pending"
        private const val KEY_NOTIFICATION_DELETE_PENDING = "notification_delete_pending"
    }
}
