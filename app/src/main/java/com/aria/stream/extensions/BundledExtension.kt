package com.aria.stream.extensions

import android.app.Activity
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The anime extensions that ship inside the APK: Anime3rb, the
 * default source, and AnimeSlayer beside it as the alternative.
 * On their first run each installs from its bundled asset — no
 * network needed — through the same hash-check/load path as a
 * repository install, and each one's repository is registered
 * beside it so updates arrive the normal way. After that first
 * install this does nothing for that extension: updates, removal
 * and disabling stay the user's choices, exactly like any other
 * extension. If the user removes one, it stays removed (its own
 * marker below remembers its first run already happened), and
 * the other is unaffected.
 */
object BundledExtension {

    /** One extension package carried inside the APK. */
    data class Bundled(
        /** Asset inside the APK carrying the .cs3 package. */
        val assetPath: String,
        /** The extension's internal name, as its repository index calls it. */
        val internalName: String,
        /** Display name shown in the extensions list. */
        val displayName: String,
        /** Version of the bundled package; the repository offers updates above it. */
        val version: Int,
        /** Status from the repository index (1 = working). */
        val status: Int,
        /** The repository the bundled package came from, for updates. */
        val repositoryUrl: String,
        /** Where the repository serves this package from. */
        val pluginUrl: String,
        /** SHA-256 of the bundled package, as the repository index states. */
        val fileHash: String,
        /**
         * Fragments identifying this repository in a saved URL, so a
         * registration under a different spelling of the same
         * repository (a short code's redirect, say) still counts
         * as registered and is never added twice.
         */
        val repositoryMarkers: List<String>,
    )

    /** Every bundled extension, in first-run install order. */
    val bundled: List<Bundled> = listOf(
        Bundled(
            assetPath = "extensions/anime3rb.cs3",
            internalName = "Anim3rb",
            displayName = "Anime3rb",
            version = 2,
            status = 0,
            repositoryUrl =
                "https://raw.githubusercontent.com/Abodabodd/re-3arabi/refs/heads/main/repo",
            pluginUrl =
                "https://raw.githubusercontent.com/Abodabodd/re-3arabi/builds/Anim3rb.cs3",
            fileHash =
                "sha256-60549f8a6def2dc2455c6d2aba476104ca676e7c935d09e6f8e41ca6a3d51d67",
            repositoryMarkers = listOf("re-3arabi"),
        ),
        Bundled(
            assetPath = "extensions/animeslayer.cs3",
            internalName = "AnimeSlayer",
            displayName = "أنمي سلاير (AnimeSlayer)",
            version = 6,
            status = 1,
            repositoryUrl =
                "https://raw.githubusercontent.com/mehdigm4life/mehdigm-stream/main/Mehdi.json",
            pluginUrl =
                "https://github.com/mehdigm4life/mehdigm-stream/raw/refs/heads/main/build/AnimeSlayer.cs3",
            // The repository index states no hash for this package;
            // this is the SHA-256 of the bundled bytes themselves,
            // so the install still verifies what it loads.
            fileHash =
                "sha256-fdd120e1511a7a8695692f7877010eaa91a5895a755ab072ccce4881260ab43e",
            repositoryMarkers = listOf("mehdigm-stream"),
        ),
    )

    // The original single-extension constants, kept for existing
    // callers; they describe the first bundled extension, Anime3rb.

    /** Asset inside the APK carrying the .cs3 package. */
    const val ASSET_PATH: String = "extensions/anime3rb.cs3"

    /** The extension's internal name, as its repository index calls it. */
    const val INTERNAL_NAME: String = "Anim3rb"

    /** Display name shown in the extensions list. */
    const val DISPLAY_NAME: String = "Anime3rb"

    /** Version of the bundled package; the repository offers updates above it. */
    const val BUNDLED_VERSION: Int = 2

    /** Repository short code registered for updates. */
    const val REPOSITORY_CODE: String = "arb"

    /** The repository the bundled package came from, for updates. */
    const val REPOSITORY_URL: String =
        "https://raw.githubusercontent.com/Abodabodd/re-3arabi/refs/heads/main/repo"

    /** Where the repository serves this package from. */
    const val PLUGIN_URL: String =
        "https://raw.githubusercontent.com/Abodabodd/re-3arabi/builds/Anim3rb.cs3"

    /** SHA-256 of the bundled package, as the repository index states. */
    const val FILE_HASH: String =
        "sha256-60549f8a6def2dc2455c6d2aba476104ca676e7c935d09e6f8e41ca6a3d51d67"

    private const val PREFS = "bundled_extension"

    // The single marker builds before the second bundled extension
    // wrote, for Anime3rb only. It still counts as that extension's
    // first run having happened.
    private const val KEY_LEGACY_LAST_ATTEMPT_VERSION = "last_attempt_version"

    // Per-extension first-run state, keyed by internal name:
    // "done" once the extension has been installed (or was already
    // there), "failed_<versionCode>" when its install attempt
    // failed and a later build may retry it.
    private const val STATE_DONE = "done"
    private const val STATE_FAILED_PREFIX = "failed_"

    private fun stateKey(extension: Bundled): String =
        "state_${extension.internalName}"

    /**
     * First-run install of every bundled extension still owed one.
     * Safe to call on every start: each extension returns at once
     * once its marker is set. [onChanged] fires after the
     * background repository registration so the UI can re-read
     * the lists.
     */
    suspend fun ensureInstalled(
        activity: Activity,
        manager: ExtensionManager,
        onChanged: () -> Unit = {},
    ) {
        val prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
        bundled.forEach { extension ->
            ensureOneInstalled(activity, manager, prefs, extension)
        }
        registerRepository(activity, manager, onChanged)
    }

    private suspend fun ensureOneInstalled(
        activity: Activity,
        manager: ExtensionManager,
        prefs: SharedPreferences,
        extension: Bundled,
    ) {
        val key = stateKey(extension)
        val state = prefs.getString(key, null)
        if (state == STATE_DONE) return
        val installed = manager.installed(extension.internalName) != null
        if (state != null && !installed) {
            // Attempted before and no longer present: the user
            // removed it, and removed stays removed.
            prefs.edit().putString(key, STATE_DONE).apply()
            return
        }
        if (installed) {
            val failedAt = state
                ?.removePrefix(STATE_FAILED_PREFIX)?.toIntOrNull()
            if (failedAt == null ||
                failedAt >= com.aria.stream.BuildConfig.VERSION_CODE
            ) {
                // Already there (installed by hand, or its failed
                // attempt was this build's): nothing to do. A
                // failed attempt from an older build falls through
                // and retries once, so a fixed build can heal it —
                // but only while its record is still present, so a
                // removal is never undone.
                if (state == null) {
                    prefs.edit().putString(key, STATE_DONE).apply()
                }
                return
            }
        } else if (extension.internalName == INTERNAL_NAME &&
            prefs.contains(KEY_LEGACY_LAST_ATTEMPT_VERSION)
        ) {
            // Anime3rb's first run happened under the old single
            // marker and it is not installed now: it was removed
            // (or its attempt failed then), and either way this
            // build does not put it back.
            prefs.edit().putString(key, STATE_DONE).apply()
            return
        }
        val bytes = withContext(Dispatchers.IO) {
            runCatching {
                activity.assets.open(extension.assetPath).use { it.readBytes() }
            }.getOrNull()
        } ?: return // No bundled package in this build; retry next start.
        val plugin = SitePluginInfo(
            url = extension.pluginUrl,
            status = extension.status,
            version = extension.version,
            name = extension.displayName,
            internalName = extension.internalName,
            fileHash = extension.fileHash,
        )
        manager.install(plugin, repositoryUrl = extension.repositoryUrl, activity, bytes)
            .onSuccess {
                prefs.edit().putString(key, STATE_DONE).apply()
            }
            .onFailure {
                // The record stays, disabled, so the extensions page
                // can show why; do not retry the install every start.
                prefs.edit()
                    .putString(
                        key,
                        STATE_FAILED_PREFIX +
                            com.aria.stream.BuildConfig.VERSION_CODE,
                    )
                    .apply()
            }
    }

    /**
     * Registers each bundled extension's repository for updates,
     * best-effort in the background, adding only the ones still
     * missing: a repository the user already has (the Arabic one,
     * say) never blocks the other from registering, and neither
     * is added twice. Offline first runs still get the bundled
     * extensions, and the next start with a network registers
     * whatever is still missing. Full URLs are registered, not
     * short codes, so registration never depends on a short-code
     * redirect resolving.
     */
    fun registerRepository(
        activity: Activity,
        manager: ExtensionManager,
        onChanged: () -> Unit = {},
    ) {
        val saved = manager.repositories().map { it.url }
        val missing = bundled.filter { extension ->
            saved.none { url -> isSameRepository(url, extension) }
        }
        if (missing.isEmpty()) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            missing.forEach { extension ->
                manager.addRepository(extension.repositoryUrl)
                    .onSuccess { withContext(Dispatchers.Main) { onChanged() } }
            }
        }
    }

    private fun isSameRepository(savedUrl: String, extension: Bundled): Boolean {
        val saved = savedUrl.trim().trimEnd('/').lowercase()
        val wanted = extension.repositoryUrl.trim().trimEnd('/').lowercase()
        return saved == wanted ||
            extension.repositoryMarkers.any { marker ->
                marker.lowercase() in saved
            }
    }
}
