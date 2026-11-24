package org.stypox.dicio.gar.apps

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import cc.aaro.gar.router.resolve.NameMatcher
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import org.dicio.skill.context.SkillContext
import org.stypox.dicio.gar.GarEntryPoint
import org.stypox.dicio.gar.call.normalizeAnswer
import org.stypox.dicio.gar.settings.GarSettings
import org.stypox.dicio.gar.sheet.GarSheet
import org.stypox.dicio.skills.app_link.AppLinkTexts
import org.stypox.dicio.skills.sms.ContactWords

/** A contact to link, by name and `LOOKUP_KEY`. */
data class LinkContact(val name: String, val lookupKey: String)

/**
 * The phone's side of the "on <app>" commands and of the "Linked apps" setting: the links in
 * GAR's settings, the installed apps, the contacts. Opens apps through [context], which for a
 * skill takes the sheet away first and asks to unlock over the lock screen (`GarLeavingContext`).
 */
class AndroidAppLinks(
    private val context: Context,
    private val settings: DataStore<GarSettings>,
) : AppLinkAccess {

    override suspend fun entries(): List<AppLinkEntry> {
        val current = settings.data.first()
        val keys = AppLinkStore.entries(current).map { it.lookupKey }.filter { it.isNotEmpty() }
        if (keys.isEmpty() || !canReadContacts()) {
            return AppLinkStore.entries(current)
        }
        val names = keys.distinct().mapNotNull { key -> nameOf(key)?.let { Pair(key, it) } }.toMap()
        val updated = settings.updateData { AppLinkStore.renamed(it, names) }
        return AppLinkStore.entries(updated)
    }

    override fun installedPackage(app: LinkedApp): String? = app.packages.firstOrNull { pkg ->
        try {
            context.packageManager.getApplicationInfo(pkg, 0).enabled
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    /** Whether the last [open] took the sheet away, so its card can't be seen. */
    private var leftSheet = false

    /**
     * Picks the first of [uris] that [pkg] resolves and starts only that one, so a link the app
     * doesn't take is known here, before the sheet goes away or the unlock screen is asked for
     * (through `GarLeavingContext` no start throws).
     */
    override fun open(uris: List<String>, pkg: String): Boolean {
        val intent = uris.asSequence()
            .map { uri ->
                Intent(Intent.ACTION_VIEW, Uri.parse(uri))
                    .setPackage(pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            .firstOrNull { candidate ->
                try {
                    candidate.resolveActivity(context.packageManager) != null
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Can't resolve ${candidate.data} in $pkg", e)
                    false
                }
            }
        if (intent == null) {
            Log.i(TAG, "$pkg opens none of $uris")
            return false
        }
        leftSheet = GarSheet.isShown
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.i(TAG, "$pkg doesn't open ${intent.data}", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed to open ${intent.data} in $pkg", e)
            false
        }
    }

    override fun launch(pkg: String): Boolean {
        val intent = try {
            context.packageManager.getLaunchIntentForPackage(pkg)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't find how to open $pkg", e)
            null
        }
        if (intent == null) {
            Log.i(TAG, "$pkg has no main screen")
            return false
        }
        leftSheet = GarSheet.isShown
        return try {
            // CLEAR_TASK: a fresh main screen, not the chat Messenger was left on (maybe one a
            // saved link opened), whose phone button would call someone else
            context.startActivity(
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            true
        } catch (e: ActivityNotFoundException) {
            Log.i(TAG, "Can't open $pkg", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed to open $pkg", e)
            false
        }
    }

    override fun isLocked(): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true

    /** Over the app, a toast says what to tap next when the sheet's card went away with it. */
    override fun opened(hint: AppLinkResult.Opened) {
        if (!leftSheet) {
            return
        }
        leftSheet = false
        val message = AppLinkTexts.of(hint).resolve(context)
        val app = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
    }

    override fun contactName(spoken: String): String? {
        if (!canReadContacts()) {
            return null
        }
        val names = contacts().map { it.name }.distinct()
        names.firstOrNull { normalizeAnswer(it) == normalizeAnswer(spoken) }?.let { return it }
        return names.filter { ContactWords.matches(spoken, it) }
            .maxByOrNull { NameMatcher.similarity(spoken, it) }
    }

    override fun copy(text: String): Boolean = try {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("Message", text))
        clipboard != null
    } catch (e: RuntimeException) {
        Log.w(TAG, "Can't copy the message", e)
        false
    }

    @SuppressLint("QueryPermissionsNeeded") // GAR can see all apps (QUERY_ALL_PACKAGES)
    override fun launcherLabels(): List<String> {
        val packages = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return try {
            packages.queryIntentActivities(launcher, 0)
                .mapNotNull { it.loadLabel(packages)?.toString() }
                .distinct()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't list the apps", e)
            listOf()
        }
    }

    fun canReadContacts(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    /** Every contact with a name, sorted ignoring case; none without access. */
    fun contacts(): List<LinkContact> {
        if (!canReadContacts()) {
            return listOf()
        }
        val found = mutableListOf<LinkContact>()
        try {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts.DISPLAY_NAME, ContactsContract.Contacts.LOOKUP_KEY),
                null, null, null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0)
                    val key = cursor.getString(1)
                    if (!name.isNullOrBlank() && !key.isNullOrEmpty()) {
                        found.add(LinkContact(name, key))
                    }
                }
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't read the contacts", e)
        }
        return found.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    /** The current name of the contact with [lookupKey], null when it is gone. */
    private fun nameOf(lookupKey: String): String? = try {
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookupKey)
        context.contentResolver.query(
            uri, arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null,
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Can't look a contact up", e)
        null
    }

    companion object {
        private const val TAG = "GarAppLinks"

        fun of(ctx: SkillContext): AndroidAppLinks = of(ctx.android)

        fun of(context: Context): AndroidAppLinks = AndroidAppLinks(
            context,
            EntryPointAccessors.fromApplication(context.applicationContext, GarEntryPoint::class.java)
                .garSettings(),
        )
    }
}
