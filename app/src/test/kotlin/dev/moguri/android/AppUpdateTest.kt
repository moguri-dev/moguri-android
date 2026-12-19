package dev.moguri.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {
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
}
