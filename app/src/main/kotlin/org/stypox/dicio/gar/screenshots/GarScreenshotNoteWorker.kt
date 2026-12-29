package org.stypox.dicio.gar.screenshots

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * GAR. Writes which app each new screenshot shows, and its version, to
 * `Documents/Screenshot notes/<picture name>.json`, for a computer the pictures are synced to.
 * Android doesn't put that in the picture.
 *
 * Off unless the user gave Garble both Photos and Usage access in Android's settings; Garble never
 * asks for them. Android starts the work when a picture is saved (a content trigger), so nothing
 * runs in between. A trigger fires once, so every run queues the next.
 */
class GarScreenshotNoteWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        try {
            withContext(Dispatchers.IO) { writeNotes(applicationContext) }
        } catch (e: Exception) {
            Log.e(TAG, "Can't write the screenshot notes", e)
        }
        // appended, so that it waits for this run to end instead of cancelling it
        enqueue(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val TAG = "GarScreenshotNotes"
        private const val WORK = "gar-screenshot-notes"
        private const val FOLDER = "Screenshot notes"
        private const val LAST_ID = "last_id"
        private val HISTORY_MILLIS = TimeUnit.HOURS.toMillis(12)
        private val KEEP_MILLIS = TimeUnit.DAYS.toMillis(30)

        /**
         * Starts watching, if the user allowed it, and catches up on missed screenshots. Called at
         * each start of the app. The catching up isn't only for the first time: when Android starts
         * a stopped Garble for a new picture, WorkManager replaces its jobs on startup and the
         * trigger is lost with the old one, so the work itself never runs.
         */
        fun start(context: Context) {
            if (!allowed(context)) return
            enqueue(context, ExistingWorkPolicy.KEEP)
            thread(name = TAG, priority = Thread.MIN_PRIORITY) {
                try {
                    writeNotes(context)
                } catch (e: Exception) {
                    Log.e(TAG, "Can't write the screenshot notes", e)
                }
            }
        }

        private fun allowed(context: Context): Boolean {
            // the content trigger's picture query needs Android 13's own photos permission
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
            val photos = ContextCompat.checkSelfPermission(
                context, Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
            val usage = context.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
            ) == AppOpsManager.MODE_ALLOWED
            return photos && usage
        }

        private fun enqueue(context: Context, policy: ExistingWorkPolicy) {
            val constraints = Constraints.Builder()
                .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
                .setTriggerContentUpdateDelay(2, TimeUnit.SECONDS)
                .setTriggerContentMaxDelay(10, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK, policy,
                OneTimeWorkRequestBuilder<GarScreenshotNoteWorker>()
                    .setConstraints(constraints).build()
            )
        }

        @Synchronized // the start of the app and the work can meet
        private fun writeNotes(context: Context) {
            if (!allowed(context)) return
            val prefs = context.getSharedPreferences("gar_screenshot_notes", Context.MODE_PRIVATE)
            val lastId = prefs.getLong(LAST_ID, -1L)
            val since = (System.currentTimeMillis() - HISTORY_MILLIS) / 1000
            val folder = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                FOLDER
            )
            folder.mkdirs()
            val columns = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.DATE_TAKEN,
            )
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, columns,
                "${MediaStore.Images.Media._ID} > ? AND ${MediaStore.Images.Media.DATE_ADDED} > ?" +
                    " AND ${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?",
                arrayOf("$lastId", "$since", "%/Screenshots/%"),
                "${MediaStore.Images.Media._ID} ASC"
            )?.use { rows ->
                while (rows.moveToNext()) {
                    val id = rows.getLong(0)
                    val name = rows.getString(1)
                    val taken = rows.getLong(3).takeIf { it > 0 } ?: (rows.getLong(2) * 1000)
                    val app = GarFrontApp.at(frontEvents(context, taken), taken)
                    if (app != null) {
                        writeNote(context, File(folder, "$name.json"), app, taken)
                    }
                    prefs.edit().putLong(LAST_ID, id).apply()
                }
            }
            val old = System.currentTimeMillis() - KEEP_MILLIS
            folder.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
        }

        private fun frontEvents(context: Context, takenMillis: Long): List<GarFrontEvent> {
            val events = context.getSystemService(UsageStatsManager::class.java)
                .queryEvents(takenMillis - HISTORY_MILLIS, takenMillis + 1) ?: return emptyList()
            val found = mutableListOf<GarFrontEvent>()
            val event = UsageEvents.Event()
            while (events.getNextEvent(event)) {
                if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                    found += GarFrontEvent(event.timeStamp, event.packageName)
                }
            }
            return found
        }

        private fun writeNote(context: Context, file: File, app: String, takenMillis: Long) {
            val packages = context.packageManager
            val info = try {
                packages.getPackageInfo(app, 0)
            } catch (e: PackageManager.NameNotFoundException) {
                null // uninstalled since
            }
            val note = JSONObject()
                .put("app", app)
                .put("label", info?.applicationInfo?.loadLabel(packages)?.toString() ?: app)
                .put("version", info?.versionName ?: "")
                .put("taken", takenMillis)
            // written aside first, so that a half-written note is never synced
            val part = File(file.parentFile, ".${file.name}.part")
            part.writeText(note.toString())
            part.renameTo(file)
        }
    }
}
