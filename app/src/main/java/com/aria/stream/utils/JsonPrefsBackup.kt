package com.aria.stream.utils

import android.content.SharedPreferences
import android.util.Log

/**
 * Preserves a preferences JSON blob that failed to decode.
 *
 * The local stores used to catch a decode failure, return an empty value and
 * then let the next ordinary save write that empty value over the original.
 * A single damaged byte therefore became permanent data loss. The raw value
 * is now copied beside the live key before the store falls back, and the
 * failure is reported without including the user's stored data in the report.
 */
object JsonPrefsBackup {

    private const val TAG = "JsonPrefsBackup"
    private const val BACKUP_SUFFIX = "_corrupt_backup"

    fun backupKey(key: String): String = key + BACKUP_SUFFIX

    /**
     * Copies [raw] to the backup key for [key], unless that exact value is
     * already preserved. Returns the backup key, or null when there was no
     * non-blank raw value to preserve.
     *
     * [report] is injectable so unit tests do not send a real crash report.
     */
    fun preserveCorrupt(
        prefs: SharedPreferences,
        key: String,
        raw: String?,
        error: Throwable,
        // The shape the owning store expects ("{}" or "[]"). Guessing
        // it from the damaged text could rewrite the same wrong shape
        // forever: a "[]" under an object key fails every later load
        // and never heals.
        emptyValue: String? = null,
        report: (Throwable, String) -> Unit = { throwable, note ->
            CrashReporter.nonFatal(throwable, note)
        }
    ): String? {
        if (raw.isNullOrBlank()) return null

        val backupKey = backupKey(key)
        val alreadyPreserved = try {
            prefs.getString(backupKey, null) == raw
        } catch (typeError: ClassCastException) {
            // A backup key restored with another type must not crash
            // the load that is already recovering from corruption.
            Log.w(TAG, "corrupt prefs backup for $key has wrong type", typeError)
            false
        }
        try {
            // One editor, one commit(): the preserved copy and the
            // self-healed live key land together or not at all.
            // commit(), not apply(): this copy is the only thing
            // standing between a damaged blob and the next save
            // overwriting it. Leaving the damaged value in place
            // made every later load fail and report the same
            // corruption again (aria-anime#9/#10); the backup keeps
            // the evidence. A failed commit returns false without
            // throwing, so its result is checked: when the copy did
            // not reach disk the live key is put back, and the next
            // load retries the preservation instead of the damaged
            // value being silently replaced by the empty shape.
            val empty = emptyValue
                ?: if (raw.trimStart().startsWith("{")) "{}" else "[]"
            val editor = prefs.edit()
            if (!alreadyPreserved) editor.putString(backupKey, raw)
            editor.putString(key, empty)
            if (!editor.commit()) {
                Log.w(TAG, "could not preserve corrupt prefs value for $key")
                prefs.edit().putString(key, raw).apply()
            }
        } catch (backupError: Exception) {
            Log.w(TAG, "could not preserve corrupt prefs value for $key", backupError)
        }

        Log.w(TAG, "corrupt prefs JSON preserved for $key", error)
        // One report per distinct damaged value, not one per load.
        if (!alreadyPreserved) {
            report(error, "corrupt prefs JSON: $key")
        }
        return backupKey
    }
}
