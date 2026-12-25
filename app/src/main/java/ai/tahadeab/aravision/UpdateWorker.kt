package ai.tahadeab.aravision

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.*
import java.nio.file.*
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal val Context.updates get()=getSharedPreferences("updates",Context.MODE_PRIVATE)
internal val Context.updateDir get()=File(filesDir,"updates").apply { mkdirs() }
internal val Context.installedCode get()=packageManager.getPackageInfo(packageName,0).versionCode
internal val configured get()=allowedRepo(BuildConfig.binaryRepo)
internal fun Context.pending():SignedRelease {
    val p=updates
    val version=p.getInt("version",0)
    val tag=p.getString("releaseTag",null) ?: "android-$version"
    require(tag=="android-$version" || tag.matches(semverTag))
    val base="https://github.com/${BuildConfig.binaryRepo}/releases/download/$tag/"
    return verifyRelease(p.getString("raw","")!!,p.getString("sig","")!!,BuildConfig.metadataPin,
        Candidate(FeedState.FOUND,base,version),packageName,installedCode,p.getBoolean("beta",false))
}

internal fun File.digest():String {
    val sha=MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buf=ByteArray(65536)
        while(true){
            val n=input.read(buf)
            if(n<0) break
            sha.update(buf,0,n)
        }
    }
    return sha.digest().hex()
}

internal fun validRange(offset:Long,total:Long,tag:String,newTag:String?,range:String?)=
    offset in 1 until total && tag.matches(Regex("\"[^\"]+\"")) && tag==newTag &&
        range=="bytes $offset-${total-1}/$total"

internal fun File.matchesRelease(r:SignedRelease)=isFile && length()==r.size && digest()==r.digest

internal fun Context.reconcileInstall(){
    val target=updates.getInt("installTarget",0)
    if(target>0 && installedCode>=target){
        updates.edit().remove("installTarget").remove("raw").remove("sig").remove("version")
            .remove("readyDigest").remove("progress").remove("partial").remove("tag")
            .putString("status","INSTALLED").apply()
        File(updateDir,"ready.apk").delete()
        File(updateDir,"pending.part").delete()
    }
}

private val updateMutex=Mutex()
class UpdateWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    private val ctx=applicationContext
    private val prefs=ctx.updates
    private fun status(value:String){ prefs.edit().putString("status",value).apply() }
    override suspend fun doWork():Result=withContext(Dispatchers.IO){
        updateMutex.withLock {
            try {
                if(!configured) return@withLock Result.failure()
                val action=inputData.getString("action")
                if(action==null && prefs.getString("status","") in
                    setOf("WAITING","DOWNLOADING","PAUSED","INSTALLING","CHECKING")) return@withLock Result.success()
                when(action){
                    "download" -> download(ctx.pending())
                    "clear" -> {
                        ctx.updateDir.listFiles()?.forEach { check(it.delete()) }
                        prefs.edit().remove("tag").remove("partial").remove("progress").remove("readyDigest").apply()
                        status("CANCELLED")
                    }
                    else -> {
                        if(action!=null) status("CHECKING")
                        refresh()
                    }
                }
                Result.success()
            } catch(e:CancellationException){ throw e }
            catch(e:RateLimited){ status("LIMITED"); Result.failure() }
            catch(e:IOException){
                status("OFFLINE")
                if(runAttemptCount<3) Result.retry() else Result.failure()
            } catch(e:Exception){
                if(inputData.getString("action")=="download"){
                    File(ctx.updateDir,"pending.part").delete()
                    prefs.edit().remove("partial").remove("tag").remove("progress").apply()
                }
                status("INVALID")
                Result.failure()
            }
        }
    }
    private fun refresh(){
        val beta=prefs.getBoolean("beta",false)
        val c=GithubFeed(BuildConfig.binaryRepo).check(ctx.installedCode,beta)
        if(c.state==FeedState.FOUND){
            val raw=c.payload ?: metadata(c.base+"manifest.json")
            val sig=if(c.payload==null) metadata(c.base+"manifest.sig") else ""
            val release=verifyRelease(raw,sig,BuildConfig.metadataPin,c,ctx.packageName,ctx.installedCode,beta)
            if(beta!=prefs.getBoolean("beta",false)) return
            if(prefs.getString("readyDigest",null)!=release.digest) File(ctx.updateDir,"ready.apk").delete()
            check(prefs.edit().putString("raw",raw).putString("sig",sig).putInt("version",c.version)
                .putString("releaseTag",c.base.trimEnd('/').substringAfterLast('/')).commit())
        } else if(c.state==FeedState.CURRENT || c.state==FeedState.EMPTY) prefs.edit().remove("raw").apply()
        status(c.state.name)
    }
    private suspend fun download(r:SignedRelease){
        val part=File(ctx.updateDir,"pending.part")
        val ready=File(ctx.updateDir,"ready.apk")
        fun readyStatus(){
            prefs.edit().putString("readyDigest",r.digest).putString("status","READY")
                .remove("partial").remove("tag").remove("progress").apply()
        }
        if(ready.matchesRelease(r)){ readyStatus(); return }
        prefs.edit().remove("readyDigest").apply()
        ready.delete()
        repeat(2){
            currentCoroutineContext().ensureActive()
            val tag=prefs.getString("tag","").orEmpty()
            if(prefs.getString("partial","")!=r.digest || !tag.matches(Regex("\"[^\"]+\"")) ||
                part.length()>=r.size) part.delete()
            val offset=part.length()
            if(ctx.updateDir.usableSpace<r.size-offset+16777216L){ status("SPACE"); return }
            val c=asset(r.url,offset,tag)
            try {
                c.checkLimit()
                val next=c.getHeaderField("ETag")
                val append=when(c.responseCode){
                    200 -> false
                    206 -> validRange(offset,r.size,tag,next,c.getHeaderField("Content-Range"))
                    416 -> false
                    else -> throw IOException()
                }
                if(!append && c.responseCode!=200){
                    check(!part.exists() || part.delete())
                    return@repeat
                }
                var count=if(append) offset else 0L
                part.outputStreamForResume(append).use { out ->
                    check(prefs.edit().putString("tag",next).putString("partial",r.digest).commit())
                    c.inputStream.use { input ->
                        val buf=ByteArray(65536)
                        var last=-1
                        while(true){
                            currentCoroutineContext().ensureActive()
                            val n=input.read(buf)
                            if(n<0) break
                            count+=n
                            require(count<=r.size)
                            out.write(buf,0,n)
                            val pc=(count*100/r.size).toInt()
                            if(pc!=last){
                                prefs.edit().putInt("progress",pc).putString("status","DOWNLOADING").apply()
                                last=pc
                            }
                        }
                    }
                    out.fd.sync()
                }
                if(count!=r.size) throw EOFException()
                require(part.matchesRelease(r) && ctx.pending()==r)
                currentCoroutineContext().ensureActive()
                Files.move(part.toPath(),ready.toPath(),StandardCopyOption.ATOMIC_MOVE)
                readyStatus()
                return
            } finally { c.disconnect() }
        }
        error("Invalid range")
    }
    private fun File.outputStreamForResume(append:Boolean)=FileOutputStream(this,append)
}

internal fun Context.maybeAutoCheckUpdates(nowMs: Long = System.currentTimeMillis()) {
    if (!configured) return
    val intervalMs = 6L * 60L * 60L * 1000L
    val last = updates.getLong("last_auto_check_ms", 0L)
    if (nowMs - last < intervalMs) return
    updates.edit().putLong("last_auto_check_ms", nowMs).apply()
    queueUpdate("check")
}

internal fun Context.queueUpdate(action:String){
    val wm=WorkManager.getInstance(this)
    val network=if(updates.getBoolean("metered",false)) NetworkType.CONNECTED else NetworkType.UNMETERED
    val constraints=Constraints.Builder().setRequiredNetworkType(network).build()
    if(action=="periodic"){
        if(updates.getBoolean("periodic",false))
            wm.enqueueUniquePeriodicWork("release-check",ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<UpdateWorker>(24,TimeUnit.HOURS).setConstraints(constraints).build())
        else wm.cancelUniqueWork("release-check")
        return
    }
    if(action=="pause"){
        wm.cancelUniqueWork("release-action")
        updates.edit().putString("status","PAUSED").apply()
        return
    }
    val checking=action=="check"
    if(checking && updates.getString("status","") in setOf("WAITING","DOWNLOADING","CHECKING")) return
    updates.edit().putString("status",when(action){
        "check" -> "CHECKING"
        "clear" -> "CLEARING"
        else -> "WAITING"
    }).apply()
    wm.enqueueUniqueWork("release-action",ExistingWorkPolicy.REPLACE,
        OneTimeWorkRequestBuilder<UpdateWorker>().setInputData(workDataOf("action" to action))
            .apply { if(action=="download") setConstraints(constraints) }.build())
}
