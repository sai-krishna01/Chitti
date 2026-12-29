package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

private fun readStringRes(context: Context, name: String): String? {
    val resId = context.resources.getIdentifier(name, "string", context.packageName)
    if (resId == 0) return null
    return runCatching { context.getString(resId) }.getOrNull()?.takeIf { it.isNotBlank() }
}

/**
 * Guarantees that the default [FirebaseApp] is initialized even when an APK is
 * built/exported without `google-services.json` processing or when
 * `StringResourceValueReader` cannot resolve resources.
 */
fun ensureFirebaseInitialized(context: Context): FirebaseApp? {
    val appCtx = context.applicationContext ?: context

    if (FirebaseApp.getApps(appCtx).isNotEmpty()) {
        return runCatching { FirebaseApp.getInstance() }.getOrNull()
    }

    // 1. Standard initialization via google-services.json generated resources
    val standardApp = runCatching { FirebaseApp.initializeApp(appCtx) }
        .onFailure { Log.w(TAG, "Standard FirebaseApp.initializeApp failed", it) }
        .getOrNull()
    if (standardApp != null) {
        Log.d(TAG, "FirebaseApp initialized via default resources.")
        return standardApp
    }

    // 2. Explicit resource lookup (first google-services keys, then non-conflicting fallback keys)
    val appId = readStringRes(appCtx, "google_app_id") ?: readStringRes(appCtx, "chitti_fb_app_id")
    val apiKey = readStringRes(appCtx, "google_api_key") ?: readStringRes(appCtx, "chitti_fb_api_key")
    val projectId = readStringRes(appCtx, "project_id") ?: readStringRes(appCtx, "chitti_fb_project_id")
    val senderId = readStringRes(appCtx, "gcm_defaultSenderId") ?: readStringRes(appCtx, "chitti_fb_sender_id")
    val storageBucket = readStringRes(appCtx, "google_storage_bucket") ?: readStringRes(appCtx, "chitti_fb_storage_bucket")

    if (appId.isNullOrBlank() || apiKey.isNullOrBlank()) {
        Log.e(TAG, "Firebase options missing from APK resources; cannot initialize FirebaseApp.")
        return null
    }

    val options = FirebaseOptions.Builder()
        .setApplicationId(appId)
        .setApiKey(apiKey)
        .apply {
            if (!projectId.isNullOrBlank()) setProjectId(projectId)
            if (!senderId.isNullOrBlank()) setGcmSenderId(senderId)
            if (!storageBucket.isNullOrBlank()) setStorageBucket(storageBucket)
        }
        .build()

    return try {
        val app = FirebaseApp.initializeApp(appCtx, options)
        Log.i(TAG, "FirebaseApp initialized via explicit FirebaseOptions fallback (project=$projectId).")
        app
    } catch (e: IllegalStateException) {
        // Already initialized concurrently on another thread
        runCatching { FirebaseApp.getInstance() }.getOrNull()
    } catch (e: Exception) {
        Log.e(TAG, "Explicit FirebaseApp.initializeApp failed", e)
        null
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    val appCtx = context.applicationContext ?: context
    try {
        val app = ensureFirebaseInitialized(appCtx)
        if (app == null) {
            Log.e(TAG, "Skipping App Check setup because FirebaseApp is null.")
            return
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)

            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = app.persistenceKey
                val prefs = appCtx.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() is required before DebugAppCheckProviderFactory reads it.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val siteKey = readStringRes(appCtx, RECAPTCHA_SITE_KEY_RES)
            if (!siteKey.isNullOrBlank()) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                )
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
            } else {
                Log.e(TAG, "recaptcha_site_key string resource not found or blank.")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
