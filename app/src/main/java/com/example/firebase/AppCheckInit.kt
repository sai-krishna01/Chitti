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
private const val FALLBACK_RECAPTCHA_SITE_KEY_RES = "chitti_recaptcha_site_key"

private const val META_PREFS = "chitti_appcheck_meta"
private const val KEY_HAS_EXPLICIT_TOKEN = "has_explicit_debug_token"
private const val KEY_ACTIVE_MODE = "active_mode"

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

    val standardApp = runCatching { FirebaseApp.initializeApp(appCtx) }
        .onFailure { Log.w(TAG, "Standard FirebaseApp.initializeApp failed", it) }
        .getOrNull()
    if (standardApp != null) {
        Log.d(TAG, "FirebaseApp initialized via default resources.")
        return standardApp
    }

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
        runCatching { FirebaseApp.getInstance() }.getOrNull()
    } catch (e: Exception) {
        Log.e(TAG, "Explicit FirebaseApp.initializeApp failed", e)
        null
    }
}

fun getAppCheckMode(context: Context): String {
    val appCtx = context.applicationContext ?: context
    return appCtx.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        .getString(KEY_ACTIVE_MODE, "Not initialized")
        ?: "Not initialized"
}

/**
 * Allows advanced users running a sideloaded APK to persist a registered Firebase
 * App Check debug token synchronously. Takes effect cleanly on next app restart.
 */
fun saveCustomDebugToken(context: Context, rawToken: String): Boolean {
    val appCtx = context.applicationContext ?: context
    val token = rawToken.trim()
    if (token.isEmpty()) return false
    val app = ensureFirebaseInitialized(appCtx) ?: return false
    val persistenceKey = app.persistenceKey
    val saved = appCtx.getSharedPreferences("$DEBUG_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
        .edit()
        .putString(DEBUG_SECRET_KEY, token)
        .commit()
    appCtx.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_HAS_EXPLICIT_TOKEN, true)
        .commit()
    return saved
}

fun clearCustomDebugToken(context: Context) {
    val appCtx = context.applicationContext ?: context
    val app = ensureFirebaseInitialized(appCtx)
    if (app != null) {
        val persistenceKey = app.persistenceKey
        appCtx.getSharedPreferences("$DEBUG_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
            .edit()
            .remove(DEBUG_SECRET_KEY)
            .commit()
    }
    appCtx.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_HAS_EXPLICIT_TOKEN, false)
        .commit()
}

private fun installRecaptchaProvider(appCtx: Context): Boolean {
    val siteKey = readStringRes(appCtx, RECAPTCHA_SITE_KEY_RES)
        ?: readStringRes(appCtx, FALLBACK_RECAPTCHA_SITE_KEY_RES)
    if (siteKey.isNullOrBlank()) {
        Log.e(TAG, "recaptcha_site_key string resource not found or blank.")
        return false
    }
    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
    )
    appCtx.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_ACTIVE_MODE, "reCAPTCHA Enterprise")
        .commit()
    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
    return true
}

fun configureAppCheck(context: Context, intent: Intent?) {
    val appCtx = context.applicationContext ?: context
    try {
        val app = ensureFirebaseInitialized(appCtx)
        if (app == null) {
            Log.e(TAG, "Skipping App Check setup because FirebaseApp is null.")
            return
        }

        val metaPrefs = appCtx.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)

        if (BuildConfig.DEBUG) {
            val intentDebugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.takeIf { it.isNotBlank() }

            if (intentDebugToken != null) {
                val persistenceKey = app.persistenceKey
                val prefs = appCtx.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() is required before DebugAppCheckProviderFactory reads it.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, intentDebugToken)
                    .commit()
                metaPrefs.edit()
                    .putBoolean(KEY_HAS_EXPLICIT_TOKEN, true)
                    .putString(KEY_ACTIVE_MODE, "Debug Token (Emulator)")
                    .commit()
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.d(TAG, "App Check debug secret from Intent configured; DebugAppCheckProviderFactory installed.")
                return
            }

            // If a debug token was previously saved explicitly (via Intent or Studio settings), use it.
            val hasExplicitToken = metaPrefs.getBoolean(KEY_HAS_EXPLICIT_TOKEN, false)
            if (hasExplicitToken) {
                metaPrefs.edit()
                    .putString(KEY_ACTIVE_MODE, "Debug Token (Saved)")
                    .commit()
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.d(TAG, "Using previously saved explicit debug token for App Check.")
                return
            }

            // Sideloaded real-phone debug APK with NO debug token:
            // Never install DebugAppCheckProviderFactory with a random unregistered UUID
            // (which causes "Firebase App Check token is invalid."). Use reCAPTCHA Enterprise instead!
            Log.i(TAG, "No explicit debug token found; installing reCAPTCHA Enterprise for real-device APK.")
            if (!installRecaptchaProvider(appCtx)) {
                metaPrefs.edit()
                    .putString(KEY_ACTIVE_MODE, "Debug Token (Unregistered)")
                    .commit()
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.w(TAG, "Fallback to DebugAppCheckProviderFactory because no reCAPTCHA site key was found.")
            }
        } else {
            installRecaptchaProvider(appCtx)
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
