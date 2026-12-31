package dev.moguri.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit.HOURS
import java.util.concurrent.TimeUnit.MINUTES

class AppUpdateTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val base = "https://github.com/moguri-dev/moguri-android/releases/download"
    private fun release(tag: String = "v1.2.3", apk: String = "$base/v1.2.3/moguri-1.2.3.apk", sums: String = "$base/v1.2.3/SHA256SUMS", extra: String = "") =
        """{"tag_name":"$tag"$extra,"assets":[{"name":"moguri-1.2.3.apk","browser_download_url":"$apk"},{"name":"SHA256SUMS","browser_download_url":"$sums"}]}"""

    @Test
    fun `a published release yields its version and both downloads`() {
        assertEquals(AppRelease("1.2.3", "moguri-1.2.3.apk", "$base/v1.2.3/moguri-1.2.3.apk", "$base/v1.2.3/SHA256SUMS"), AppUpdate.parse(release()))
    }

    @Test
    fun `drafts, prereleases, odd tags and broken JSON are ignored`() {
        assertNull(AppUpdate.parse(release(extra = ""","draft":true""")))
        assertNull(AppUpdate.parse(release(extra = ""","prerelease":true""")))
        assertNull(AppUpdate.parse(release(tag = "v1.2.3-beta.1")))
        assertNull(AppUpdate.parse(release(tag = "latest")))
        assertNull(AppUpdate.parse("not json"))
        assertNull(AppUpdate.parse("""{"tag_name":"v1.2.3","assets":[]}"""))
    }

    @Test
    fun `downloads from anywhere but this release are refused`() {
        assertNull(AppUpdate.parse(release(apk = "https://example.invalid/moguri-1.2.3.apk")))
        assertNull(AppUpdate.parse(release(apk = "$base/v9.9.9/moguri-1.2.3.apk")))
        assertNull(AppUpdate.parse(release(sums = "https://example.invalid/SHA256SUMS")))
    }

    @Test
    fun `only a higher plain version is newer`() {
        assertTrue(AppUpdate.newer("0.2.1", "0.2.0"))
        assertTrue(AppUpdate.newer("0.10.0", "0.9.9"))
        assertTrue(AppUpdate.newer("1.0.0", "0.99.99"))
        assertFalse(AppUpdate.newer("0.2.1", "0.2.1"))
        assertFalse(AppUpdate.newer("0.2.0", "0.2.1"))
        assertFalse(AppUpdate.newer("0.3.0-beta.1", "0.2.1"))
        assertFalse(AppUpdate.newer("0.3.0", "debug"))
    }

    @Test
    fun `the checksum is read for the exact file name`() {
        val sum = "ab".repeat(32)
        val other = "cd".repeat(32)
        assertEquals(sum, AppUpdate.expectedSha256("$other  ./other.apk\n${sum.uppercase()}  ./moguri-1.2.3.apk\n", "moguri-1.2.3.apk"))
        assertEquals(sum, AppUpdate.expectedSha256("$sum *moguri-1.2.3.apk", "moguri-1.2.3.apk"))
        assertNull(AppUpdate.expectedSha256("$sum  ./moguri-1.2.4.apk", "moguri-1.2.3.apk"))
        assertNull(AppUpdate.expectedSha256("short  ./moguri-1.2.3.apk", "moguri-1.2.3.apk"))
    }

    @Test
    fun `only Obtainium as the installer turns the update prompt off`() {
        assertTrue(AppUpdate.managedByObtainium("dev.imranr.obtainium"))
        assertTrue(AppUpdate.managedByObtainium("dev.imranr.obtainium.fdroid"))
        for (installer in listOf(null, "dev.moguri.android", "com.google.android.packageinstaller", "dev.imranr.obtainium.other")) assertFalse(AppUpdate.managedByObtainium(installer))
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `a download is kept only when its checksum matches`() {
        val bytes = ByteArray(200_000) { (it % 251).toByte() }
        val apk = File(folder.root, "moguri-1.2.3.apk")
        assertThrows(UpdateException::class.java) { AppUpdate.save(bytes.inputStream(), apk, "ab".repeat(32), 1_000_000) }
        assertThrows(UpdateException::class.java) { AppUpdate.save(bytes.inputStream(), apk, sha256(bytes), 100_000) }
        val cutOff = object : InputStream() {
            override fun read(): Int = throw IOException("Generated")
        }
        assertThrows(IOException::class.java) { AppUpdate.save(cutOff, apk, sha256(bytes), 1_000_000) }
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
        AppUpdate.save(bytes.inputStream(), apk, sha256(bytes), 1_000_000)
        assertEquals(listOf("moguri-1.2.3.apk"), folder.root.list()!!.toList())
        assertTrue(bytes.contentEquals(apk.readBytes()))
    }

    @Test
    fun `only a newer version of this app with the same key is accepted`() {
        val installed = ApkIdentity("dev.moguri.android", 1_002_003, setOf("key-a"))
        val update = installed.copy(versionCode = 1_002_004)
        AppUpdate.verify(installed, update)
        // A replaced key counts only when the APK proves it.
        AppUpdate.verify(installed, update.copy(signers = setOf("key-b"), history = setOf("key-a", "key-b")))
        for (bad in listOf(
            null, installed, update.copy(versionCode = 1_002_002), update.copy(packageName = "dev.example.other"), update.copy(signers = emptySet(), history = emptySet()),
            update.copy(signers = setOf("key-b"), history = setOf("key-b")), update.copy(signers = setOf("key-a", "key-b"), history = setOf("key-a", "key-b")),
        )) assertThrows("$bad", UpdateException::class.java) { AppUpdate.verify(installed, bad) }
        assertThrows(UpdateException::class.java) { AppUpdate.verify(installed.copy(signers = emptySet()), update.copy(signers = emptySet())) }
    }

    @Test
    fun `the newest download above the installed version is picked up`() {
        val files = listOf("moguri-1.2.3.apk", "moguri-1.10.0.apk", "moguri-1.9.0.apk", "moguri-2.0.0.apk.part", "other.apk")
        assertEquals("1.10.0", AppUpdate.newestDownload(files, "1.2.3"))
        assertNull(AppUpdate.newestDownload(files, "1.10.0"))
    }

    @Test
    fun `an update is checked for and offered without nagging`() {
        val now = 1_800_000_000_000L
        assertTrue(UpdateRules.checkDue(now, 0))
        assertTrue(UpdateRules.checkDue(now, now - HOURS.toMillis(1)))
        assertFalse(UpdateRules.checkDue(now, now - MINUTES.toMillis(5)))
        // A clock that was set back must not hold checks off.
        assertTrue(UpdateRules.checkDue(now, now + HOURS.toMillis(5)))
        assertTrue(UpdateRules.offerDue("1.2.4", now, "1.2.3", now))
        assertFalse(UpdateRules.offerDue("1.2.4", now, "1.2.4", now - HOURS.toMillis(23)))
        assertTrue(UpdateRules.offerDue("1.2.4", now, "1.2.4", now - HOURS.toMillis(24)))
    }

    @Test
    fun `only a person's request downloads over a metered network`() {
        assertTrue(UpdateRules.mayDownload(asked = false, metered = false))
        assertTrue(UpdateRules.mayDownload(asked = true, metered = true))
        assertFalse(UpdateRules.mayDownload(asked = false, metered = true))
    }

    @Test
    fun `an install goes on only when the person allowed it a moment ago`() {
        val now = 1_800_000_000_000L
        assertTrue(UpdateRules.resumeInstall(now, now - MINUTES.toMillis(1), allowed = true))
        assertFalse(UpdateRules.resumeInstall(now, now - MINUTES.toMillis(1), allowed = false))
        assertFalse(UpdateRules.resumeInstall(now, now - MINUTES.toMillis(30), allowed = true))
    }
}
