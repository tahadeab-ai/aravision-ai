from pathlib import Path
import json, sqlite3
db = sqlite3.connect(':memory:')
db.execute('PRAGMA foreign_keys=ON')
schema=json.loads(next(Path('core/database/schemas').glob('*/1.json')).read_text())['database']
for e in schema['entities']:
    for statement in [e,*e.get('indices',[])]:
        db.execute(statement['createSql'].replace('${TABLE_NAME}',e['tableName']))
db.execute("INSERT INTO documents VALUES('d','مسح',1)")
insert="INSERT INTO pages(id,documentId,position,originalPath,processedPath) VALUES(?,'d',?,?,?)"
for i in [1,0]:
    db.execute(insert,(str(i),i,f'{i}_orig.jpg',f'{i}_proc.jpg'))
assert db.execute("SELECT position,embeddingStatus,ocrText,aiStructuredJson,visualCaption,ocrConfidence,processedByModel FROM pages ORDER BY position").fetchall()==[(i,'PENDING',None,None,None,None,None) for i in [0,1]]
try:
    db.execute(insert,('third',0,'a','b'))
    raise AssertionError('duplicate position')
except sqlite3.IntegrityError:
    pass
db.execute("DELETE FROM documents")
assert db.execute('SELECT COUNT(*) FROM pages').fetchone()[0]==0
print('Room v1 SQL: order, AI defaults, unique position, cascade OK')

# Exercise the exported v2 schema and the actual prefix query plan.
v2 = json.loads(next(Path("core/database/schemas").glob("*/2.json")).read_text())["database"]
current = sqlite3.connect(":memory:")
current.execute("PRAGMA foreign_keys=ON")
for entity in v2["entities"]:
    for statement in [entity, *entity.get("indices", [])]:
        current.execute(statement["createSql"].replace("${TABLE_NAME}", entity["tableName"]))
sql = ("SELECT id FROM documents WHERE title GLOB ? "
       "UNION SELECT documentId FROM Label WHERE tag GLOB ?")
plan = [row[-1] for row in current.execute("EXPLAIN QUERY PLAN " + sql, ("Tax*", "tax*"))]
for index in ("index_documents_title", "index_Label_tag"):
    assert any("SEARCH" in row and index in row for row in plan), plan
print("Room v2: indexed title and tag prefix ranges OK")

# SQLite virtual tables are managed by the Room migration, outside the entity list.
import re
v3=json.loads(next(Path("core/database/schemas").glob("*/3.json")).read_text())["database"]
assert v3["version"]==3 and v3["entities"]==v2["entities"]
source=next(Path("core/database/src/main").rglob("Library.kt")).read_text()
sql=re.findall(r'db.execSQL\("([^"]+)"\)',source)
assert len(sql)==5
with sqlite3.connect(":memory:") as migration:
    migration.execute("CREATE TABLE pages(id TEXT PRIMARY KEY,documentId TEXT,ocrText TEXT)")
    migration.execute("INSERT INTO pages VALUES('p','d','invoice فاتورة')")
    for statement in sql: migration.execute(statement)
    def matches(word):
        return migration.execute("SELECT documentId FROM page_search WHERE page_search MATCH ?",(word,)).fetchall()
    assert matches("فاتور*")==[("d",)]
    migration.execute("UPDATE pages SET ocrText='receipt'")
    assert matches("invoice")==[] and matches("receipt")==[("d",)]
    migration.execute("DELETE FROM pages")
    assert matches("receipt")==[]
print("FTS5 migration, update and removal OK")

v4 = json.loads(next(Path("core/database/schemas").glob("*/4.json")).read_text())["database"]
assert v4["version"] == 4
v4_docs = next(e for e in v4["entities"] if e["tableName"] == "documents")
assert any(f["columnName"] == "expiryEpochMs" for f in v4_docs["fields"])
with sqlite3.connect(":memory:") as m4:
    for e in v3["entities"]:
        for stmt in [e, *e.get("indices", [])]:
            m4.execute(stmt["createSql"].replace("${TABLE_NAME}", e["tableName"]))
    m4.execute("INSERT INTO documents(id,title,updatedAt) VALUES('d1','Passport',100)")
    m4.execute("ALTER TABLE documents ADD COLUMN expiryEpochMs INTEGER")
    assert m4.execute("SELECT id,title,updatedAt,expiryEpochMs FROM documents").fetchall() == [("d1", "Passport", 100, None)]
    m4.execute("UPDATE documents SET expiryEpochMs=1800000000000 WHERE id='d1'")
    assert m4.execute("SELECT expiryEpochMs FROM documents WHERE id='d1'").fetchone()[0] == 1800000000000
print("Room v3 -> v4 ExpiryMigration OK")

v5 = json.loads(next(Path("core/database/schemas").glob("*/5.json")).read_text())["database"]
assert v5["version"] == 5
v5_chat = next(e for e in v5["entities"] if e["tableName"] == "chat_messages")
assert {f["columnName"] for f in v5_chat["fields"]} == {
    "id", "scopeKey", "role", "content", "engine", "citationsJson", "createdAt"
}
assert any(idx["name"] == "index_chat_messages_scopeKey_createdAt" for idx in v5_chat.get("indices", []))
with sqlite3.connect(":memory:") as m5:
    for e in v4["entities"]:
        for stmt in [e, *e.get("indices", [])]:
            m5.execute(stmt["createSql"].replace("${TABLE_NAME}", e["tableName"]))
    m5.execute("INSERT INTO documents(id,title,updatedAt,expiryEpochMs) VALUES('d1','Invoice',100,NULL)")
    m5.execute(v5_chat["createSql"].replace("${TABLE_NAME}", "chat_messages"))
    for idx in v5_chat.get("indices", []):
        m5.execute(idx["createSql"].replace("${TABLE_NAME}", "chat_messages"))
    m5.execute(
        "INSERT INTO chat_messages VALUES('m1','library','user','Hello','rag','[]',1000)"
    )
    m5.execute(
        "INSERT INTO chat_messages VALUES('m2','library','assistant','Hi','rag','[]',2000)"
    )
    m5.execute(
        "INSERT INTO chat_messages VALUES('m3','doc:d1','user','Total?','vlm','[]',1500)"
    )
    assert m5.execute(
        "SELECT id FROM chat_messages WHERE scopeKey='library' ORDER BY createdAt ASC"
    ).fetchall() == [("m1",), ("m2",)]
    plan = [row[-1] for row in m5.execute(
        "EXPLAIN QUERY PLAN SELECT * FROM chat_messages WHERE scopeKey='library' ORDER BY createdAt ASC"
    )]
    assert any("index_chat_messages_scopeKey_createdAt" in row for row in plan), plan
    m5.execute("DELETE FROM chat_messages WHERE scopeKey='library'")
    assert m5.execute("SELECT COUNT(*) FROM chat_messages").fetchone()[0] == 1
print("Room v4 -> v5 ChatHistoryMigration OK")

# Run the production migration SQL on v5 rows, including OCR and out-of-order pages.
v6 = json.loads(next(Path("core/database/schemas").glob("*/6.json")).read_text())["database"]
assert v6["version"] == 6
assert v6["entities"][1:] == v5["entities"][1:]
with sqlite3.connect(":memory:") as m6:
    m6.execute("PRAGMA foreign_keys=ON")
    for entity in v5["entities"]:
        for statement in [entity, *entity.get("indices", [])]:
            m6.execute(statement["createSql"].replace("${TABLE_NAME}", entity["tableName"]))
    m6.execute("INSERT INTO documents(id,title,updatedAt) VALUES('d','Book',1)")
    m6.executemany(
        "INSERT INTO pages(id,documentId,position,originalPath,processedPath,ocrText) VALUES(?,'d',?,?,?,?)",
        [("b", 1, "second", None, "text"), ("a", 0, "first", "cover", "text")],
    )
    m6.execute("INSERT INTO Folder VALUES('f','','Folder','folder')")
    m6.execute("INSERT INTO Placement VALUES('d','f')")
    m6.execute("INSERT INTO Label VALUES('d','invoice')")
    m6.execute("UPDATE documents SET expiryEpochMs=5000 WHERE id='d'")
    upgrade = source.split("fun lifecycleMigration", 1)[1].split("fun open(", 1)[0]
    for statement in re.findall(r'connection.execSQL\("([^"]+)"\)', upgrade):
        m6.execute(statement)
    exported = next(e for e in v6["entities"] if e["tableName"] == "documents")
    with sqlite3.connect(":memory:") as fresh:
        for statement in [exported, *exported["indices"]]:
            fresh.execute(statement["createSql"].replace("${TABLE_NAME}", "documents"))
        for pragma in ["table_info(documents)", "index_list(documents)"] + [
            f"index_info({index['name']})" for index in exported["indices"]
        ]:
            assert m6.execute("PRAGMA " + pragma).fetchall() == fresh.execute("PRAGMA " + pragma).fetchall(), pragma
    flags = "SELECT favorite,archived,trashed FROM documents WHERE id='d'"
    assert m6.execute(flags).fetchone() == (0, 0, 0)
    preview = source.split('const val PREVIEW_SQL = """', 1)[1].split('"""', 1)[0]
    preview += " WHERE p.documentId IN (?) GROUP BY p.documentId"
    assert m6.execute(preview, ("d",)).fetchall() == [("d", 2, "cover")]
    plan = [r[-1] for r in m6.execute("EXPLAIN QUERY PLAN " + preview, ("d",))]
    assert any("index_pages_documentId_position" in row for row in plan), plan
    assert m6.execute("SELECT ocrText FROM pages ORDER BY position").fetchall() == [("text",), ("text",)]
    move = source.split('@Query("""UPDATE documents SET', 1)[1].split('"""', 1)[0]
    for destination, expected in [(1, (0, 1, 0)), (2, (0, 1, 1)), (0, (0, 1, 0)), (0, (0, 0, 0))]:
        m6.execute("UPDATE documents SET" + move, {"destination": destination, "ids": "d"})
        assert m6.execute(flags).fetchone() == expected
    assert m6.execute(
        "SELECT expiryEpochMs,Folder.name,Label.tag FROM documents d "
        "JOIN Placement p ON p.documentId=d.id JOIN Folder ON Folder.id=p.folderId "
        "JOIN Label ON Label.documentId=d.id"
    ).fetchall() == [(5000, "Folder", "invoice")]
    assert not m6.execute("PRAGMA foreign_key_check").fetchall()
print("Room v5 -> v6 matches exported schema and preserves OCR, lifecycle, folder, label and expiry data")
