package app.duetwatch.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UpdaterTest {
    private val base = "https://github.com/kkarageorge/Kookaburra/releases/download/duet-watch"

    private fun release(vararg assets: Pair<String, String>) =
        """{"tag_name":"duet-watch","name":"Duet Watch 1.0.7","assets":[${assets.joinToString(",") { """{"name":"${it.first}","browser_download_url":"${it.second}"}""" }}]}"""

    @Test
    fun aReleaseGivesItsVersionAndBothApps() {
        val r = Updater.parse(release(
            "duet-watch-watch.apk" to "$base/duet-watch-watch.apk",
            "SHA256SUMS.txt" to "$base/SHA256SUMS.txt",
            "duet-watch-phone.apk" to "$base/duet-watch-phone.apk",
        ))
        assertEquals("1.0.7", r.version)
        assertEquals("$base/duet-watch-phone.apk", r.phoneUrl)
        assertEquals("$base/duet-watch-watch.apk", r.watchUrl)
    }

    @Test
    fun aMissingAppIsNullAndADownloadFromElsewhereIsRefused() {
        assertNull(Updater.parse(release()).phoneUrl)
        assertThrows(IllegalArgumentException::class.java) {
            Updater.parse(release("duet-watch-phone.apk" to "https://example.com/duet-watch-phone.apk"))
        }
        assertThrows(Exception::class.java) { Updater.parse("""{"message":"Not Found"}""") }
    }
}
