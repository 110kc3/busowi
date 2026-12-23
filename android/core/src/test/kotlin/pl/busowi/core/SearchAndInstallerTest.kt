package pl.busowi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.busowi.core.data.Stop
import pl.busowi.core.search.StopSearch
import pl.busowi.core.update.InstallResult
import pl.busowi.core.update.PackageInstaller
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class SearchAndInstallerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun searchIgnoresCaseAndPolishDiacritics() {
        val search = StopSearch(listOf(
            Stop(0, "Katowice Rynek", "01", 0.0, 0.0, "s0"),
            Stop(1, "Katowice Rynek", "02", 0.0, 0.0, "s1"),
            Stop(2, "Łabędy Strzelców Bytomskich", "01", 0.0, 0.0, "s2"),
            Stop(3, "Rynek Katowice Kolejowa", "01", 0.0, 0.0, "s3"),
        ))
        assertEquals(listOf("Katowice Rynek", "Rynek Katowice Kolejowa"), search.search("kato rynek").map { it.name })
        assertEquals(2, search.search("katowice rynek").first().stops.size)
        assertEquals("Łabędy Strzelców Bytomskich", search.search("labedy strz").single().name)
        assertTrue(search.search("  ").isEmpty())
    }

    private fun gzip(bytes: ByteArray): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun installer(version: String, payload: ByteArray, checksum: String? = null): PackageInstaller {
        val packed = gzip(payload)
        val manifest = """
            {"schema_version":1,"feed_version":"$version","first_date":"20261211","last_date":"20261231",
             "package":{"file":"busowi-data-$version.sqlite.gz","bytes":${packed.size},"sha256":"${checksum ?: sha256(packed)}"},
             "alerts":[]}
        """.trimIndent()
        return PackageInstaller(
            directory = temporary.root,
            releaseUrl = "https://example.invalid",
            open = { url -> ByteArrayInputStream(if (url.endsWith("manifest.json")) manifest.toByteArray() else packed) },
            isUsable = { it.readText() == payload.decodeToString() },
        )
    }

    @Test
    fun installsVerifiedPackagesAndKeepsThePreviousOne() {
        assertEquals(InstallResult.Installed("v1"), installer("v1", "one".toByteArray()).update())
        assertEquals(InstallResult.AlreadyCurrent("v1"), installer("v1", "one".toByteArray()).update())
        val second = installer("v2", "two".toByteArray())
        assertEquals(InstallResult.Installed("v2"), second.update())
        assertEquals("two", second.currentPackage()!!.readText())
        assertEquals("one", second.previousPackage()!!.readText())
        assertEquals("one", second.fallBackToPrevious()!!.readText())
        assertNull(second.previousPackage())
    }

    @Test
    fun installsARebuiltPackageOfTheSameFeedVersion() {
        installer("v1", "ids of 22 December".toByteArray()).update()
        val rebuilt = installer("v1", "ids of 25 December".toByteArray())
        assertEquals(InstallResult.Installed("v1"), rebuilt.update())
        assertEquals("ids of 25 December", rebuilt.currentPackage()!!.readText())
        assertEquals("ids of 22 December", rebuilt.previousPackage()!!.readText())
        assertEquals(InstallResult.AlreadyCurrent("v1"), rebuilt.update())
    }

    @Test
    fun replacesAPackageThatAnOlderAppVersionInstalled() {
        temporary.newFile("v1.sqlite").writeText("old name")
        temporary.newFile("current.txt").writeText("v1.sqlite")
        val updated = installer("v1", "new name".toByteArray())
        assertEquals(InstallResult.Installed("v1"), updated.update())
        assertEquals("new name", updated.currentPackage()!!.readText())
        assertEquals("old name", updated.previousPackage()!!.readText())
    }

    @Test
    fun rejectsPackagesWithWrongChecksum() {
        val broken = installer("v3", "three".toByteArray(), checksum = "00")
        assertThrows(IOException::class.java) { broken.update() }
        assertNull(broken.currentPackage())
        assertTrue(temporary.root.listFiles()!!.none { it.name.endsWith(".download") })
    }
}
