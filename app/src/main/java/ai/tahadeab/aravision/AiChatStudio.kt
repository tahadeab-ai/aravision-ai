package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.core.database.ChatDao
import ai.tahadeab.aravision.core.database.ChatMessageEntity
import ai.tahadeab.aravision.core.database.DocumentEntity
import ai.tahadeab.aravision.core.database.LibraryDao
import ai.tahadeab.aravision.core.database.searchMatchingPageIds
import ai.tahadeab.aravision.core.inference.AraDegDocRuntime
import ai.tahadeab.aravision.core.inference.LibraryRagEngine
import ai.tahadeab.aravision.core.inference.OfflineText
import ai.tahadeab.aravision.core.opencv.NcnnYoloSegDetector
import ai.tahadeab.aravision.core.opencv.TextModels
import ai.tahadeab.aravision.core.opencv.VlmFiles
import ai.tahadeab.aravision.feature.scanner.decode
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.UUID

private enum class ChatScope { ALL_LIBRARY, SELECTED_DOC, ATTACHED_IMAGE }

private data class ChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val citations: List<LibraryRagEngine.Citation> = emptyList(),
    val usedVlm: Boolean = false,
    val needsVlmDownload: Boolean = false,
)

internal fun encodeCitations(citations: List<LibraryRagEngine.Citation>): String =
    org.json.JSONArray().apply {
        for (c in citations) put(org.json.JSONObject()
            .put("documentId", c.documentId).put("documentTitle", c.documentTitle)
            .put("pageNumber", c.pageNumber).put("snippet", c.snippet).put("score", c.score))
    }.toString()

internal fun decodeCitations(json: String): List<LibraryRagEngine.Citation> {
    val array = try { org.json.JSONArray(json) } catch (_: org.json.JSONException) { return emptyList() }
    return (0 until array.length()).mapNotNull { index ->
        val obj = array.optJSONObject(index) ?: return@mapNotNull null
        val id = obj.opt("documentId") as? String ?: return@mapNotNull null
        val page = obj.opt("pageNumber") as? Int ?: return@mapNotNull null
        if (id.isBlank() || page < 1) return@mapNotNull null
        LibraryRagEngine.Citation(id, obj.optString("documentTitle", ""), page,
            obj.optString("snippet", ""), obj.optInt("score", 0))
    }
}

private fun ChatMessageEntity.toUi(): ChatMessage = ChatMessage(
    id = id,
    isUser = role == "user",
    text = content,
    citations = decodeCitations(citationsJson),
    usedVlm = engine == "vlm",
)

private fun exportChatMarkdown(scopeKey: String, messages: List<ChatMessage>): String = buildString {
    appendLine("# AraVision AI Chat ($scopeKey)")
    appendLine()
    for (msg in messages) {
        appendLine(if (msg.isUser) "## User" else "## Assistant${if (msg.usedVlm) " (AraDegDoc VLM 2B)" else " (Local RAG)"}")
        appendLine(msg.text)
        if (msg.citations.isNotEmpty()) {
            appendLine()
            appendLine("**Sources:** " + msg.citations.joinToString(", ") { it.label })
        }
        appendLine()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiChatStudio(
    dao: LibraryDao,
    chatDao: ChatDao? = null,
    initialDocId: String? = null,
    openDocument: (String) -> Unit,
    close: () -> Unit,
) {
    val citationRoute = LocalCitationRoute.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var chatScope by remember(initialDocId) {
        mutableStateOf(if (initialDocId != null) ChatScope.SELECTED_DOC else ChatScope.ALL_LIBRARY)
    }
    var savedDocs by remember { mutableStateOf<List<DocumentEntity>>(emptyList()) }
    var selectedDocId by remember(initialDocId) { mutableStateOf(initialDocId) }
    var attachedImageUri by remember { mutableStateOf<Uri?>(null) }

    val scopeKey = remember(chatScope, selectedDocId) {
        when (chatScope) {
            ChatScope.SELECTED_DOC -> selectedDocId?.let { "doc:$it" } ?: "unselected"
            ChatScope.ALL_LIBRARY -> "library"
            ChatScope.ATTACHED_IMAGE -> "image"
        }
    }

    var input by remember { mutableStateOf("") }
    // Never reuse a previous thread while Room is loading the newly selected scope.
    val imageKey = attachedImageUri.takeIf { chatScope == ChatScope.ATTACHED_IMAGE }
    val messages = remember(scopeKey, imageKey) { mutableStateListOf<ChatMessage>() }
    var historyReady by remember(scopeKey, imageKey) { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var statusRes by remember { mutableIntStateOf(0) }

    val vlmRuntime = remember(ctx) {
        AraDegDocRuntime(
            nativeLibDir = File(ctx.applicationInfo.nativeLibraryDir),
            modelsDir = VlmFiles.modelsDir(ctx.filesDir),
            cacheDir = ctx.cacheDir,
            releaseDetector = { NcnnYoloSegDetector.releaseActive() },
        )
    }

    LaunchedEffect(dao, chatScope) {
        if (chatScope == ChatScope.SELECTED_DOC) {
            val excluded = ctx.excludedFromChat()
            savedDocs = dao.recent().first().filterNot { it.trashed || it.archived || it.id in excluded }
            if (savedDocs.none { it.id == selectedDocId }) selectedDocId = savedDocs.firstOrNull()?.id
        }
    }

    LaunchedEffect(chatDao, scopeKey, imageKey) {
        if (scopeKey == "unselected") return@LaunchedEffect
        if (chatDao != null && chatScope != ChatScope.ATTACHED_IMAGE) {
            val saved = try {
                withContext(Dispatchers.IO) {
                    val hidden = ctx.excludedFromChat()
                    val rows = chatDao.messagesForScope(scopeKey).first()
                    val sources = rows.map { it.toUi() }
                    val ids = sources.flatMap { msg -> msg.citations.map { it.documentId } }.toMutableSet()
                    if (scopeKey.startsWith("doc:")) ids.add(scopeKey.removePrefix("doc:"))
                    val allowed = ids.chunked(400).flatMap { dao.activeDocuments(it) }
                        .map { it.id }.toSet() - hidden
                    // Follow-up answers can depend on earlier turns, so hide the entire chain.
                    if (allowed.containsAll(ids)) sources else emptyList()
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                statusRes = R.string.cv_fail
                return@LaunchedEffect
            }
            messages.addAll(saved)
        }
        historyReady = true
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    val imagePicker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) {
            attachedImageUri = uri
            chatScope = ChatScope.ATTACHED_IMAGE
        }
    }

    fun persist(msg: ChatMessage, key: String) {
        if (chatDao == null || key == "image" || key == "unselected") return
        scope.launch(Dispatchers.IO) {
            runCatching {
                chatDao.insert(
                    ChatMessageEntity(
                        id = msg.id,
                        scopeKey = key,
                        role = if (msg.isUser) "user" else "assistant",
                        content = msg.text,
                        engine = if (msg.usedVlm) "vlm" else "rag",
                        citationsJson = encodeCitations(msg.citations),
                        createdAt = System.currentTimeMillis(),
                    )
                )
            }
        }
    }

    fun send(questionText: String, retry: Boolean = false) {
        val q = questionText.trim()
        if (q.isEmpty() || activeJob != null || !historyReady) return
        val requestScope = chatScope
        val requestDocument = selectedDocId
        val requestImage = attachedImageUri
        input = ""
        statusRes = 0
        val currentScopeKey = scopeKey
        val retryLast = retry && messages.lastOrNull()?.let { it.isUser && it.text == q } == true
        val history = (if (retryLast) messages.dropLast(1) else messages).takeLast(6).map {
            LibraryRagEngine.ChatTurn(role = if (it.isUser) "user" else "assistant", content = it.text)
        }
        val userMsg = ChatMessage(id = UUID.randomUUID().toString(), isUser = true, text = q)
        if (!retryLast) {
            messages.add(userMsg)
            persist(userMsg, currentScopeKey)
        }

        activeJob = scope.launch {
            try {
                val reply: ChatMessage = withContext(Dispatchers.IO) {
                    val vlmReady = vlmRuntime.canRunVlm()
                    when (requestScope) {
                        ChatScope.ATTACHED_IMAGE -> {
                            val uri = requestImage ?: error("No image attached")
                            val bytes = ctx.importModelImage(uri)
                            if (vlmReady) {
                                val ans = printedTotal(q, ctx.getString(R.string.total_review)) { kotlinx.coroutines.runInterruptible { vlmRuntime.ocr(bytes) } }
                                    ?: kotlinx.coroutines.runInterruptible { vlmRuntime.askDocument(bytes, q) }
                                ChatMessage(id = UUID.randomUUID().toString(), isUser = false, text = ans, usedVlm = true)
                            } else {
                                val tmp = File.createTempFile("chat-img-", ".jpg", ctx.cacheDir)
                                try {
                                    tmp.writeBytes(bytes)
                                    val ocrRoot = File(ctx.noBackupFilesDir, "ocr")
                                    TextModels.prepare(ocrRoot, currentCoroutineContext().job)
                                    val bmp = decode(tmp, 2000)
                                    val text = try { OfflineText.read(ocrRoot, bmp) } finally { bmp.recycle() }
                                    val chunk = LibraryRagEngine.PageChunk("img", ctx.getString(R.string.chat_scope_image), 0, text)
                                    val rag = LibraryRagEngine.askConversational(q, listOf(chunk), history, topK = 3, vlmReady = false)
                                    ChatMessage(
                                        id = UUID.randomUUID().toString(),
                                        isUser = false,
                                        text = printedTotal(q, ctx.getString(R.string.total_review)) { text }
                                            ?: rag.answer.ifBlank { ctx.getString(R.string.rag_no_matches) },
                                        usedVlm = false,
                                        needsVlmDownload = true,
                                    )
                                } finally {
                                    tmp.delete()
                                }
                            }
                        }
                        ChatScope.SELECTED_DOC -> {
                            val docId = requireNotNull(requestDocument)
                            val (pages, chunks) = dao.libraryEvidence(ctx, q, docId)
                            val rag = LibraryRagEngine.askConversational(
                                question = q,
                                chunks = chunks,
                                history = history,
                                topK = 5,
                                vlmReady = vlmReady,
                                vlmRunner = if (vlmReady) {
                                    { prompt, topCitation ->
                                        val target = pages.firstOrNull { it.documentId == topCitation.documentId && it.position == topCitation.pageNumber - 1 }
                                        val bytes = ctx.citedImage(target)
                                        if (bytes.isNotEmpty()) vlmRuntime.runPrompt(bytes, prompt, maxTokens = 384) else ""
                                    }
                                } else null,
                            )
                            ChatMessage(
                                id = UUID.randomUUID().toString(),
                                isUser = false,
                                text = rag.answer.ifBlank { ctx.getString(R.string.rag_no_matches) },
                                citations = rag.citations,
                                usedVlm = rag.usedVlm,
                                needsVlmDownload = rag.needsVlmDownload,
                            )
                        }
                        ChatScope.ALL_LIBRARY -> {
                            val (candidates, chunks) = dao.libraryEvidence(ctx, q)
                            val rag = LibraryRagEngine.askConversational(
                                question = q,
                                chunks = chunks,
                                history = history,
                                topK = 5,
                                vlmReady = vlmReady,
                                vlmRunner = if (vlmReady) {
                                    { prompt, topCitation ->
                                        val target = candidates.firstOrNull {
                                            it.documentId == topCitation.documentId && it.position == topCitation.pageNumber - 1
                                        }
                                        val bytes = ctx.citedImage(target)
                                        if (bytes.isNotEmpty()) vlmRuntime.runPrompt(bytes, prompt, maxTokens = 384) else ""
                                    }
                                } else null,
                            )
                            ChatMessage(
                                id = UUID.randomUUID().toString(),
                                isUser = false,
                                text = rag.answer.ifBlank { ctx.getString(R.string.rag_no_matches) },
                                citations = rag.citations,
                                usedVlm = rag.usedVlm,
                                needsVlmDownload = rag.needsVlmDownload,
                            )
                        }
                    }
                }
                if (requestScope != chatScope || requestDocument != selectedDocId ||
                    (requestScope == ChatScope.ATTACHED_IMAGE && requestImage != attachedImageUri)) return@launch
                messages.add(reply)
                persist(reply, currentScopeKey)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                statusRes = R.string.cv_fail
            } finally {
                activeJob = null
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.chat_clear_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    activeJob?.cancel()
                    messages.clear()
                    val keyToClear = scopeKey
                    if (chatDao != null && chatScope != ChatScope.ATTACHED_IMAGE) {
                        scope.launch(Dispatchers.IO) { runCatching { chatDao.clearScope(keyToClear) } }
                    }
                }) { Text(stringResource(R.string.chat_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.close)) }
            },
        )
    }

    Dialog(
        onDismissRequest = { activeJob?.cancel(); close() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassWorkspace {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
                val expanded = maxWidth >= 600.dp
                val containerModifier = if (expanded) {
                    Modifier.widthIn(max = 880.dp).fillMaxWidth().fillMaxHeight(0.92f).padding(16.dp)
                } else {
                    Modifier.fillMaxSize().padding(12.dp)
                }
                Column(
                    containerModifier,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Header
                    AraGlassSurface(Modifier.fillMaxWidth(), raised = false) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.chat_studio_title), style = MaterialTheme.typography.titleLarge)
                                Text(stringResource(R.string.rag_subtitle), style = MaterialTheme.typography.bodySmall)
                            }
                            if (messages.isNotEmpty()) {
                                IconButton(onClick = {
                                    val md = exportChatMarkdown(scopeKey, messages)
                                    ContextCompat.getSystemService(ctx, ClipboardManager::class.java)
                                        ?.setPrimaryClip(ClipData.newPlainText("AraVision Chat", md))
                                    statusRes = R.string.chat_exported_md
                                }) {
                                    Icon(Icons.Default.Share, stringResource(R.string.chat_export_md))
                                }
                                IconButton(onClick = { confirmClear = true }) {
                                    Icon(Icons.Default.Delete, stringResource(R.string.chat_clear))
                                }
                            }
                            TextButton(onClick = { activeJob?.cancel(); close() }) {
                                Text(stringResource(R.string.close))
                            }
                        }
                    }

                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(chatScope == ChatScope.ALL_LIBRARY, { chatScope = ChatScope.ALL_LIBRARY }, { Text(stringResource(R.string.chat_scope_library)) }, enabled = activeJob == null)
                        FilterChip(chatScope == ChatScope.SELECTED_DOC, { chatScope = ChatScope.SELECTED_DOC }, { Text(stringResource(R.string.chat_scope_doc)) }, enabled = activeJob == null)
                        FilterChip(chatScope == ChatScope.ATTACHED_IMAGE, {
                            if (attachedImageUri == null) runCatching { imagePicker.launch(arrayOf("image/*")) }
                            else chatScope = ChatScope.ATTACHED_IMAGE
                        }, { Text(stringResource(R.string.chat_scope_image)) }, enabled = activeJob == null)
                    }

                    if (chatScope == ChatScope.SELECTED_DOC && savedDocs.isNotEmpty()) {
                        DocumentChoice(savedDocs,selectedDocId,activeJob == null) { selectedDocId = it.id }
                    }

                    val quickPrompts = listOf(R.string.chat_prompt_summarize, R.string.chat_prompt_dates,
                        R.string.chat_prompt_explain, R.string.chat_prompt_translate)
                    var suggestions by remember { mutableStateOf(false) }
                    if (messages.isNotEmpty()) {
                        Box {
                            TextButton(onClick = { suggestions = true }, enabled = activeJob == null) {
                                Text(stringResource(R.string.chat_suggestions))
                            }
                            DropdownMenu(expanded = suggestions, onDismissRequest = { suggestions = false }) {
                                quickPrompts.forEach { res ->
                                    val label = stringResource(res)
                                    DropdownMenuItem(text = { Text(label) }, onClick = {
                                        suggestions = false
                                        send(label)
                                    })
                                }
                            }
                        }
                    }

                    // Chat Thread
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (messages.isEmpty()) item {
                            Column {
                                Text(stringResource(R.string.chat_suggestions), style = MaterialTheme.typography.titleSmall)
                                quickPrompts.forEach { res ->
                                    val label = stringResource(res)
                                    AssistChip(onClick = { send(label) }, label = { Text(label) }, enabled = activeJob == null)
                                }
                            }
                        }
                        items(messages, key = { it.id }) { msg ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (msg.isUser) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                    modifier = Modifier.widthIn(max = if (expanded) 560.dp else 320.dp),
                                ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (!msg.isUser) {
                                            Text(
                                                stringResource(if (msg.usedVlm) R.string.chat_badge_vlm else R.string.chat_badge_rag),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        SelectionContainer {
                                            Text(msg.text, style = MaterialTheme.typography.bodyMedium)
                                        }
                                        if (!msg.isUser) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                TextButton(
                                                    onClick = {
                                                        ContextCompat.getSystemService(ctx, ClipboardManager::class.java)
                                                            ?.setPrimaryClip(ClipData.newPlainText("AraVision AI", msg.text))
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                                ) { Text(stringResource(R.string.ocr_copy), style = MaterialTheme.typography.labelSmall) }
                                                TextButton(onClick = {
                                                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND)
                                                        .setType("text/plain")
                                                        .putExtra(android.content.Intent.EXTRA_TEXT, msg.text)
                                                    runCatching {
                                                        ctx.startActivity(android.content.Intent.createChooser(intent, ctx.getString(R.string.share)))
                                                    }.onFailure { statusRes = R.string.share_problem }
                                                }) { Text(stringResource(R.string.share), style = MaterialTheme.typography.labelSmall) }
                                            }
                                        }
                                        if (msg.citations.isNotEmpty()) {
                                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                msg.citations.forEach { citation ->
                                                    AssistChip(
                                                        onClick = {
                                    close()
                                    if (citationRoute == null) openDocument(citation.documentId)
                                    else citationRoute.open(citation.documentId, citation.pageNumber)
                                },
                                                        label = { Text(citation.label, maxLines = 1) },
                                                    )
                                                }
                                            }
                                        }
                                        if (msg.needsVlmDownload) {
                                            OutlinedButton(
                                                enabled = !downloading,
                                                onClick = {
                                                    downloading = true
                                                    scope.launch {
                                                        try {
                                                            withContext(Dispatchers.IO) {
                                                                VlmFiles.install(ctx.filesDir, requireNotNull(coroutineContext[Job])) {}
                                                            }
                                                            statusRes = R.string.model_ready
                                                        } catch (_: Exception) {
                                                            statusRes = R.string.model_network
                                                        } finally {
                                                            downloading = false
                                                        }
                                                    }
                                                },
                                            ) { Text(stringResource(R.string.rag_download_vlm)) }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (activeJob != null || downloading) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            LinearProgressIndicator(Modifier.weight(1f))
                            if (activeJob != null) {
                                TextButton(onClick = { activeJob?.cancel() }) {
                                    Text(stringResource(R.string.chat_stop))
                                }
                            }
                        }
                    }
                    if (statusRes != 0) Text(stringResource(statusRes), style = MaterialTheme.typography.bodySmall)

                    val unanswered = messages.lastOrNull()?.takeIf { it.isUser }
                    if (activeJob == null && historyReady && unanswered != null) {
                        TextButton(onClick = { send(unanswered.text, retry = true) }) {
                            Text(stringResource(R.string.home_retry))
                        }
                    }

                    // Composer
                    AraGlassSurface(Modifier.fillMaxWidth(), raised = false) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconButton(enabled = activeJob == null, onClick = { runCatching { imagePicker.launch(arrayOf("image/*")) } }) {
                                Icon(Icons.Default.Add, stringResource(R.string.chat_attach_image))
                            }
                            OutlinedTextField(
                                value = input,
                                onValueChange = { input = it },
                                placeholder = { Text(stringResource(R.string.rag_hint)) },
                                modifier = Modifier.weight(1f),
                                maxLines = 3,
                                enabled = activeJob == null,
                            )
                            IconButton(
                                enabled = historyReady && activeJob == null && input.isNotBlank(),
                                onClick = { send(input) },
                            ) {
                                Icon(Icons.Default.Send, stringResource(R.string.rag_ask_button))
                            }
                        }
                    }
                }
            }
        }
    }
}
