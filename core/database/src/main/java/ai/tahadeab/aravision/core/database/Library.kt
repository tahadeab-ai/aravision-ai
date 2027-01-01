package ai.tahadeab.aravision.core.database

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.flow.Flow

data class SemanticPage(val id: String, val documentId: String, val body: String)

@Entity(tableName = "documents", indices = [Index("updatedAt"), Index("title"), Index(value = ["trashed", "archived", "updatedAt"])])
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val updatedAt: Long,
    val expiryEpochMs: Long? = null,
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
    @ColumnInfo(defaultValue = "0") val trashed: Boolean = false,
)

@Entity(
    tableName = "pages",
    foreignKeys = [ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"],
        childColumns = ["documentId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["documentId", "position"], unique = true)]
)
data class PageEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val position: Int,
    val originalPath: String,
    val processedPath: String? = null,
    val ocrText: String? = null,
    val ocrConfidence: Float? = null,
    val aiStructuredJson: String? = null,
    val visualCaption: String? = null,
    @ColumnInfo(defaultValue = "'PENDING'") val embeddingStatus: String = "PENDING",
    val processedByModel: String? = null
) {
    init {
        require(originalPath.isNotBlank() && originalPath != processedPath)
        require(embeddingStatus in setOf("PENDING", "INDEXED", "FAILED"))
        require(ocrConfidence == null || ocrConfidence in 0f..1f)
    }
}

data class DocumentPreview(val documentId: String, val pageCount: Int, val coverPath: String?)
data class LibraryPagePath(
    val documentId: String, val position: Int, val originalPath: String, val processedPath: String?
)

private const val PREVIEW_SQL = """
        SELECT p.documentId, COUNT(*) AS pageCount,
            (SELECT COALESCE(c.processedPath,c.originalPath) FROM pages c
             WHERE c.documentId=p.documentId ORDER BY c.position LIMIT 1) AS coverPath
        FROM pages p
    """

@Dao
interface LibraryDao {
    @Query(PREVIEW_SQL + " WHERE p.documentId IN (:ids) GROUP BY p.documentId")
    suspend fun previewsFor(ids: List<String>): List<DocumentPreview>

    @Query(PREVIEW_SQL + " GROUP BY p.documentId")
    fun previews(): Flow<List<DocumentPreview>>

    @Query("SELECT COALESCE(processedPath,originalPath) FROM pages WHERE documentId=:id ORDER BY position LIMIT 1")
    suspend fun coverPath(id: String): String?

    @Query("SELECT documentId,position,originalPath,processedPath FROM pages WHERE documentId IN (:ids) ORDER BY documentId,position")
    suspend fun pagePaths(ids: List<String>): List<LibraryPagePath>

    @Query("SELECT originalPath FROM pages UNION SELECT processedPath FROM pages WHERE processedPath IS NOT NULL")
    suspend fun referencedPaths(): List<String>

    @Query("SELECT ocrText FROM pages WHERE documentId=:id AND ocrText IS NOT NULL ORDER BY position")
    suspend fun ocrLines(id: String): List<String>

    @Query("UPDATE documents SET favorite=:enabled WHERE id=:id")
    suspend fun setFavorite(id: String, enabled: Boolean)

    // Trash keeps archive membership. Restoring from trash returns to the previous location.
    @Query("""UPDATE documents SET
        archived=CASE WHEN :destination=2 OR trashed=1 THEN archived ELSE :destination END,
        trashed=CASE WHEN :destination=2 THEN 1 ELSE 0 END
        WHERE id IN (:ids)""")
    suspend fun moveBatch(ids: List<String>, destination: Int)

    @Transaction
    suspend fun moveDocuments(ids: List<String>, destination: Int) {
        require(destination in 0..2)
        ids.chunked(900).forEach { moveBatch(it, destination) }
    }

    @Query("UPDATE documents SET title=:title WHERE id=:id")
    suspend fun rename(id:String,title:String)
    @Query("UPDATE documents SET expiryEpochMs=:expiryEpochMs WHERE id=:id")
    suspend fun updateExpiry(id:String,expiryEpochMs:Long?)
    @Query("SELECT * FROM pages WHERE documentId=:id ORDER BY position LIMIT 1")
    suspend fun cover(id:String):PageEntity?
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun recent(): Flow<List<DocumentEntity>>

    @Transaction
    suspend fun save(document: DocumentEntity, pages: List<PageEntity>) {
        require(pages.isNotEmpty())
        insertDocument(document)
        pages.forEachIndexed { i, page ->
            require(page.documentId == document.id && page.position == i)
            insertPage(page)
        }
    }
    @Transaction
    suspend fun restore(documents: List<DocumentEntity>, pages: List<PageEntity>) {
        documents.forEach { insertDocument(it) }
        pages.forEach { insertPage(it) }
    }
    @Insert suspend fun addFolders(rows: List<Folder>)
    @Insert suspend fun addPlacements(rows: List<Placement>)
    @Insert suspend fun addLabels(rows: List<Label>)

    @Transaction
    suspend fun importLibrary(documents: List<DocumentEntity>, pages: List<PageEntity>,
                              folders: List<Folder>, placements: List<Placement>, labels: List<Label>) {
        restore(documents, pages)
        addFolders(folders)
        addPlacements(placements)
        addLabels(labels)
    }
    @RawQuery(observedEntities=[PageEntity::class])
    fun textMatches(query:RoomRawQuery):Flow<List<String>>
    @RawQuery
    suspend fun searchPageIds(query:RoomRawQuery):List<String>
    @Query("SELECT * FROM pages WHERE id IN (:ids)")
    suspend fun pagesByIds(ids:List<String>):List<PageEntity>
    @Query("SELECT * FROM documents WHERE id IN (:ids) AND trashed=0 AND archived=0")
    suspend fun activeDocuments(ids:List<String>):List<DocumentEntity>
    @Query("""SELECT p.id, p.documentId, substr(p.ocrText,1,4096) AS body
        FROM pages p JOIN documents d ON d.id=p.documentId
        WHERE d.id IN (:ids) AND d.trashed=0 AND d.archived=0 AND length(trim(p.ocrText))>0
        ORDER BY p.position, d.updatedAt DESC, p.id LIMIT 64""")
    suspend fun semanticPages(ids: List<String>): List<SemanticPage>

    @Query("SELECT * FROM pages WHERE ocrText IS NOT NULL AND ocrText != '' ORDER BY documentId, position LIMIT :limit")
    suspend fun ocrPages(limit:Int):List<PageEntity>
    @Query("""UPDATE pages SET ocrText=:text, processedByModel=:engine,
        embeddingStatus='PENDING', aiStructuredJson=NULL, ocrConfidence=NULL
        WHERE id=:pageId AND documentId=:docId AND originalPath=:original
        AND processedPath IS :processed AND ocrText IS :previous
        AND EXISTS (SELECT 1 FROM documents WHERE id=:docId AND archived=0 AND trashed=0)""")
    suspend fun storeText(pageId:String,docId:String,original:String,processed:String?,
                          previous:String?,text:String,engine:String):Int
    @Insert suspend fun insertDocument(document: DocumentEntity)
    @Insert suspend fun insertPage(page: PageEntity)
    @Query("SELECT * FROM pages ORDER BY documentId, position") fun allPages(): Flow<List<PageEntity>>
    @Query("SELECT COUNT(*) FROM documents") fun count(): Flow<Int>
    @Query("SELECT * FROM pages WHERE documentId = :id ORDER BY position")
    suspend fun pages(id: String): List<PageEntity>
}

@Entity(
    tableName = "chat_messages",
    indices = [Index(value = ["scopeKey", "createdAt"])]
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val scopeKey: String,
    val role: String,
    val content: String,
    val engine: String,
    val citationsJson: String,
    val createdAt: Long,
) {
    init {
        require(scopeKey.isNotBlank())
        require(role in setOf("user", "assistant"))
    }
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_messages WHERE scopeKey = :scopeKey ORDER BY createdAt ASC")
    fun messagesForScope(scopeKey: String): Flow<List<ChatMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: ChatMessageEntity)

    @Query("DELETE FROM chat_messages WHERE scopeKey = :scopeKey")
    suspend fun clearScope(scopeKey: String)
}

@Database(
    entities = [
        DocumentEntity::class,
        PageEntity::class,
        Folder::class,
        Placement::class,
        Label::class,
        ChatMessageEntity::class,
    ],
    autoMigrations = [AutoMigration(from = 1, to = 2)],
    version = 6,
    exportSchema = true,
)
abstract class LibraryDb : RoomDatabase() {
    abstract fun organization(): OrganizationDao
    abstract fun library(): LibraryDao
    abstract fun chat(): ChatDao

    companion object {
        val ExpiryMigration = object : Migration(3, 4) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE documents ADD COLUMN expiryEpochMs INTEGER")
            }
        }

        val ChatHistoryMigration = object : Migration(4, 5) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `chat_messages` (" +
                        "`id` TEXT NOT NULL, " +
                        "`scopeKey` TEXT NOT NULL, " +
                        "`role` TEXT NOT NULL, " +
                        "`content` TEXT NOT NULL, " +
                        "`engine` TEXT NOT NULL, " +
                        "`citationsJson` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_chat_messages_scopeKey_createdAt` " +
                        "ON `chat_messages` (`scopeKey`, `createdAt`)"
                )
            }
        }

        // Room runs this inside the schema upgrade transaction. Keep the legacy
        // preferences untouched on both success and rollback. Never re-import at startup.
        fun lifecycleMigration(context: Context) = object : Migration(5, 6) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE documents ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0")
                connection.execSQL("ALTER TABLE documents ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
                connection.execSQL("ALTER TABLE documents ADD COLUMN trashed INTEGER NOT NULL DEFAULT 0")
                connection.execSQL("CREATE INDEX index_documents_trashed_archived_updatedAt ON documents(trashed, archived, updatedAt)")
                val prefs = context.getSharedPreferences("workspace", Context.MODE_PRIVATE)
                for ((key, column) in listOf("stars" to "favorite", "archived" to "archived", "trash" to "trashed")) {
                    connection.prepare("UPDATE documents SET $column=1 WHERE id=?").use { statement ->
                        for (id in prefs.getStringSet(key, emptySet()).orEmpty()) {
                            statement.bindText(1, id)
                            statement.step()
                            statement.reset()
                        }
                    }
                }
            }
        }

        fun open(context: Context): LibraryDb =
            Room.databaseBuilder(context, LibraryDb::class.java, "library.db")
                .addMigrations(TextMigration, ExpiryMigration, ChatHistoryMigration, lifecycleMigration(context.applicationContext))
                .addCallback(object:RoomDatabase.Callback() {
                    override fun onCreate(connection:SQLiteConnection) = createTextIndex(connection)
                })
                .setDriver(BundledSQLiteDriver())
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}

// Room 2.x does not model FTS5 virtual tables. Migration and fresh creation share SQL.
private fun createTextIndex(db:SQLiteConnection) {
    db.execSQL("CREATE VIRTUAL TABLE page_search USING fts5(pageId UNINDEXED, documentId UNINDEXED, body)")
    db.execSQL("INSERT INTO page_search SELECT id,documentId,ocrText FROM pages WHERE ocrText IS NOT NULL")
    db.execSQL("CREATE TRIGGER search_insert AFTER INSERT ON pages WHEN new.ocrText IS NOT NULL BEGIN INSERT INTO page_search VALUES(new.id,new.documentId,new.ocrText); END")
    db.execSQL("CREATE TRIGGER search_delete AFTER DELETE ON pages BEGIN DELETE FROM page_search WHERE pageId=old.id; END")
    db.execSQL("CREATE TRIGGER search_change AFTER UPDATE OF ocrText,documentId,id ON pages BEGIN DELETE FROM page_search WHERE pageId=old.id; INSERT INTO page_search SELECT new.id,new.documentId,new.ocrText WHERE new.ocrText IS NOT NULL; END")
}

private object TextMigration:Migration(2,3) {
    override fun migrate(connection:SQLiteConnection) = createTextIndex(connection)
}

fun LibraryDao.findText(input:String):Flow<List<String>> {
    val words=Regex("[\\p{L}\\p{N}]+").findAll(input.take(256)).take(12).map { "\"${it.value}\"*" }.toList()
    if(words.isEmpty()) return kotlinx.coroutines.flow.flowOf(emptyList())
    return textMatches(RoomRawQuery("SELECT DISTINCT documentId FROM page_search WHERE page_search MATCH ?",
        onBindStatement={ it.bindText(1,words.joinToString(" AND ")) }))
}

suspend fun LibraryDao.searchMatchingPageIds(input:String,limit:Int=30,offset:Int=0,scope:String?=null):List<String> {
    val words=Regex("[\\p{L}\\p{N}]+").findAll(input.take(256)).take(12).map { "\"${it.value}\"*" }.toList()
    if(words.isEmpty()) return emptyList()
    return searchPageIds(RoomRawQuery("SELECT pageId FROM page_search JOIN documents d ON d.id=page_search.documentId WHERE page_search MATCH ? AND d.trashed=0 AND d.archived=0 AND (? IS NULL OR d.id=?) ORDER BY bm25(page_search),pageId LIMIT ? OFFSET ?",
        onBindStatement={
            it.bindText(1,words.joinToString(" OR "))
            if (scope == null) { it.bindNull(2); it.bindNull(3) }
            else { it.bindText(2,scope); it.bindText(3,scope) }
            it.bindLong(4,limit.coerceIn(1,100).toLong())
            it.bindLong(5,offset.coerceAtLeast(0).toLong())
        }))
}
