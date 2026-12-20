package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.core.database.LibraryDao
import ai.tahadeab.aravision.feature.scanner.PDF_TYPE
import android.content.*
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.IntentCompat
import kotlinx.coroutines.*

internal data class Incoming(val items: List<Uri>, val type: String?)

internal fun externalInput(context: Context, intent: Intent): Incoming? {
    if (intent.action !in setOf(Intent.ACTION_VIEW,Intent.ACTION_SEND,Intent.ACTION_SEND_MULTIPLE)) return null
    return runCatching {
        val items = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent,Intent.EXTRA_STREAM,Uri::class.java))
            else -> IntentCompat.getParcelableArrayListExtra(intent,Intent.EXTRA_STREAM,Uri::class.java).orEmpty()
        }.ifEmpty {
            val clip = requireNotNull(intent.clipData)
            require(clip.itemCount in 1..20)
            List(clip.itemCount) { requireNotNull(clip.getItemAt(it).uri) }
        }
        require(items.size in 1..20)
        items.forEach {
            require(it.scheme == "content" && !it.authority.isNullOrBlank())
            require(it.authority?.substringAfterLast('@') != context.packageName+".files")
            require(context.checkUriPermission(it,android.os.Process.myPid(),android.os.Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        }
        Incoming(items.distinct(),intent.type)
    }.getOrElse { Incoming(emptyList(),null) }
}

@Composable
internal fun rememberImport(dao: LibraryDao, incoming: Incoming?, complete: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var request by remember { mutableStateOf(incoming) }
    var failed by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    fun start(input: Incoming) {
        if (job != null || input.items.isEmpty()) return
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) { importBatch(ctx,dao,input.items,input.type) }
                complete()
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { failed = true }
            catch (_: OutOfMemoryError) { failed = true }
            finally { job = null }
        }
    }
    val picker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { items ->
        start(Incoming(items,null))
    }
    val pending = request
    when {
        failed || pending?.items?.isEmpty() == true -> AlertDialog(
            onDismissRequest = { failed = false; request = null },
            text = { Text(stringResource(R.string.import_failed)) },
            confirmButton = { TextButton({ failed = false; request = null }) { Text(stringResource(R.string.close)) } })
        pending != null -> AlertDialog(onDismissRequest = { request = null },
            text = { Text(stringResource(R.string.confirm_import,pending.items.size)) },
            confirmButton = { TextButton({ request = null; start(pending) }) { Text(stringResource(R.string.import_files)) } },
            dismissButton = { TextButton({ request = null }) { Text(stringResource(R.string.close)) } })
        job != null -> AlertDialog(onDismissRequest = { job?.cancel() },
            text = { LinearProgressIndicator() },
            confirmButton = { TextButton({ job?.cancel() }) { Text(stringResource(R.string.pdf_cancel)) } })
    }
    return {
        try { picker.launch(arrayOf("image/*",PDF_TYPE)) }
        catch (_: Exception) { failed = true }
    }
}
