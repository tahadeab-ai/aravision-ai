package ai.tahadeab.aravision
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class FeedTest {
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
}
