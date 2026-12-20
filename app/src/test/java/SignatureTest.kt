package ai.tahadeab.aravision
import java.security.*
import java.util.Base64
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class SignatureTest {
    @Test fun directReleaseRequiresExactTagPathAndPinPolicy(){
        val base="https://github.com/tahadeab-ai/aravision-ai/releases/download/v0.3.0/"
        val sha="a".repeat(64)
        val raw="""{"versionCode":8,"versionName":"0.3.0","notes":{"ar":"جديد","en":"New"},"package":"p","bytes":123,"channel":"stable","abi":"arm64-v8a","expiry":200,"url":"${base}AraVision-AI-0.3.0-arm64.apk","signer":"$sha","sha256":"$sha","minSdk":26}"""
        fun parse(input:String,pin:String="")=verifyRelease(input,"",pin,Candidate(FeedState.FOUND,base,8),"p",7,false,100)
        Assert.assertEquals(8,parse(raw).version)
        Assert.assertThrows(Exception::class.java){parse(raw.replace("arm64.apk","debug.apk"))}
        Assert.assertThrows(Exception::class.java){parse(raw.replace("github.com","other.example"))}
        Assert.assertThrows(Exception::class.java){parse(raw,"invalid")}
    }

    @Test fun signedBytes(){
        val pair=KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pin=Base64.getEncoder().encodeToString(pair.public.encoded)
        val sha=pair.public.encoded.sha()
        val raw="""{"versionCode":6,"versionName":"v","notes":{"ar":"أ","en":"a"},"keyId":"$sha","package":"p","bytes":123,"channel":"stable","abi":"arm64-v8a","expiry":200,"url":"https://github.com/a/b/AraVision.apk","signer":"$sha","sha256":"$sha","minSdk":26}"""
        val signature=Signature.getInstance("SHA256withRSA").run {
            initSign(pair.private); update(raw.toByteArray()); Base64.getEncoder().encodeToString(sign())
        }
        fun check(body:String=raw,installed:Int=5,beta:Boolean=false,now:Long=100)=
            verifyRelease(body,signature,pin,Candidate(FeedState.FOUND,"https://github.com/a/b/",6),"p",installed,beta,now)
        Assert.assertEquals(6,check().version)
        Assert.assertThrows(Exception::class.java){
            verifyRelease(raw,signature,pin,Candidate(FeedState.FOUND,"https://github.com/a/b/",6),"wrong",5,false,100)
        }
        Assert.assertThrows(Exception::class.java){ check(raw+" ") }
        Assert.assertThrows(Exception::class.java){ check("{") }
        Assert.assertThrows(Exception::class.java){ check(now=200) }
        Assert.assertThrows(Exception::class.java){ check(installed=6) }
        Assert.assertThrows(Exception::class.java){ check(beta=true) }
        Assert.assertThrows(Exception::class.java){ redirect("https://github.com.evil.invalid/path") }
    }
}
