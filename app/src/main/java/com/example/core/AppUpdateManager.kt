package com.example.core

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "AppUpdateManager"
private const val PREFS = "app_update_prefs"
private const val KEY_PENDING_APK_PATH = "pending_apk_path"
private const val KEY_PENDING_VERSION_CODE = "pending_version_code"

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val releaseNotes: String = "",
    val sha256: String = ""
) {
    val isUpdateAvailable: Boolean get() = versionCode > BuildConfig.VERSION_CODE
}

object AppUpdateManager {
    private const val UPDATE_MANIFEST_URL =
        "https://github.com/khatkitanveer-debug/Shivam-yadi/releases/latest/download/update.json"

    suspend fun checkForUpdate(): AppUpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(UPDATE_MANIFEST_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }
            conn.use {
                if (it.responseCode !in 200..299) {
                    Log.w(TAG, "Update check failed HTTP ${it.responseCode}")
                    return@withContext null
                }
                val body = it.inputStream.bufferedReader().use { r -> r.readText() }
                val json = JSONObject(body)
                val info = AppUpdateInfo(
                    versionCode = json.optInt("versionCode", 0),
                    versionName = json.optString("versionName", ""),
                    apkUrl = json.optString("apkUrl", ""),
                    releaseNotes = json.optString("releaseNotes", ""),
                    sha256 = json.optString("sha256", "")
                )
                if (info.versionCode <= 0 || info.apkUrl.isBlank()) return@withContext null
                if (info.isUpdateAvailable) info else null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Update check skipped: ${e.message}")
            null
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else true
    }

    // Backward-compatible alias (older call sites)
    fun canInstallPackages(context: Context): Boolean = canRequestPackageInstalls(context)

    fun openUnknownAppSourcesSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun getDownloadedApkIfExists(context: Context): File? {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val path = prefs.getString(KEY_PENDING_APK_PATH, null) ?: return null
        val file = File(path)
        return if (file.exists() && file.length() > 0L) file else null
    }

    fun downloadAndInstallUpdate(context: Context, update: AppUpdateInfo): Long? = downloadAndInstall(context, update)

    fun downloadAndInstall(context: Context, update: AppUpdateInfo): Long? {
        val appContext = context.applicationContext
        val updatesDir = File(appContext.externalCacheDir ?: appContext.cacheDir, "updates").apply { mkdirs() }
        // Clean older APKs
        updatesDir.listFiles()?.forEach { if (it.name.endsWith(".apk")) it.delete() }

        val fileName = "shivam-yadi-${update.versionName}-${update.versionCode}.apk"
        val destFile = File(updatesDir, fileName)

        val request = DownloadManager.Request(Uri.parse(update.apkUrl))
            .setTitle("Shivam Yadi update ${update.versionName}")
            .setDescription("Downloading new version…")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setMimeType("application/vnd.android.package-archive")
            .setDestinationUri(Uri.fromFile(destFile))
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)

        val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = try {
            dm.enqueue(request)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to enqueue update download", e)
            return null
        }

        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PENDING_APK_PATH, destFile.absolutePath)
            .putLong("pending_download_id", downloadId)
            .putInt(KEY_PENDING_VERSION_CODE, update.versionCode)
            .apply()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id != downloadId) return
                try {
                    appContext.unregisterReceiver(this)
                } catch (_: Exception) {
                }
                val status = queryStatus(dm, downloadId)
                if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    installApk(appContext, destFile)
                } else {
                    Log.w(TAG, "APK download not successful, status=$status")
                }
            }
        }

        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            appContext.registerReceiver(receiver, filter)
        }
        return downloadId
    }

    private fun queryStatus(dm: DownloadManager, downloadId: Long): Int {
        val cursor = dm.query(DownloadManager.Query().setFilterById(downloadId)) ?: return -1
        cursor.use {
            if (it.moveToFirst()) {
                val idx = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
                if (idx >= 0) return it.getInt(idx)
            }
        }
        return -1
    }

    fun installApk(context: Context, file: File) {
        if (!file.exists()) {
            Log.w(TAG, "APK file missing: ${file.absolutePath}")
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Unable to launch APK installer", e)
        }
    }
}

private inline fun <T> HttpURLConnection.use(block: (HttpURLConnection) -> T): T {
    try {
        return block(this)
    } finally {
        try { disconnect() } catch (_: Exception) {}
    }
}
