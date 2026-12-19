package ai.tahadeab.aravision.core.database

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.util.UUID

fun libraryName(input: String): String = input.trim().also { name ->
    require(name.length in 1..160 && name != "." && name != "..")
    require(name.none { it.isISOControl() || it in "/\\:*?\"<>|" })
}

// Empty parent denotes the virtual root. Parents are immutable, so creation
// under an existing node cannot form a cycle.
@Entity(indices = [Index(value = ["parent", "normalized"], unique = true)])
data class Folder(@PrimaryKey val id: String, val parent: String, val name: String, val normalized: String)

@Entity(indices = [Index("folderId")], foreignKeys = [
    ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"], childColumns = ["documentId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(entity = Folder::class, parentColumns = ["id"], childColumns = ["folderId"])
])
data class Placement(@PrimaryKey val documentId: String, val folderId: String)

@Entity(primaryKeys = ["documentId", "tag"], indices = [Index("tag")], foreignKeys = [
    ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"], childColumns = ["documentId"], onDelete = ForeignKey.CASCADE)
])
data class Label(val documentId: String, val tag: String)

@Dao
interface OrganizationDao {
    @Query("SELECT * FROM Folder ORDER BY parent, normalized")
    fun folders(): Flow<List<Folder>>
    @Query("SELECT * FROM Placement ORDER BY folderId")
    fun placements(): Flow<List<Placement>>
    @Query("SELECT * FROM Label ORDER BY tag")
    fun labels(): Flow<List<Label>>
    @Query("SELECT id FROM documents WHERE title GLOB :pattern UNION SELECT documentId FROM Label WHERE tag GLOB :tagPattern")
    fun prefixes(pattern: String, tagPattern: String): Flow<List<String>>

    @Query("SELECT * FROM Folder WHERE id = :id")
    suspend fun folder(id: String): Folder?
    @Insert suspend fun insertFolder(folder: Folder)
    @Update suspend fun updateFolder(folder: Folder)
    @Transaction
    suspend fun create(parent: String, input: String): String {
        require(parent.isEmpty() || folder(parent) != null)
        val name = libraryName(input)
        val id = UUID.randomUUID().toString()
        insertFolder(Folder(id, parent, name, name.lowercase()))
        return id
    }

    @Transaction
    suspend fun renameFolder(id: String, input: String) {
        val name = libraryName(input)
        updateFolder(requireNotNull(folder(id)).copy(name = name, normalized = name.lowercase()))
    }

    @Query("DELETE FROM Placement WHERE documentId = :id")
    suspend fun detach(id: String)
    @Insert suspend fun place(row: Placement)
    @Transaction
    suspend fun move(ids: List<String>, destination: String) {
        for (id in ids) {
            detach(id)
            if (destination.isNotEmpty()) place(Placement(id, destination))
        }
    }

    @Query("DELETE FROM Label WHERE documentId = :id")
    suspend fun clearLabels(id: String)
    @Insert suspend fun addLabel(row: Label)
    @Transaction
    suspend fun replaceTags(ids: List<String>, input: String) {
        val tags = input.split(',', '،').filter { it.isNotBlank() }.map { libraryName(it).lowercase() }.toSet()
        require(tags.size <= 32)
        for (id in ids) {
            clearLabels(id)
            tags.forEach { addLabel(Label(id, it)) }
        }
    }
}
