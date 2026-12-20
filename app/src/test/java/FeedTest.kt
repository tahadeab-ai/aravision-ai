package ai.tahadeab.aravision
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class FeedTest {
    @Test fun semverReadsCodeFromAsset(){
        val list="""[{"draft":false,"prerelease":false,"tag_name":"v0.3.0","assets":[{"name":"release.json"}]}]"""
        val feed=GithubFeed("example/files",{"""{"versionName":"0.3.0","versionCode":8}"""}) { Reply(200,list) }
        Assert.assertEquals(8,feed.check(7,false).version)
        Assert.assertEquals(FeedState.CURRENT,feed.check(8,false).state)
        Assert.assertEquals(FeedState.INVALID,GithubFeed("example/files",{"{}"}) { Reply(200,list) }.check(7,false).state)
    }

    @Test fun pages(){
        val item="""{"draft":false,"prerelease":false,"tag_name":"android-6"}"""
        val feed=GithubFeed("example/files"){ Reply(200,if(it.endsWith("=1")) List(30){"""{"draft":true}"""}.joinToString(",","[","]") else "[$item]") }
        Assert.assertEquals(FeedState.FOUND,feed.check(5,false).state)
        Assert.assertEquals(FeedState.CURRENT,feed.check(6,false).state)
        Assert.assertEquals(FeedState.EMPTY,feed.check(5,true).state)
        for((code,state) in mapOf(404 to FeedState.UNAVAILABLE,403 to FeedState.UNAUTHORIZED,
            429 to FeedState.LIMITED,200 to FeedState.INVALID)){
            Assert.assertEquals(state,GithubFeed("example/files"){Reply(code,"bad")}.check(1,false).state)
        }
    }

    @Test fun transportAndDistribution(){
        Assert.assertTrue(allowedRepo("TAHADEAB-AI/aravision-ai"))
        Assert.assertFalse(allowedRepo("owner/repo?secret"))
        Assert.assertEquals(FeedState.OFFLINE,GithubFeed("example/files"){ throw java.io.IOException() }.check(1,false).state)
        Assert.assertEquals(FeedState.LIMITED,GithubFeed("example/files"){ Reply(403,limited=true) }.check(1,false).state)
        val feed=GithubFeed("example/files"){ Reply(200,"""[
            {"draft":false,"prerelease":true,"tag_name":"android-12"},
            {"draft":false,"prerelease":false,"tag_name":"android-10"},
            {"draft":false,"prerelease":false,"tag_name":"android-9"}]""") }
        Assert.assertEquals(10,feed.check(8,false).version)
        Assert.assertEquals(12,feed.check(8,true).version)
    }

    @Test fun interruptedAndModifiedFiles(){
        val file=java.io.File.createTempFile("synthetic",".part")
        try {
            val release=SignedRelease(6,"v",4,"abcd".toByteArray().sha(),"","",26,"","",100)
            file.writeText("ab")
            Assert.assertFalse(file.matchesRelease(release))
            file.appendText("cd")
            Assert.assertTrue(file.matchesRelease(release))
            file.writeText("abce")
            Assert.assertFalse(file.matchesRelease(release))
        } finally { file.delete() }
    }

    @Suppress("DEPRECATION")
    @Test fun installerAndPersistedUpgrade(){
        val uri=android.net.Uri.parse("content://example.files/upgrade/ready.apk")
        val intent=installerIntent(uri)
        Assert.assertEquals(android.content.Intent.ACTION_INSTALL_PACKAGE,intent.action)
        Assert.assertEquals(uri,intent.data)
        Assert.assertEquals(1,intent.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        Assert.assertTrue(intent.getBooleanExtra(android.content.Intent.EXTRA_RETURN_RESULT,false))
        Assert.assertEquals("INSTALL_CANCELLED",installResult(android.app.Activity.RESULT_CANCELED))
        Assert.assertEquals("INSTALL_FAILED",installResult(android.app.Activity.RESULT_FIRST_USER))
        val ctx=org.robolectric.RuntimeEnvironment.getApplication()
        ctx.updates.edit().putInt("installTarget",ctx.installedCode+1).putBoolean("beta",true).commit()
        ctx.reconcileInstall()
        Assert.assertTrue(ctx.updates.contains("installTarget"))
        ctx.updates.edit().putInt("installTarget",ctx.installedCode).commit()
        ctx.reconcileInstall()
        Assert.assertEquals("INSTALLED",ctx.updates.getString("status",null))
        Assert.assertTrue(ctx.updates.getBoolean("beta",false))
    }
}
