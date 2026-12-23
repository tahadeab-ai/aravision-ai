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
