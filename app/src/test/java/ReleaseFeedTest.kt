package ai.tahadeab.aravision

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ReleaseFeedTest {
    @Test
    fun stableChannelUsesDirectReleaseJsonWithoutApi() {
        val requested = mutableListOf<String>()
        val payload = """{"versionName":"0.7.0","versionCode":13}"""
        val feed = GithubFeed("tahadeab-ai/aravision-ai") { url ->
            requested.add(url)
            if (url.endsWith("/releases/latest/download/release.json")) Reply(200, payload)
            else error("Should not hit api.github.com when direct release.json succeeds: $url")
        }
        val candidate = feed.check(installed = 12, beta = false)
        assertEquals(FeedState.FOUND, candidate.state)
        assertEquals(13, candidate.version)
        assertEquals("https://github.com/tahadeab-ai/aravision-ai/releases/download/v0.7.0/", candidate.base)
        assertEquals(payload, candidate.payload)
        assertEquals(1, requested.size)
        assertTrue(requested.single().startsWith("https://github.com/tahadeab-ai/aravision-ai/releases/latest/download/release.json"))

        val current = feed.check(installed = 13, beta = false)
        assertEquals(FeedState.CURRENT, current.state)
    }

    @Test
    fun fallsBackToApiWhenDirectReleaseJsonUnavailable() {
        val requested = mutableListOf<String>()
        val list = """[{"draft":false,"prerelease":false,"tag_name":"v0.7.0","assets":[{"name":"release.json"}]}]"""
        val feed = GithubFeed(
            repo = "tahadeab-ai/aravision-ai",
            readAsset = { """{"versionName":"0.7.0","versionCode":13}""" },
        ) { url ->
            requested.add(url)
            if (url.contains("releases/latest/download/release.json")) Reply(404)
            else Reply(200, list)
        }
        val candidate = feed.check(installed = 12, beta = false)
        assertEquals(FeedState.FOUND, candidate.state)
        assertEquals(13, candidate.version)
        assertTrue(requested.any { it.contains("releases/latest/download/release.json") })
        assertTrue(requested.any { it.contains("api.github.com") })
    }

    @Test
    fun betaChannelSkipsDirectLatestEndpoint() {
        val requested = mutableListOf<String>()
        val list = """[{"draft":false,"prerelease":true,"tag_name":"v0.8.0","assets":[{"name":"release.json"}]}]"""
        val feed = GithubFeed(
            repo = "tahadeab-ai/aravision-ai",
            readAsset = { """{"versionName":"0.8.0","versionCode":14}""" },
        ) { url ->
            requested.add(url)
            Reply(200, list)
        }
        val candidate = feed.check(installed = 13, beta = true)
        assertEquals(FeedState.FOUND, candidate.state)
        assertEquals(14, candidate.version)
        assertFalse(requested.any { it.contains("releases/latest/download/release.json") })
    }
}
