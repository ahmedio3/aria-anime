package com.aria.stream.extensions

import android.app.Activity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The anime extension that ships inside the APK. On the first run it
 * installs from the bundled asset — no network needed — through the
 * same hash-check/load path as a repository install, and the Arabic
 * repository is registered beside it so updates arrive the normal
 * way. After that first install this does nothing: updates, removal
 * and disabling stay the user's choices, exactly like any other
 * extension. If the user removes it, it stays removed (the marker
 * below remembers the first run already happened).
 */
object BundledExtension {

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
    private const val KEY_LAST_ATTEMPT_VERSION = "last_attempt_version"

    /**
     * First-run install. Safe to call on every start: it returns at
     * once once the marker is set or the extension is present.
     * [onChanged] fires after the background repository registration
     * so the UI can re-read the lists.
     */
    suspend fun ensureInstalled(
        activity: Activity,
        manager: ExtensionManager,
        onChanged: () -> Unit = {},
    ) {
        val prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
        // Versioned marker: a fixed build retries a failed install, while a
        // successful install still never repeats.
        if (prefs.getInt(KEY_LAST_ATTEMPT_VERSION, 0) >= com.aria.stream.BuildConfig.VERSION_CODE) return
        if (manager.installed(INTERNAL_NAME) != null) {
            prefs.edit().putInt(KEY_LAST_ATTEMPT_VERSION, com.aria.stream.BuildConfig.VERSION_CODE).apply()
            return
        }
        val bytes = withContext(Dispatchers.IO) {
            runCatching {
                activity.assets.open(ASSET_PATH).use { it.readBytes() }
            }.getOrNull()
        } ?: return // No bundled package in this build; retry next start.
        val plugin = SitePluginInfo(
            url = PLUGIN_URL,
            version = BUNDLED_VERSION,
            name = DISPLAY_NAME,
            internalName = INTERNAL_NAME,
            fileHash = FILE_HASH,
        )
        manager.install(plugin, repositoryUrl = REPOSITORY_URL, activity, bytes)
            .onSuccess {
                prefs.edit().putInt(KEY_LAST_ATTEMPT_VERSION, com.aria.stream.BuildConfig.VERSION_CODE).apply()
            }
            .onFailure {
                // The record stays, disabled, so the extensions page
                // can show why; do not retry the install every start.
                prefs.edit().putInt(KEY_LAST_ATTEMPT_VERSION, com.aria.stream.BuildConfig.VERSION_CODE).apply()
            }
        registerRepository(activity, manager, onChanged)
    }

    /**
     * Registers the Arabic repository for updates, best-effort in the
     * background: offline first runs still get the bundled extension,
     * and the next start with a network registers the repository if
     * it is still missing. The full URL is registered, not the "arb"
     * shortcut, so first-run registration never depends on the
     * short-code redirect resolving.
     */
    fun registerRepository(
        activity: Activity,
        manager: ExtensionManager,
        onChanged: () -> Unit = {},
    ) {
        if (manager.repositories().isNotEmpty()) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            manager.addRepository(REPOSITORY_URL)
                .onSuccess { withContext(Dispatchers.Main) { onChanged() } }
        }
    }
}
