package ai.tahadeab.aravision.core.database

import android.content.Context
import androidx.room.*
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "documents", indices = [Index("updatedAt"), Index("title")])
data class DocumentEntity(@PrimaryKey val id: String, val title: String, val updatedAt: Long)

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

@Dao
interface LibraryDao {
    @Query("UPDATE documents SET title=:title WHERE id=:id")
    suspend fun rename(id:String,title:String)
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
    @Query("UPDATE pages SET ocrText=:text, processedByModel='tesseract-ara-eng' WHERE id=:pageId")
    suspend fun storeText(pageId:String,text:String)
    @Insert suspend fun insertDocument(document: DocumentEntity)
    @Insert suspend fun insertPage(page: PageEntity)
    @Query("SELECT * FROM pages ORDER BY documentId, position") fun allPages(): Flow<List<PageEntity>>
    @Query("SELECT COUNT(*) FROM documents") fun count(): Flow<Int>
    @Query("SELECT * FROM pages WHERE documentId = :id ORDER BY position")
    suspend fun pages(id: String): List<PageEntity>
}

@Database(entities = [DocumentEntity::class, PageEntity::class, Folder::class, Placement::class, Label::class],
    autoMigrations = [AutoMigration(from = 1, to = 2)], version = 2, exportSchema = true)
abstract class LibraryDb : RoomDatabase() {
    abstract fun organization(): OrganizationDao
    abstract fun library(): LibraryDao

    companion object {
        fun open(context: Context): LibraryDb =
            Room.databaseBuilder(context, LibraryDb::class.java, "library.db")
                .setDriver(BundledSQLiteDriver())
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
