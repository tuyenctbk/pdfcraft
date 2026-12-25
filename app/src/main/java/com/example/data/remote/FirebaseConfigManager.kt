package com.example.data.remote

import android.content.Context
import android.os.Bundle
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages Firebase Remote Config and Analytics settings for PDFCraft.
 */
object FirebaseConfigManager {
    private const val TAG = "FirebaseConfigManager"

    private val _isAdMobEnabled = MutableStateFlow(false)
    val isAdMobEnabled: StateFlow<Boolean> = _isAdMobEnabled.asStateFlow()

    private val _bannerAdUnitId = MutableStateFlow("")
    val bannerAdUnitId: StateFlow<String> = _bannerAdUnitId.asStateFlow()

    private val _interstitialAdUnitId = MutableStateFlow("")
    val interstitialAdUnitId: StateFlow<String> = _interstitialAdUnitId.asStateFlow()

    private val _ratePromptThreshold = MutableStateFlow(8)
    val ratePromptThreshold: StateFlow<Int> = _ratePromptThreshold.asStateFlow()

    private val _sharePromptThreshold = MutableStateFlow(16)
    val sharePromptThreshold: StateFlow<Int> = _sharePromptThreshold.asStateFlow()

    private val _appShareUrl = MutableStateFlow(
        "https://play.google.com/store/apps/details?id=${com.example.BuildConfig.APPLICATION_ID}"
    )
    val appShareUrl: StateFlow<String> = _appShareUrl.asStateFlow()

    private val _latestVersionCode = MutableStateFlow(com.example.BuildConfig.VERSION_CODE)
    val latestVersionCode: StateFlow<Int> = _latestVersionCode.asStateFlow()

    private val _latestVersionName = MutableStateFlow(com.example.BuildConfig.VERSION_NAME)
    val latestVersionName: StateFlow<String> = _latestVersionName.asStateFlow()

    private val _updateReleaseNotes = MutableStateFlow("")
    val updateReleaseNotes: StateFlow<String> = _updateReleaseNotes.asStateFlow()

    @Volatile
    private var firebaseAnalytics: FirebaseAnalytics? = null
    private val initialized = java.util.concurrent.atomic.AtomicBoolean(false)

    fun initialize(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        try {
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                FirebaseApp.initializeApp(appContext)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "FirebaseApp initialization skipped or failed: ${t.javaClass.simpleName}")
        }

        if (FirebaseApp.getApps(appContext).isNotEmpty()) {
            try {
                firebaseAnalytics = FirebaseAnalytics.getInstance(appContext)
            } catch (t: Throwable) {
                Log.w(TAG, "FirebaseAnalytics init failed: ${t.javaClass.simpleName}")
            }

            try {
                val remoteConfig = FirebaseRemoteConfig.getInstance()
                val configSettings = FirebaseRemoteConfigSettings.Builder()
                    .setMinimumFetchIntervalInSeconds(3600)
                    .build()

                val defaults = mapOf(
                    "is_admob_enabled" to false,
                    "rate_prompt_operation_threshold" to 8,
                    "share_prompt_operation_threshold" to 16,
                    "app_share_url" to "https://play.google.com/store/apps/details?id=${com.example.BuildConfig.APPLICATION_ID}",
                    "banner_ad_unit_id" to "",
                    "interstitial_ad_unit_id" to "",
                    "latest_version_code" to com.example.BuildConfig.VERSION_CODE,
                    "latest_version_name" to com.example.BuildConfig.VERSION_NAME,
                    "update_release_notes" to ""
                )

                val settingsTask = remoteConfig.setConfigSettingsAsync(configSettings)
                val defaultsTask = remoteConfig.setDefaultsAsync(defaults)
                com.google.android.gms.tasks.Tasks.whenAllComplete(settingsTask, defaultsTask)
                    .addOnCompleteListener {
                        remoteConfig.fetchAndActivate().addOnCompleteListener { task ->
                            if (task.isSuccessful) {
                                val adMobEnabled = remoteConfig.getBoolean("is_admob_enabled")
                                _isAdMobEnabled.value = adMobEnabled

                                val rateThreshold = remoteConfig.getLong("rate_prompt_operation_threshold").toInt()
                                if (rateThreshold > 0) _ratePromptThreshold.value = rateThreshold

                                val shareThreshold = remoteConfig.getLong("share_prompt_operation_threshold").toInt()
                                if (shareThreshold > 0) _sharePromptThreshold.value = shareThreshold

                                val shareUrl = remoteConfig.getString("app_share_url")
                                if (shareUrl.isNotBlank()) _appShareUrl.value = shareUrl

                                val bannerId = remoteConfig.getString("banner_ad_unit_id")
                                if (bannerId.isNotBlank()) {
                                    _bannerAdUnitId.value = bannerId
                                }
                                val interstitialId = remoteConfig.getString("interstitial_ad_unit_id")
                                if (interstitialId.isNotBlank()) {
                                    _interstitialAdUnitId.value = interstitialId
                                }

                                // Publish versionName & releaseNotes BEFORE versionCode so UI observers always read matched metadata
                                val vName = remoteConfig.getString("latest_version_name")
                                if (vName.isNotBlank()) _latestVersionName.value = vName

                                val notes = remoteConfig.getString("update_release_notes")
                                if (notes.isNotBlank()) _updateReleaseNotes.value = notes

                                val vCode = remoteConfig.getLong("latest_version_code").toInt()
                                if (vCode > 0) _latestVersionCode.value = vCode

                                Log.d(TAG, "Remote Config fetched successfully. AdMob enabled = $adMobEnabled, vCode = $vCode")
                            } else {
                                Log.w(TAG, "Remote Config fetch failed", task.exception)
                            }
                        }
                    }
            } catch (t: Throwable) {
                Log.w(TAG, "FirebaseRemoteConfig init failed: ${t.javaClass.simpleName}")
            }
        }
    }

    /**
     * Toggles AdMob state dynamically (for remote config updates or local preview testing).
     */
    fun setAdMobEnabled(enabled: Boolean) {
        _isAdMobEnabled.value = enabled
        Log.d(TAG, "Remote Config updated isAdMobEnabled = $enabled")
    }

    fun setUserProperty(name: String, value: String) {
        try {
            firebaseAnalytics?.setUserProperty(name, value)
            Log.d(TAG, "Analytics user property set: $name = $value")
        } catch (t: Throwable) {
            Log.w(TAG, "Analytics setUserProperty error: ${t.message}")
        }
    }

    fun logAnalyticsEvent(eventName: String, params: Map<String, Any> = emptyMap()) {
        try {
            val bundle = Bundle().apply {
                for ((key, value) in params) {
                    when (value) {
                        is String -> putString(key, value)
                        is Int -> putInt(key, value)
                        is Long -> putLong(key, value)
                        is Double -> putDouble(key, value)
                        is Boolean -> putBoolean(key, value)
                        else -> putString(key, value.toString())
                    }
                }
            }
            firebaseAnalytics?.logEvent(eventName, bundle)
            Log.d(TAG, "Analytics event logged: $eventName | params: $params")
        } catch (t: Throwable) {
            Log.w(TAG, "Analytics log error: ${t.message}")
        }
    }

    fun logScreenView(screenName: String) {
        try {
            val bundle = Bundle().apply {
                putString(FirebaseAnalytics.Param.SCREEN_NAME, screenName)
                putString(FirebaseAnalytics.Param.SCREEN_CLASS, screenName)
            }
            firebaseAnalytics?.logEvent(FirebaseAnalytics.Event.SCREEN_VIEW, bundle)
            Log.d(TAG, "Screen view logged: $screenName")
        } catch (t: Throwable) {
            Log.w(TAG, "Screen view log error: ${t.message}")
        }
    }

    fun recordException(throwable: Throwable) {
        // Never transmit raw exception messages to Analytics, as they can include local PDF filenames or URIs.
        Log.w(TAG, "Recorded exception: ${throwable.javaClass.simpleName}")
        try {
            val bundle = Bundle().apply {
                putString("exception_class", throwable.javaClass.simpleName)
            }
            firebaseAnalytics?.logEvent("app_exception", bundle)
        } catch (_: Throwable) {}
    }
}

