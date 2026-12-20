package ai.tahadeab.aravision

import java.net.*
import java.util.Base64
import java.security.*
import java.security.spec.X509EncodedKeySpec
import org.json.JSONObject

internal fun ByteArray.hex()=joinToString("") { "%02x".format(it) }
internal fun ByteArray.sha()=MessageDigest.getInstance("SHA-256").digest(this).hex()

internal data class SignedRelease(val version:Int,val name:String,val size:Long,val digest:String,
    val signer:String,val url:String,val sdk:Int,val ar:String,val en:String,val expiry:Long)

internal fun verifyRelease(raw:String,sig:String,pin:String,base:Candidate,pkg:String,installed:Int,
                           beta:Boolean,now:Long=System.currentTimeMillis()/1000):SignedRelease {
    require(raw.length<=32768 && sig.length<=1024 && base.state==FeedState.FOUND)
    val m=JSONObject(raw)
    val tag=base.base.trimEnd('/').substringAfterLast('/')
    val modern=tag.matches(semverTag)
    require(m.getString("package")==pkg)
    if(pin.isNotBlank()){
        val public=Base64.getDecoder().decode(pin)
        val key=KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(public))
        require((key as java.security.interfaces.RSAPublicKey).modulus.bitLength()>=2048)
        val verifier=Signature.getInstance("SHA256withRSA")
        verifier.initVerify(key)
        val payload=if(modern) Base64.getDecoder().decode(m.getString("signedPayload")) else raw.toByteArray()
        verifier.update(payload)
        require(verifier.verify(Base64.getDecoder().decode(if(modern) m.getString("signature") else sig)))
        if(modern){
            val verified=JSONObject(String(payload,Charsets.UTF_8))
            for(field in listOf("package","keyId","versionName","versionCode","bytes","sha256","signer","url","minSdk","notes","channel","abi","expiry"))
                require(verified.get(field).toString()==m.get(field).toString())
        }
        require(m.getString("keyId")==public.sha())
    } else require(modern)
    require(m.getString("channel")==if(beta) "beta" else "stable")
    require(m.getString("abi")=="arm64-v8a")
    val notes=m.getJSONObject("notes")
    val r=SignedRelease(m.getInt("versionCode"),m.getString("versionName"),m.getLong("bytes"),
        m.getString("sha256"),m.getString("signer"),m.getString("url"),m.getInt("minSdk"),
        notes.getString("ar"),notes.getString("en"),m.getLong("expiry"))
    require(r.version==base.version && r.version>installed && r.expiry>now)
    if(modern) require(tag=="v"+r.name)
    val file=if(modern) "AraVision-AI-${r.name}-arm64.apk" else "AraVision.apk"
    require(r.url==base.base+file && r.size in 1L..49999999L && r.sdk>=26)
    require(r.name.isNotBlank() && r.ar.isNotBlank() && r.en.isNotBlank())
    require(listOf(r.digest,r.signer).all { it.matches(Regex("[a-f0-9]{64}")) })
    return r
}

internal fun redirect(location:String):URL {
    val u=URI(location)
    require(u.scheme=="https" && u.host=="release-assets.githubusercontent.com" &&
        u.userInfo==null && u.port in listOf(-1,443) && u.fragment==null)
    return u.toURL()
}

internal fun asset(url:String,offset:Long=0,etag:String=""):HttpURLConnection {
    var target=URL(url)
    repeat(2){
        val c=target.openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects=false
            c.connectTimeout=12000
            c.readTimeout=20000
            c.setRequestProperty("Accept-Encoding","identity")
            if(offset>0){
                c.setRequestProperty("Range","bytes=$offset-")
                c.setRequestProperty("If-Range",etag)
            }
            if(c.responseCode !in listOf(301,302,303,307,308)) return c
            target=redirect(requireNotNull(c.getHeaderField("Location")))
        } catch(e:Exception){ c.disconnect(); throw e }
        c.disconnect()
    }
    error("Redirect limit")
}

internal class RateLimited:java.io.IOException()
internal fun HttpURLConnection.checkLimit(){
    if(responseCode==429 || responseCode==403 &&
        (getHeaderField("X-RateLimit-Remaining")=="0" || getHeaderField("Retry-After")!=null))
        throw RateLimited()
}

internal fun metadata(url:String):String {
    val c=asset(url)
    try {
        c.checkLimit()
        require(c.responseCode==200)
        val out=java.io.ByteArrayOutputStream()
        c.inputStream.use { stream ->
            val buf=ByteArray(4096)
            while(true){
                val n=stream.read(buf)
                if(n<0) break
                require(out.size()+n<=32768)
                out.write(buf,0,n)
            }
        }
        return Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(out.toByteArray())).toString()
    } finally { c.disconnect() }
}
