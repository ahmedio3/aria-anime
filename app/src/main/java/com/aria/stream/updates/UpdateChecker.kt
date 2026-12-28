package com.aria.stream.updates

import android.content.Context
import android.content.SharedPreferences
import com.aria.stream.BuildConfig
import com.aria.stream.data.remote.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class AvailableUpdate(
    val versionLabel: String,
    val tagName: String,
    val publishedAtMillis: Long,
    val apkUrl: String,
    val releaseUrl: String,
    val sizeBytes: Long
)

object UpdateChecker {

    private const val PREFS_NAME = "update_prefs"
    private const val KEY_CHECKED_AT = "checked_at"
    private const val KEY_HAS_UPDATE = "has_update"
    private const val KEY_VERSION_LABEL = "version_label"
    private const val KEY_TAG_NAME = "tag_name"
    private const val KEY_PUBLISHED_AT = "published_at"
    private const val KEY_APK_URL = "apk_url"
    private const val KEY_RELEASE_URL = "release_url"
    private const val KEY_SIZE_BYTES = "size_bytes"

    // Negative results expire after an hour so a release published after the last
    // check shows up the next time the app opens, when NewReleaseCard's
    // LaunchedEffect(Unit) runs again.
    private const val NEGATIVE_CACHE_TTL_MS = 60L * 60L * 1000L
    private const val NEWER_THRESHOLD_MS = 60_000L
    private const val RELEASES_URL =
        "https://api.github.com/repos/ahmedio3/aria-anime/releases?per_page=20"

    private val TAG_VERSION_PATTERN = Regex("^v\\d.*$")
    private val BODY_VERSION_PATTERN = Regex("\\d+\\.\\d+\\.\\d+(?:-beta\\.\\d+)?")

    fun versionLabelFor(tagName: String, body: String?): String {
        val tag = tagName.trim()
        if (TAG_VERSION_PATTERN.matches(tag)) return tag.removePrefix("v")
        return BODY_VERSION_PATTERN.find(body.orEmpty())?.value ?: ""
    }

    suspend fun check(context: Context, force: Boolean = false): AvailableUpdate? =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val installedAt = installedBuildTime(appContext)

            if (!force) {
                val checkedAt = prefs.getLong(KEY_CHECKED_AT, 0L)
                val age = now - checkedAt
                if (prefs.getBoolean(KEY_HAS_UPDATE, false)) {
                    val cached = readCached(prefs, installedAt)
                    if (cached != null) return@withContext cached
                } else if (checkedAt > 0L && age in 0L until NEGATIVE_CACHE_TTL_MS) {
                    return@withContext null
                }
            }

            val fetched = runCatching { fetch(appContext, installedAt) }
            if (fetched.isSuccess) {
                val update = fetched.getOrNull()
                writeCache(prefs, update, now)
                update
            } else {
                readCached(prefs, installedAt)
            }
        }

    private fun fetch(context: Context, installedAt: Long): AvailableUpdate? {
        val request = Request.Builder()
            .url(RELEASES_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "ARIA-Anime")
            .get()
            .build()

        HttpClients.withReadTimeout(30).newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("GitHub releases request failed: ${response.code}")
            }
            val bodyText = response.body?.string() ?: throw IOException("Empty releases response")
            val releases = JSONArray(bodyText)
            var best: AvailableUpdate? = null

            for (index in 0 until releases.length()) {
                val release = releases.optJSONObject(index) ?: continue
                if (release.optBoolean("draft", false)) continue
                if (release.optBoolean("prerelease", false) && !BuildConfig.IS_BETA) continue

                val publishedRaw = release.optString("published_at", "")
                if (publishedRaw.isBlank()) continue
                val publishedAt = parsePublishedAt(publishedRaw) ?: continue
                if (publishedAt <= installedAt + NEWER_THRESHOLD_MS) continue

                val asset = findApkAsset(release.optJSONArray("assets")) ?: continue
                val apkUrl = asset.optString("browser_download_url", "")
                if (apkUrl.isBlank()) continue

                val tagName = release.optString("tag_name", "")
                val body = if (release.isNull("body")) null else release.optString("body", "")
                val candidate = AvailableUpdate(
                    versionLabel = versionLabelFor(tagName, body),
                    tagName = tagName,
                    publishedAtMillis = publishedAt,
                    apkUrl = apkUrl,
                    releaseUrl = release.optString("html_url", ""),
                    sizeBytes = asset.optLong("size", 0L)
                )
                if (best == null || candidate.publishedAtMillis > best.publishedAtMillis) {
                    best = candidate
                }
            }
            return best
        }
    }

    private fun findApkAsset(assets: JSONArray?): JSONObject? {
        if (assets == null) return null
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            if (asset.optString("name", "").endsWith(".apk")) return asset
        }
        return null
    }

    private fun installedBuildTime(context: Context): Long = runCatching {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.lastUpdateTime
    }.getOrDefault(0L)

    private fun parsePublishedAt(value: String): Long? = runCatching {
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        format.parse(value)?.time
    }.getOrNull()

    private fun readCached(prefs: SharedPreferences, installedAt: Long): AvailableUpdate? {
        if (!prefs.getBoolean(KEY_HAS_UPDATE, false)) return null
        val publishedAt = prefs.getLong(KEY_PUBLISHED_AT, 0L)
        if (publishedAt <= installedAt + NEWER_THRESHOLD_MS) return null
        val tagName = prefs.getString(KEY_TAG_NAME, null) ?: return null
        val apkUrl = prefs.getString(KEY_APK_URL, null) ?: return null
        return AvailableUpdate(
            versionLabel = prefs.getString(KEY_VERSION_LABEL, "") ?: "",
            tagName = tagName,
            publishedAtMillis = publishedAt,
            apkUrl = apkUrl,
            releaseUrl = prefs.getString(KEY_RELEASE_URL, "") ?: "",
            sizeBytes = prefs.getLong(KEY_SIZE_BYTES, 0L)
        )
    }

    private fun writeCache(prefs: SharedPreferences, update: AvailableUpdate?, checkedAt: Long) {
        val editor = prefs.edit()
            .putLong(KEY_CHECKED_AT, checkedAt)
            .putBoolean(KEY_HAS_UPDATE, update != null)
        if (update != null) {
            editor
                .putString(KEY_VERSION_LABEL, update.versionLabel)
                .putString(KEY_TAG_NAME, update.tagName)
                .putLong(KEY_PUBLISHED_AT, update.publishedAtMillis)
                .putString(KEY_APK_URL, update.apkUrl)
                .putString(KEY_RELEASE_URL, update.releaseUrl)
                .putLong(KEY_SIZE_BYTES, update.sizeBytes)
        }
        editor.apply()
    }
}
