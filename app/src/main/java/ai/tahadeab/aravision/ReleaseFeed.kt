package ai.tahadeab.aravision

import java.io.IOException
import java.net.*
import org.json.JSONArray

internal enum class FeedState { UNAVAILABLE, UNAUTHORIZED, LIMITED, OFFLINE, EMPTY, CURRENT, FOUND, INVALID }
internal data class Reply(val code:Int,val text:String="",val limited:Boolean=false)
internal data class Candidate(val state:FeedState,val base:String="",val version:Int=0,val payload:String?=null)
internal fun interface ReleaseSource { fun check(installed:Int,beta:Boolean):Candidate }

internal fun getSmall(url:String):Reply {
    var current=url
    repeat(6){
        val parsed=URL(current)
        require(parsed.protocol.equals("https",ignoreCase=true))
        val c=parsed.openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects=false
            c.connectTimeout=10000
            c.readTimeout=15000
            c.setRequestProperty("User-Agent","AraVision-AI/${BuildConfig.VERSION_NAME}")
            val code=c.responseCode
            if(code in listOf(301,302,303,307,308)){
                val loc=c.getHeaderField("Location") ?: return Reply(code)
                val next=URL(parsed,loc)
                if(!next.protocol.equals("https",ignoreCase=true)) return Reply(code)
                current=next.toString()
            } else {
                if(code!=200) return Reply(code,limited=c.getHeaderField("X-RateLimit-Remaining")=="0" ||
                    c.getHeaderField("Retry-After")!=null)
                val out=java.io.ByteArrayOutputStream()
                c.inputStream.use {
                    val bytes=ByteArray(8192)
                    while(true){
                        val count=it.read(bytes)
                        if(count<0) break
                        require(out.size()+count<=2097152)
                        out.write(bytes,0,count)
                    }
                }
                return Reply(code,out.toString("UTF-8"))
            }
        } finally { c.disconnect() }
    }
    return Reply(310)
}

internal fun allowedRepo(repo:String)=repo.matches(Regex("[A-Za-z0-9-]+/[A-Za-z0-9_-]+"))

internal val semverTag=Regex("v(0|[1-9][0-9]{0,8})([.](0|[1-9][0-9]{0,8})){2}")
internal class GithubFeed(private val repo:String,private val readAsset:(String)->String=::metadata,private val fetch:(String)->Reply=::getSmall):ReleaseSource {
    override fun check(installed:Int,beta:Boolean):Candidate {
        if(!allowedRepo(repo))
            return Candidate(FeedState.UNAVAILABLE)
        // Zero-rate-limit direct path for stable releases (bypasses api.github.com 60 req/hr cap).
        if(!beta){
            try {
                val direct=fetch("https://github.com/$repo/releases/latest/download/release.json")
                if(direct.code==200 && direct.text.isNotBlank()){
                    val record=org.json.JSONObject(direct.text)
                    val tag="v"+record.getString("versionName")
                    val version=record.getInt("versionCode")
                    if(tag.matches(semverTag) && version>0){
                        val base="https://github.com/$repo/releases/download/$tag/"
                        return Candidate(if(version>installed) FeedState.FOUND else FeedState.CURRENT,
                            base,version,direct.text)
                    }
                }
            } catch(_:IOException){ /* Fall through to API fallback below. */ }
            catch(_:Exception){ /* Fall through to API fallback below. */ }
        }
        var latest=Candidate(FeedState.EMPTY)
        try {
            for(page in 1..20){
                val r=fetch("https://api.github.com/repos/$repo/releases?per_page=30&page=$page")
                if(r.code!=200) return Candidate(when {
                    r.code==429 || r.code==403 && r.limited -> FeedState.LIMITED
                    r.code==401 || r.code==403 -> FeedState.UNAUTHORIZED
                    else -> FeedState.UNAVAILABLE
                })
                val list=JSONArray(r.text)
                for(i in 0 until list.length()){
                    val item=list.getJSONObject(i)
                    if(item.getBoolean("draft") || item.getBoolean("prerelease")!=beta) continue
                    val tag=item.getString("tag_name")
                    val base="https://github.com/$repo/releases/download/$tag/"
                    val raw=when {
                        tag.matches(semverTag) -> {
                            val assets=item.optJSONArray("assets") ?: continue
                            if((0 until assets.length()).none { assets.getJSONObject(it).getString("name")=="release.json" }) continue
                            readAsset(base+"release.json")
                        }
                        tag.matches(Regex("android-[1-9][0-9]{0,8}")) -> null
                        else -> continue
                    }
                    val version=if(raw==null) tag.substringAfter('-').toInt() else {
                        val record=org.json.JSONObject(raw)
                        require("v"+record.getString("versionName")==tag)
                        record.getInt("versionCode").also { require(it>0) }
                    }
                    if(version>latest.version) latest=Candidate(if(version>installed) FeedState.FOUND else FeedState.CURRENT,
                        base,version,raw)
                }
                if(list.length()<30) return latest
            }
        } catch(_:IOException){ return Candidate(FeedState.OFFLINE) }
        catch(_:Exception){ return Candidate(FeedState.INVALID) }
        return Candidate(FeedState.INVALID)
    }
}
