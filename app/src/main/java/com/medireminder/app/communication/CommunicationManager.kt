package com.medireminder.app.communication

import android.content.Context
import android.os.Build
import android.os.Bundle
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.messaging.FirebaseMessaging
import java.util.UUID

/**
 * Privacy-first communication bridge. Analytics is disabled by default and only
 * enabled after an explicit user choice. Patient and health data are never sent.
 */
class CommunicationManager(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val analytics = FirebaseAnalytics.getInstance(appContext)
    private val functions = FirebaseFunctions.getInstance()

    fun analyticsConsentGranted() = prefs.getBoolean(KEY_ANALYTICS_CONSENT, false)
    fun notificationsEnabled() = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, false)

    fun installationId(): String {
        prefs.getString(KEY_INSTALLATION_ID, null)?.takeIf { it.isNotBlank() }?.let { return it }
        return UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_INSTALLATION_ID, it).apply()
        }
    }

    fun setAnalyticsConsent(enabled: Boolean, onComplete: ((Boolean) -> Unit)? = null) {
        prefs.edit().putBoolean(KEY_ANALYTICS_CONSENT, enabled).apply()
        analytics.setAnalyticsCollectionEnabled(enabled)
        if (!enabled) {
            analytics.setUserId(null)
            onComplete?.invoke(true)
            return
        }
        analytics.setUserId(installationId())
        analytics.setUserProperty("app_version", appVersion())
        analytics.logEvent("privacy_consent_granted", Bundle().apply {
            putString("consent_version", "2026-12-21-v1")
        })
        sendHeartbeat(onComplete)
    }

    fun applyStoredAnalyticsConsent() {
        val enabled = analyticsConsentGranted()
        analytics.setAnalyticsCollectionEnabled(enabled)
        analytics.setUserId(if (enabled) installationId() else null)
        if (enabled) analytics.setUserProperty("app_version", appVersion())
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
            functions.getHttpsCallable("unregisterDevice").call(
                hashMapOf("installationId" to installationId())
            ).addOnSuccessListener { onComplete?.invoke(true) }
                .addOnFailureListener { onComplete?.invoke(false) }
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
    }
}
