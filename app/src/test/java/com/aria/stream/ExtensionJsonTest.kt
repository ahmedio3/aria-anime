package com.aria.stream

import com.aria.stream.extensions.ExtensionJson
import com.aria.stream.extensions.ExtensionState
import com.aria.stream.extensions.InstalledExtension
import com.aria.stream.extensions.SavedRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExtensionJsonTest {

    @Test
    fun repositoryParsesTheArabicRepo() {
        val repo = ExtensionJson.parseRepository(
            """
            {
              "iconUrl": "https://example.com/icon.png",
              "name": "3rabi عربي",
              "description": "Arabic extensions",
              "manifestVersion": 1,
              "pluginLists": ["https://raw.githubusercontent.com/Abodabodd/re-3arabi/refs/heads/builds/plugins.json"]
            }
            """.trimIndent(),
            "https://raw.githubusercontent.com/Abodabodd/re-3arabi/refs/heads/builds/repo.json"
        )!!
        assertEquals("3rabi عربي", repo.name)
        assertEquals(1, repo.manifestVersion)
        assertEquals(
            listOf("https://raw.githubusercontent.com/Abodabodd/re-3arabi/refs/heads/builds/plugins.json"),
            repo.pluginLists
        )
        assertEquals(
            "https://raw.githubusercontent.com/Abodabodd/re-3arabi/refs/heads/builds/repo.json",
            repo.sourceUrl
        )
    }

    @Test
    fun pluginsIndexDropsEntriesWithBlankInternalName() {
        val plugins = ExtensionJson.parsePlugins(
            """
            [
              {
                "url": "https://example.com/Anim3rb.cs3",
                "status": 1,
                "version": 2,
                "name": "Anime3rb",
                "internalName": "Anim3rb",
                "authors": ["someone"],
                "description": "Arabic anime",
                "fileSize": 29742,
                "repositoryUrl": "https://example.com/repo.json",
                "language": "ar",
                "tvTypes": ["TvSeries", "Anime"],
                "iconUrl": "https://example.com/icon.png",
                "apiVersion": 1,
                "fileHash": "sha256-60549f8a"
              },
              {
                "url": "https://example.com/Blank.cs3",
                "status": 1,
                "version": 1,
                "name": "Blank",
                "internalName": "",
                "authors": [],
                "description": null,
                "fileSize": null,
                "repositoryUrl": null,
                "language": "ar",
                "tvTypes": null,
                "iconUrl": null,
                "apiVersion": 1,
                "fileHash": null
              }
            ]
            """.trimIndent()
        )!!
        assertEquals(1, plugins.size)
        val plugin = plugins[0]
        assertEquals("https://example.com/Anim3rb.cs3", plugin.url)
        assertEquals(1, plugin.status)
        assertEquals(2, plugin.version)
        assertEquals(1, plugin.apiVersion)
        assertEquals("Anime3rb", plugin.name)
        assertEquals("Anim3rb", plugin.internalName)
        assertEquals(listOf("someone"), plugin.authors)
        assertEquals("Arabic anime", plugin.description)
        assertEquals("https://example.com/repo.json", plugin.repositoryUrl)
        assertEquals(listOf("TvSeries", "Anime"), plugin.tvTypes)
        assertEquals("ar", plugin.language)
        assertEquals("https://example.com/icon.png", plugin.iconUrl)
        assertEquals(29742L, plugin.fileSize)
        assertEquals("sha256-60549f8a", plugin.fileHash)
    }

    @Test
    fun manifestParses() {
        val manifest = ExtensionJson.parseManifest(
            """{"pluginClassName":"com.anim3rb.anim3rbPlugin","name":"Anim3rb","version":2,"requiresResources":false}"""
        )!!
        assertEquals("Anim3rb", manifest.name)
        assertEquals("com.anim3rb.anim3rbPlugin", manifest.pluginClassName)
        assertEquals(2, manifest.version)
        assertEquals(false, manifest.requiresResources)
    }

    @Test
    fun stateRoundTripsEveryField() {
        val state = ExtensionState(
            repositories = listOf(
                SavedRepository(
                    url = "https://example.com/repo.json",
                    name = "Example"
                )
            ),
            installed = listOf(
                InstalledExtension(
                    internalName = "Anim3rb",
                    name = "Anime3rb",
                    version = 2,
                    fileName = "Anim3rb-1234.cs3",
                    fileHash = "sha256-abc",
                    repositoryUrl = "https://example.com/repo.json",
                    pluginUrl = "https://example.com/Anim3rb.cs3",
                    enabled = false,
                    installedAt = 123456789L
                )
            )
        )
        val restored = ExtensionJson.readState(ExtensionJson.writeState(state))!!
        assertEquals(1, restored.repositories.size)
        val repository = restored.repositories[0]
        assertEquals("https://example.com/repo.json", repository.url)
        assertEquals("Example", repository.name)
        assertEquals(1, restored.installed.size)
        val installed = restored.installed[0]
        assertEquals("Anim3rb", installed.internalName)
        assertEquals("Anime3rb", installed.name)
        assertEquals(2, installed.version)
        assertEquals("Anim3rb-1234.cs3", installed.fileName)
        assertEquals("sha256-abc", installed.fileHash)
        assertEquals("https://example.com/repo.json", installed.repositoryUrl)
        assertEquals("https://example.com/Anim3rb.cs3", installed.pluginUrl)
        assertEquals(false, installed.enabled)
        assertEquals(123456789L, installed.installedAt)
    }

    @Test
    fun malformedJsonReturnsNullForAllParsers() {
        assertNull(ExtensionJson.parseRepository("not json", "https://example.com/repo"))
        assertNull(ExtensionJson.parsePlugins("not json"))
        assertNull(ExtensionJson.parseManifest("not json"))
        assertNull(ExtensionJson.readState("not json"))
    }
}
