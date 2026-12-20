package ai.tahadeab.aravision

import android.content.*
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File
import java.util.zip.ZipFile

@Suppress("DEPRECATION")
private fun checkApk(ctx:Context,r:SignedRelease):Uri {
    val f=File(ctx.updateDir,"ready.apk")
    require(f.matchesRelease(r) && ctx.pending()==r)
    val pm=ctx.packageManager
    val flags=if(Build.VERSION.SDK_INT>=28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val apk=requireNotNull(pm.getPackageArchiveInfo(f.path,flags))
    val current=pm.getPackageInfo(ctx.packageName,flags)
    fun signer(info:android.content.pm.PackageInfo):String {
        val sigs=if(Build.VERSION.SDK_INT>=28) info.signingInfo?.apkContentsSigners else info.signatures
        return requireNotNull(sigs).single().toByteArray().sha()
    }
    if(signer(apk)!=r.signer || signer(current)!=r.signer) throw SecurityException()
    if(Build.VERSION.SDK_INT>=28) require(apk.longVersionCode==r.version.toLong() &&
        apk.longVersionCode>current.longVersionCode)
    require(apk.packageName==ctx.packageName && apk.versionName==r.name && apk.versionCode==r.version &&
        apk.versionCode>current.versionCode && r.sdk==apk.applicationInfo?.minSdkVersion && r.sdk<=Build.VERSION.SDK_INT)
    require("arm64-v8a" in Build.SUPPORTED_ABIS)
    ZipFile(f).use { z ->
        require(z.entries().asSequence().filter { it.name.startsWith("lib/") && it.name.endsWith(".so") }
            .map { it.name.split('/')[1] }.toSet()==setOf("arm64-v8a"))
    }
    return FileProvider.getUriForFile(ctx,ctx.packageName+".files",f)
}

@Suppress("DEPRECATION")
internal fun installerIntent(uri:Uri):Intent {
    require(uri.scheme=="content")
    return Intent(Intent.ACTION_INSTALL_PACKAGE,uri)
        .putExtra(Intent.EXTRA_RETURN_RESULT,true)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

internal fun installResult(code:Int)=when(code){
    Activity.RESULT_OK -> "INSTALLED"
    Activity.RESULT_CANCELED -> "INSTALL_CANCELLED"
    else -> "INSTALL_FAILED"
}

@Composable
internal fun DirectUpdates(){
    val ctx=LocalContext.current
    val prefs=ctx.updates
    val scope=rememberCoroutineScope()
    val installer=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){ result ->
        prefs.edit().putString("status",installResult(result.resultCode)).apply()
        ctx.reconcileInstall()
    }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs){
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,_ -> revision++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        ctx.reconcileInstall()
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val state=remember(revision){prefs.getString("status","")}
    val r=remember(prefs.getString("raw",null),prefs.getString("sig",null),prefs.getBoolean("beta",false)){runCatching { ctx.pending() }.getOrNull()}
    if(!configured) Text(stringResource(R.string.offline_updates))
    else {
        val busy=state in setOf("WAITING","DOWNLOADING","CHECKING","CLEARING","VERIFYING")
        for((key,label) in listOf("periodic" to R.string.daily,"metered" to R.string.metered,"beta" to R.string.beta)){
            Row {
                Checkbox(prefs.getBoolean(key,false),{
                    prefs.edit().putBoolean(key,it).apply()
                    if(key=="beta"){
                        prefs.edit().remove("raw").remove("sig").remove("version").apply()
                        ctx.queueUpdate("clear")
                    }
                    if(key=="metered" && state in setOf("WAITING","DOWNLOADING")) ctx.queueUpdate("download")
                    ctx.queueUpdate("periodic")
                },enabled=!busy || key=="metered")
                Text(stringResource(label))
            }
        }
        Button(enabled=!busy,onClick={ctx.queueUpdate("check")}){Text(stringResource(R.string.check_now))}
        val msg=when(state){
            "CHECKING","CLEARING","VERIFYING" -> R.string.waiting
            "SPACE" -> R.string.update_space
            "SIGNER" -> R.string.update_signer
            "INSTALL_FAILED" -> R.string.update_failure
            "INSTALL_CANCELLED" -> R.string.update_cancelled
            "INSTALLED" -> R.string.update_success
            "INSTALLING" -> R.string.update_confirm
            "UNAVAILABLE" -> R.string.offline_updates
            "UNAUTHORIZED" -> R.string.unauthorized
            "LIMITED" -> R.string.limited
            "OFFLINE" -> R.string.offline
            "EMPTY" -> R.string.empty_feed
            "CURRENT" -> R.string.current_version
            "INVALID" -> R.string.invalid
            "PAUSED" -> R.string.paused
            "WAITING" -> R.string.waiting
            "PERMISSION" -> R.string.allow_install
            else -> null
        }
        if(msg!=null) Text(stringResource(msg))
        if(r!=null){
            Text(r.name+" · "+android.text.format.Formatter.formatFileSize(ctx,r.size))
            Text(if(androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language=="ar") r.ar else r.en)
            if(state=="DOWNLOADING" || state=="WAITING"){
                val progress=prefs.getInt("progress",0).coerceIn(0,100)
                LinearProgressIndicator(progress={progress/100f})
                Text("$progress%")
                TextButton(onClick={ctx.queueUpdate("pause")}){Text(stringResource(R.string.pause_download))}
            } else if(!busy && prefs.getString("readyDigest",null)==r.digest &&
                File(ctx.updateDir,"ready.apk").length()==r.size){
                Text(stringResource(R.string.update_confirm))
                Button(onClick={
                    scope.launch {
                        try {
                            if(!ctx.packageManager.canRequestPackageInstalls()){
                                prefs.edit().putString("status","PERMISSION").apply()
                                ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+ctx.packageName)))
                            } else {
                                prefs.edit().putString("status","VERIFYING").apply()
                                val uri=withContext(Dispatchers.IO){ checkApk(ctx,r) }
                                check(prefs.edit().putInt("installTarget",r.version).putString("status","INSTALLING").commit())
                                installer.launch(installerIntent(uri))
                            }
                        } catch(e:CancellationException){
                            prefs.edit().putString("status","READY").apply()
                            throw e
                        } catch(e:Exception){
                            val error=when(e){
                                is SecurityException -> "SIGNER"
                                is ActivityNotFoundException -> "INSTALL_FAILED"
                                else -> "INVALID"
                            }
                            if(error=="INVALID"){
                                prefs.edit().remove("readyDigest").apply()
                                File(ctx.updateDir,"ready.apk").delete()
                            }
                            prefs.edit().putString("status",error).apply()
                        }
                    }
                }){Text(stringResource(R.string.install_update))}
            } else if(!busy) Button(onClick={ctx.queueUpdate("download")}){Text(stringResource(R.string.start_download))}
            if(!busy || state=="WAITING" || state=="DOWNLOADING") TextButton(onClick={ctx.queueUpdate("clear")}){Text(stringResource(R.string.cancel_download))}
        }
    }
}
