package com.aria.stream.extensions

import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads and writes the extension JSON shapes with org.json only, so R8 has
 * no reflection-based Jackson models to strip.
 */
internal object ExtensionJson {

    fun parseRepository(text: String, sourceUrl: String): RepositoryInfo? {
        val obj = parseObject(text) ?: return null
        return RepositoryInfo(
            iconUrl = obj.nullableString("iconUrl"),
            name = obj.stringOr("name", ""),
            description = obj.nullableString("description"),
            manifestVersion = obj.intOr("manifestVersion", 1),
            pluginLists = obj.stringListOrEmpty("pluginLists"),
            sourceUrl = sourceUrl,
        )
    }

    fun parsePlugins(text: String): List<SitePluginInfo>? {
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return null
        val plugins = ArrayList<SitePluginInfo>(array.length())
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index) ?: continue
            val plugin = SitePluginInfo(
                url = obj.stringOr("url", ""),
                status = obj.intOr("status", 0),
                version = obj.intOr("version", 0),
                apiVersion = obj.intOr("apiVersion", 1),
                name = obj.stringOr("name", ""),
                internalName = obj.stringOr("internalName", ""),
                authors = obj.stringListOrEmpty("authors"),
                description = obj.nullableString("description"),
                repositoryUrl = obj.nullableString("repositoryUrl"),
                tvTypes = obj.nullableStringList("tvTypes"),
                language = obj.nullableString("language"),
                iconUrl = obj.nullableString("iconUrl"),
                fileSize = obj.nullableLong("fileSize"),
                fileHash = obj.nullableString("fileHash"),
            )
            if (plugin.internalName.isNotBlank() && plugin.url.isNotBlank()) {
                plugins.add(plugin)
            }
        }
        return plugins
    }

    fun parseManifest(text: String): ExtensionManifest? {
        val obj = parseObject(text) ?: return null
        return ExtensionManifest(
            name = obj.nullableString("name"),
            pluginClassName = obj.nullableString("pluginClassName"),
            requiresResources = obj.booleanOr("requiresResources", false),
            version = obj.intOr("version", 0),
        )
    }

    fun readState(text: String): ExtensionState? {
        val obj = parseObject(text) ?: return null
        val repositories = obj.objectsOrEmpty("repositories").map { item ->
            SavedRepository(
                url = item.stringOr("url", ""),
                name = item.stringOr("name", ""),
            )
        }
        val installed = obj.objectsOrEmpty("installed").map { item ->
            InstalledExtension(
                internalName = item.stringOr("internalName", ""),
                name = item.stringOr("name", ""),
                version = item.intOr("version", 0),
                fileName = item.stringOr("fileName", ""),
                fileHash = item.nullableString("fileHash"),
                repositoryUrl = item.nullableString("repositoryUrl"),
                pluginUrl = item.nullableString("pluginUrl"),
                enabled = item.booleanOr("enabled", true),
                installedAt = item.longOr("installedAt", 0L),
            )
        }
        return ExtensionState(repositories = repositories, installed = installed)
    }

    fun writeState(state: ExtensionState): String {
        val repositories = JSONArray()
        for (repository in state.repositories) {
            repositories.put(
                JSONObject()
                    .put("url", repository.url)
                    .put("name", repository.name)
            )
        }
        val installed = JSONArray()
        for (extension in state.installed) {
            installed.put(
                JSONObject()
                    .put("internalName", extension.internalName)
                    .put("name", extension.name)
                    .put("version", extension.version)
                    .put("fileName", extension.fileName)
                    .put("fileHash", extension.fileHash ?: JSONObject.NULL)
                    .put("repositoryUrl", extension.repositoryUrl ?: JSONObject.NULL)
                    .put("pluginUrl", extension.pluginUrl ?: JSONObject.NULL)
                    .put("enabled", extension.enabled)
                    .put("installedAt", extension.installedAt)
            )
        }
        return JSONObject()
            .put("repositories", repositories)
            .put("installed", installed)
            .toString()
    }

    private fun parseObject(text: String): JSONObject? =
        runCatching { JSONObject(text) }.getOrNull()

    private fun JSONObject.isPresent(key: String): Boolean =
        has(key) && !isNull(key)

    private fun JSONObject.stringOr(key: String, fallback: String): String =
        if (isPresent(key)) optString(key, fallback) else fallback

    private fun JSONObject.nullableString(key: String): String? =
        if (isPresent(key)) optString(key) else null

    private fun JSONObject.intOr(key: String, fallback: Int): Int =
        if (isPresent(key)) optInt(key, fallback) else fallback

    private fun JSONObject.longOr(key: String, fallback: Long): Long =
        if (isPresent(key)) optLong(key, fallback) else fallback

    private fun JSONObject.nullableLong(key: String): Long? {
        if (!isPresent(key)) return null
        val value = opt(key)
        if (value == null || value === JSONObject.NULL) return null
        return optLong(key, 0L)
    }

    private fun JSONObject.booleanOr(key: String, fallback: Boolean): Boolean =
        if (isPresent(key)) optBoolean(key, fallback) else fallback

    private fun JSONObject.stringListOrEmpty(key: String): List<String> =
        nullableStringList(key).orEmpty()

    private fun JSONObject.nullableStringList(key: String): List<String>? {
        if (!isPresent(key)) return null
        val array = optJSONArray(key) ?: return null
        return array.stringList()
    }

    private fun JSONArray.stringList(): List<String> {
        val values = ArrayList<String>(length())
        for (index in 0 until length()) {
            if (!isNull(index)) values.add(optString(index))
        }
        return values
    }

    private fun JSONObject.objectsOrEmpty(key: String): List<JSONObject> {
        if (!isPresent(key)) return emptyList()
        val array = optJSONArray(key) ?: return emptyList()
        val values = ArrayList<JSONObject>(array.length())
        for (index in 0 until array.length()) {
            array.optJSONObject(index)?.let { values.add(it) }
        }
        return values
    }
}
