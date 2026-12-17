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
internal val configured get()=BuildConfig.binaryRepo.isNotBlank() && BuildConfig.metadataPin.isNotBlank()
internal fun Context.pending():SignedRelease {
    val p=updates
    val version=p.getInt("version",0)
    val base="https://github.com/${BuildConfig.binaryRepo}/releases/download/android-$version/"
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

private val updateMutex=Mutex()
class UpdateWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    private val ctx=applicationContext
    private val prefs=ctx.updates
    private fun status(value:String){ prefs.edit().putString("status",value).apply() }
    override suspend fun doWork():Result=withContext(Dispatchers.IO){
        updateMutex.withLock {
            try {
                if(!configured) return@withLock Result.failure()
                when(inputData.getString("action")){
                    "download" -> download(ctx.pending())
                    "clear" -> {
                        ctx.updateDir.listFiles()?.forEach { check(it.delete()) }
                        prefs.edit().remove("tag").remove("partial").remove("progress").apply()
                        status("CANCELLED")
                    }
                    else -> refresh()
                }
                Result.success()
            } catch(e:CancellationException){ throw e }
            catch(e:IOException){
                status("OFFLINE")
                if(runAttemptCount<3) Result.retry() else Result.failure()
            } catch(e:Exception){ status("INVALID"); Result.failure() }
        }
    }
    private fun refresh(){
        val beta=prefs.getBoolean("beta",false)
        val c=GithubFeed(BuildConfig.binaryRepo).check(ctx.installedCode,beta)
        if(c.state==FeedState.FOUND){
            val raw=metadata(c.base+"manifest.json")
            val sig=metadata(c.base+"manifest.sig")
            verifyRelease(raw,sig,BuildConfig.metadataPin,c,ctx.packageName,ctx.installedCode,beta)
            check(prefs.edit().putString("raw",raw).putString("sig",sig).putInt("version",c.version).commit())
        } else if(c.state==FeedState.CURRENT || c.state==FeedState.EMPTY) prefs.edit().remove("raw").apply()
        status(c.state.name)
    }
    private suspend fun download(r:SignedRelease){
        val part=File(ctx.updateDir,"pending.part")
        val ready=File(ctx.updateDir,"ready.apk")
        if(ready.length()==r.size && ready.digest()==r.digest){ status("READY"); return }
        ready.delete()
        repeat(2){
            currentCoroutineContext().ensureActive()
            val tag=prefs.getString("tag","").orEmpty()
            if(prefs.getString("partial","")!=r.digest || !tag.matches(Regex("\"[^\"]+\"")) ||
                part.length()>=r.size) part.delete()
            val offset=part.length()
            check(ctx.updateDir.usableSpace>r.size-offset+16777216)
            val c=asset(r.url,offset,tag)
            try {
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
                require(part.length()==r.size && part.digest()==r.digest && ctx.pending()==r)
                currentCoroutineContext().ensureActive()
                Files.move(part.toPath(),ready.toPath(),StandardCopyOption.ATOMIC_MOVE)
                status("READY")
                return
            } finally { c.disconnect() }
        }
        error("Invalid range")
    }
    private fun File.outputStreamForResume(append:Boolean)=FileOutputStream(this,append)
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
    updates.edit().putString("status","WAITING").apply()
    wm.enqueueUniqueWork("release-action",ExistingWorkPolicy.REPLACE,
        OneTimeWorkRequestBuilder<UpdateWorker>().setInputData(workDataOf("action" to action))
            .apply { if(action!="clear") setConstraints(constraints) }.build())
}
