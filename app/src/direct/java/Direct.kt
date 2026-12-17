package ai.tahadeab.aravision

import android.content.*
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
    require(f.length()==r.size && f.digest()==r.digest && ctx.pending()==r)
    val pm=ctx.packageManager
    val flags=if(Build.VERSION.SDK_INT>=28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val apk=requireNotNull(pm.getPackageArchiveInfo(f.path,flags))
    val current=pm.getPackageInfo(ctx.packageName,flags)
    fun signer(info:android.content.pm.PackageInfo):String {
        val sigs=if(Build.VERSION.SDK_INT>=28) info.signingInfo?.apkContentsSigners else info.signatures
        return requireNotNull(sigs).single().toByteArray().sha()
    }
    require(signer(apk)==r.signer && signer(current)==r.signer)
    require(apk.packageName==ctx.packageName && apk.versionName==r.name && apk.versionCode==r.version &&
        apk.versionCode>current.versionCode && r.sdk==apk.applicationInfo?.minSdkVersion && r.sdk<=Build.VERSION.SDK_INT)
    require("arm64-v8a" in Build.SUPPORTED_ABIS)
    ZipFile(f).use { z ->
        require(z.entries().asSequence().filter { it.name.startsWith("lib/") && it.name.endsWith(".so") }
            .map { it.name.split('/')[1] }.toSet()==setOf("arm64-v8a"))
    }
    return FileProvider.getUriForFile(ctx,ctx.packageName+".files",f)
}

@Composable
internal fun DirectUpdates(){
    val ctx=LocalContext.current
    val prefs=ctx.updates
    val scope=rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs){
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,_ -> revision++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val state=remember(revision){prefs.getString("status","")}
    val r=remember(prefs.getString("raw",null),prefs.getBoolean("beta",false)){runCatching { ctx.pending() }.getOrNull()}
    if(!configured) Text(stringResource(R.string.offline_updates))
    else {
        for((key,label) in listOf("periodic" to R.string.daily,"metered" to R.string.metered,"beta" to R.string.beta)){
            Row {
                Checkbox(prefs.getBoolean(key,false),{
                    prefs.edit().putBoolean(key,it).apply()
                    if(key=="beta") ctx.queueUpdate("clear")
                    ctx.queueUpdate("periodic")
                })
                Text(stringResource(label))
            }
        }
        Button(onClick={ctx.queueUpdate("check")}){Text(stringResource(R.string.check_now))}
        val msg=when(state){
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
                Text("${prefs.getInt("progress",0)}%")
                TextButton(onClick={ctx.queueUpdate("pause")}){Text(stringResource(R.string.pause_download))}
            } else if(File(ctx.updateDir,"ready.apk").length()==r.size){
                Button(onClick={
                    scope.launch {
                        try {
                            if(!ctx.packageManager.canRequestPackageInstalls()){
                                prefs.edit().putString("status","PERMISSION").apply()
                                ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+ctx.packageName)))
                            } else {
                                val uri=withContext(Dispatchers.IO){ checkApk(ctx,r) }
                                ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                            }
                        } catch(_:Exception){ prefs.edit().putString("status","INVALID").apply() }
                    }
                }){Text(stringResource(R.string.install_update))}
            } else Button(onClick={ctx.queueUpdate("download")}){Text(stringResource(R.string.start_download))}
            TextButton(onClick={ctx.queueUpdate("clear")}){Text(stringResource(R.string.cancel_download))}
        }
    }
}
